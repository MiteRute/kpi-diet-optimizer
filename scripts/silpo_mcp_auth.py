#!/usr/bin/env python3
"""
One-time OAuth 2.1 + PKCE authorization helper for the Silpo MCP server
(https://mcp.silpo.ua/mcp).

Uses only the Python standard library (no external pip dependencies):
  1. Discovers OAuth Protected Resource (RFC 9728) and Authorization Server (RFC 8414) metadata.
  2. Performs Dynamic Client Registration (RFC 7591) with redirect_uri http://127.0.0.1:8765/callback.
  3. Starts a local HTTP callback server on 127.0.0.1:8765 and opens the browser for Silpo login.
  4. Exchanges the authorization code + PKCE verifier for access_token and refresh_token.
  5. Saves tokens & OAuth metadata to diet-optimizer-backend/.silpo-tokens.json.
  6. Executes test MCP JSON-RPC calls (`initialize`, `notifications/initialized`, `tools/list`)
     and prints available tools.
"""

from __future__ import annotations

import argparse
import base64
import datetime as dt
import hashlib
import html
import http.server
import json
import os
import re
import secrets
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import webbrowser
from pathlib import Path
from typing import Any

DEFAULT_MCP_URL = "https://mcp.silpo.ua/mcp"
REDIRECT_HOST = "127.0.0.1"
REDIRECT_PORT = 8765
REDIRECT_PATH = "/callback"
REDIRECT_URI = f"http://{REDIRECT_HOST}:{REDIRECT_PORT}{REDIRECT_PATH}"
CLIENT_NAME = "KPI Diet Optimizer (Silpo MCP)"
PROTOCOL_VERSION = "2025-06-18"
USER_AGENT = "kpi-diet-optimizer-silpo-auth/1.0"

REPO_ROOT = Path(__file__).resolve().parent.parent
DEFAULT_TOKENS_FILE = REPO_ROOT / "diet-optimizer-backend" / ".silpo-tokens.json"


def configure_console_utf8() -> None:
    """Ensure Ukrainian text prints cleanly on Windows consoles."""
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            try:
                stream.reconfigure(encoding="utf-8", errors="replace")
            except Exception:
                pass


class HttpResponseData:
    def __init__(self, status: int, headers: dict[str, str], body: bytes) -> None:
        self.status = status
        # Lower-cased header keys for case-insensitive lookups
        self.headers = {k.lower(): v for k, v in headers.items()}
        self.body = body

    def text(self) -> str:
        return self.body.decode("utf-8", errors="replace")

    def json(self) -> Any:
        return json.loads(self.text())


def http_request(
    url: str,
    method: str = "GET",
    headers: dict[str, str] | None = None,
    data: bytes | None = None,
    timeout: float = 30.0,
) -> HttpResponseData:
    req_headers = {"User-Agent": USER_AGENT}
    if headers:
        req_headers.update(headers)

    req = urllib.request.Request(url=url, data=data, headers=req_headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return HttpResponseData(
                status=resp.status,
                headers=dict(resp.headers.items()),
                body=resp.read(),
            )
    except urllib.error.HTTPError as err:
        body = err.read() if err.fp is not None else b""
        return HttpResponseData(
            status=err.code,
            headers=dict(err.headers.items()) if err.headers else {},
            body=body,
        )


def parse_www_authenticate_resource_metadata(header_value: str | None) -> str | None:
    if not header_value:
        return None
    match = re.search(r'resource_metadata="([^"]+)"', header_value)
    return match.group(1) if match else None


def discover_protected_resource(mcp_url: str) -> dict[str, Any]:
    """Discover RFC 9728 OAuth Protected Resource metadata."""
    parsed = urllib.parse.urlparse(mcp_url)
    origin = f"{parsed.scheme}://{parsed.netloc}"
    path = parsed.path.rstrip("/")

    candidates: list[str] = []

    # 1. Probe MCP endpoint to see if WWW-Authenticate provides exact resource_metadata URL
    probe = http_request(
        mcp_url,
        method="GET",
        headers={"Accept": "application/json, text/event-stream"},
        timeout=15.0,
    )
    www_auth_url = parse_www_authenticate_resource_metadata(probe.headers.get("www-authenticate"))
    if www_auth_url:
        candidates.append(www_auth_url)

    # 2. Standard RFC 9728 well-known locations
    if path:
        candidates.append(f"{origin}/.well-known/oauth-protected-resource{path}")
    candidates.append(f"{origin}/.well-known/oauth-protected-resource")

    tried: list[str] = []
    seen: set[str] = set()
    for url in candidates:
        if url in seen:
            continue
        seen.add(url)
        tried.append(url)
        resp = http_request(url, headers={"Accept": "application/json"})
        if resp.status == 200:
            try:
                meta = resp.json()
                if isinstance(meta, dict):
                    print(f"[discovery] Protected resource metadata: {url}")
                    return meta
            except json.JSONDecodeError:
                pass

    raise RuntimeError(
        "Failed to discover /.well-known/oauth-protected-resource. Tried:\n  - "
        + "\n  - ".join(tried)
    )


def discover_authorization_server(issuer_url: str) -> dict[str, Any]:
    """Discover RFC 8414 OAuth Authorization Server (or OIDC) metadata."""
    parsed = urllib.parse.urlparse(issuer_url.rstrip("/"))
    origin = f"{parsed.scheme}://{parsed.netloc}"
    path = parsed.path.rstrip("/")

    candidates: list[str] = []
    if path:
        candidates.extend(
            [
                f"{origin}/.well-known/oauth-authorization-server{path}",
                f"{origin}/.well-known/openid-configuration{path}",
                f"{origin}{path}/.well-known/oauth-authorization-server",
                f"{origin}{path}/.well-known/openid-configuration",
            ]
        )
    else:
        candidates.extend(
            [
                f"{origin}/.well-known/oauth-authorization-server",
                f"{origin}/.well-known/openid-configuration",
            ]
        )

    tried: list[str] = []
    for url in candidates:
        tried.append(url)
        resp = http_request(url, headers={"Accept": "application/json"})
        if resp.status == 200:
            try:
                meta = resp.json()
                if isinstance(meta, dict) and "authorization_endpoint" in meta and "token_endpoint" in meta:
                    print(f"[discovery] Authorization server metadata: {url}")
                    return meta
            except json.JSONDecodeError:
                pass

    raise RuntimeError(
        "Failed to discover /.well-known/oauth-authorization-server. Tried:\n  - "
        + "\n  - ".join(tried)
    )


def register_dynamic_client(
    registration_endpoint: str,
    redirect_uri: str,
    auth_server_meta: dict[str, Any],
) -> dict[str, Any]:
    """Perform RFC 7591 Dynamic Client Registration."""
    supported_auth_methods = auth_server_meta.get("token_endpoint_auth_methods_supported") or []
    payload: dict[str, Any] = {
        "client_name": CLIENT_NAME,
        "redirect_uris": [redirect_uri],
        "grant_types": ["authorization_code", "refresh_token"],
        "response_types": ["code"],
    }
    if not supported_auth_methods or "none" in supported_auth_methods:
        payload["token_endpoint_auth_method"] = "none"

    resp = http_request(
        registration_endpoint,
        method="POST",
        headers={
            "Content-Type": "application/json",
            "Accept": "application/json",
        },
        data=json.dumps(payload).encode("utf-8"),
    )
    if resp.status not in (200, 201):
        raise RuntimeError(
            f"Dynamic Client Registration failed (HTTP {resp.status}) at {registration_endpoint}: {resp.text()}"
        )

    reg = resp.json()
    if not isinstance(reg, dict) or not reg.get("client_id"):
        raise RuntimeError(f"Dynamic Client Registration returned unexpected payload: {resp.text()}")

    print(f"[oauth] Registered dynamic client_id: {reg['client_id']}")
    return reg


def generate_pkce_pair() -> tuple[str, str]:
    """Generate RFC 7636 PKCE (code_verifier, S256 code_challenge)."""
    code_verifier = secrets.token_urlsafe(64)
    digest = hashlib.sha256(code_verifier.encode("ascii")).digest()
    code_challenge = base64.urlsafe_b64encode(digest).rstrip(b"=").decode("ascii")
    return code_verifier, code_challenge


class _ReusableHTTPServer(http.server.HTTPServer):
    allow_reuse_address = True


def wait_for_oauth_callback(
    auth_url: str,
    expected_state: str,
    timeout_seconds: int = 300,
    no_browser: bool = False,
) -> str:
    """Start local callback server on 127.0.0.1:8765, open browser, and capture OAuth `code`."""
    done_event = threading.Event()
    result: dict[str, str | None] = {"code": None, "error": None}

    class CallbackHandler(http.server.BaseHTTPRequestHandler):
        def log_message(self, format: str, *args: Any) -> None:  # noqa: A002
            # Silence default HTTP request logging to keep CLI output clean
            pass

        def _send_html(self, status_code: int, title: str, message: str) -> None:
            page = (
                "<!doctype html>"
                "<html lang='uk'><head><meta charset='utf-8'>"
                f"<title>{html.escape(title)}</title>"
                "<style>body{font-family:system-ui,-apple-system,sans-serif;max-width:560px;"
                "margin:60px auto;padding:0 20px;line-height:1.5;color:#1f2937;}"
                "h1{font-size:1.4rem;}p{color:#4b5563;}</style></head>"
                f"<body><h1>{html.escape(title)}</h1><p>{html.escape(message)}</p></body></html>"
            ).encode("utf-8")
            self.send_response(status_code)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(page)))
            self.end_headers()
            self.wfile.write(page)

        def do_GET(self) -> None:  # noqa: N802
            parsed = urllib.parse.urlparse(self.path)
            if parsed.path != REDIRECT_PATH:
                self._send_html(404, "Not Found", "Очікується OAuth callback за адресою /callback.")
                return

            params = urllib.parse.parse_qs(parsed.query)
            err = params.get("error", [None])[0]
            if err:
                desc = params.get("error_description", [""])[0]
                result["error"] = f"{err}: {desc}".strip(": ")
                self._send_html(
                    400,
                    "Помилка авторизації Сільпо MCP",
                    f"Сервер повернув помилку: {result['error']}. Можна закрити цю вкладку.",
                )
                done_event.set()
                return

            state = params.get("state", [None])[0]
            code = params.get("code", [None])[0]
            if state != expected_state:
                result["error"] = "OAuth state mismatch (possible CSRF or stale callback)."
                self._send_html(
                    400,
                    "Помилка перевірки state",
                    "Параметр state не збігається. Спробуйте перезапустити скрипт.",
                )
                done_event.set()
                return

            if not code:
                result["error"] = "Missing authorization code in callback query parameters."
                self._send_html(
                    400,
                    "Відсутній код авторизації",
                    "Параметр code не знайдено у відповіді.",
                )
                done_event.set()
                return

            result["code"] = code
            self._send_html(
                200,
                "Авторизація успішна!",
                "Код авторизації Сільпо MCP отримано. Можна закрити цю вкладку і повернутися в термінал.",
            )
            done_event.set()

    server = _ReusableHTTPServer((REDIRECT_HOST, REDIRECT_PORT), CallbackHandler)
    server.timeout = 0.5

    def serve_until_done() -> None:
        while not done_event.is_set():
            server.handle_request()

    thread = threading.Thread(target=serve_until_done, daemon=True)
    thread.start()

    print(f"\n[oauth] Local callback server listening on {REDIRECT_URI}")
    print(f"[oauth] Authorization URL:\n{auth_url}\n")

    if not no_browser:
        print("[oauth] Opening browser for Silpo login...")
        opened = webbrowser.open(auth_url)
        if not opened:
            print("[oauth] Could not open browser automatically. Please open the URL above manually.")
    else:
        print("[oauth] --no-browser specified. Please open the URL above in your browser.")

    print(f"[oauth] Waiting up to {timeout_seconds}s for callback (Ctrl+C to cancel)...")
    try:
        finished = done_event.wait(timeout=timeout_seconds)
    finally:
        done_event.set()
        server.server_close()

    if not finished:
        raise TimeoutError(f"Timed out after {timeout_seconds}s waiting for OAuth callback.")
    if result["error"]:
        raise RuntimeError(f"OAuth authorization failed: {result['error']}")
    if not result["code"]:
        raise RuntimeError("OAuth callback finished without an authorization code.")

    print("[oauth] Authorization code received.")
    return result["code"]


def exchange_code_for_tokens(
    token_endpoint: str,
    client_id: str,
    code: str,
    code_verifier: str,
    redirect_uri: str,
    client_secret: str | None = None,
    auth_method: str | None = None,
    resource: str | None = None,
) -> dict[str, Any]:
    """Exchange authorization code + PKCE verifier for access & refresh tokens."""
    form: dict[str, str] = {
        "grant_type": "authorization_code",
        "code": code,
        "redirect_uri": redirect_uri,
        "client_id": client_id,
        "code_verifier": code_verifier,
    }
    if resource:
        form["resource"] = resource

    headers = {
        "Content-Type": "application/x-www-form-urlencoded",
        "Accept": "application/json",
    }

    if client_secret:
        if auth_method == "client_secret_basic":
            basic = base64.b64encode(f"{client_id}:{client_secret}".encode("utf-8")).decode("ascii")
            headers["Authorization"] = f"Basic {basic}"
        else:
            form["client_secret"] = client_secret

    resp = http_request(
        token_endpoint,
        method="POST",
        headers=headers,
        data=urllib.parse.urlencode(form).encode("utf-8"),
    )
    if resp.status != 200:
        raise RuntimeError(f"Token exchange failed (HTTP {resp.status}): {resp.text()}")

    token_data = resp.json()
    if not isinstance(token_data, dict) or not token_data.get("access_token"):
        raise RuntimeError(f"Token endpoint returned unexpected response: {resp.text()}")

    return token_data


def save_tokens_file(path: Path, payload: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    serialized = json.dumps(payload, indent=2, ensure_ascii=False) + "\n"
    path.write_text(serialized, encoding="utf-8")
    try:
        os.chmod(path, 0o600)
    except OSError:
        # chmod 0600 is best-effort on Windows
        pass
    print(f"[tokens] Saved OAuth tokens to {path}")


def parse_sse_jsonrpc(raw_text: str, expected_id: int | None) -> dict[str, Any]:
    """Parse Streamable HTTP `text/event-stream` payload into a JSON-RPC message."""
    messages: list[dict[str, Any]] = []
    data_lines: list[str] = []

    def flush_event() -> None:
        if not data_lines:
            return
        chunk = "\n".join(data_lines).strip()
        data_lines.clear()
        if not chunk:
            return
        try:
            parsed = json.loads(chunk)
            if isinstance(parsed, dict):
                messages.append(parsed)
        except json.JSONDecodeError:
            pass

    for line in raw_text.splitlines():
        if line == "":
            flush_event()
        elif line.startswith("data:"):
            data_lines.append(line[5:].lstrip())
    flush_event()

    if expected_id is not None:
        for msg in messages:
            if msg.get("id") == expected_id:
                return msg

    for msg in messages:
        if "result" in msg or "error" in msg:
            return msg

    raise RuntimeError(f"Could not find a JSON-RPC response in SSE stream:\n{raw_text[:1000]}")


class SimpleMcpClient:
    """Minimal Streamable HTTP MCP JSON-RPC client using stdlib urllib."""

    def __init__(self, mcp_url: str, access_token: str) -> None:
        self.mcp_url = mcp_url
        self.access_token = access_token
        self.session_id: str | None = None
        self.protocol_version: str = PROTOCOL_VERSION
        self._next_id = 1

    def _headers(self, include_protocol: bool = True) -> dict[str, str]:
        headers = {
            "Authorization": f"Bearer {self.access_token}",
            "Content-Type": "application/json",
            "Accept": "application/json, text/event-stream",
        }
        if include_protocol and self.protocol_version:
            headers["MCP-Protocol-Version"] = self.protocol_version
        if self.session_id:
            headers["Mcp-Session-Id"] = self.session_id
        return headers

    def request(self, method: str, params: dict[str, Any] | None = None) -> dict[str, Any]:
        req_id = self._next_id
        self._next_id += 1
        body = {
            "jsonrpc": "2.0",
            "id": req_id,
            "method": method,
            "params": params if params is not None else {},
        }
        resp = http_request(
            self.mcp_url,
            method="POST",
            headers=self._headers(include_protocol=(method != "initialize")),
            data=json.dumps(body).encode("utf-8"),
        )
        if resp.status not in (200, 201):
            raise RuntimeError(
                f"MCP `{method}` failed (HTTP {resp.status}): {resp.text()[:1000]}"
            )

        session_id = resp.headers.get("mcp-session-id")
        if session_id:
            self.session_id = session_id

        content_type = resp.headers.get("content-type", "").lower()
        if "text/event-stream" in content_type:
            rpc = parse_sse_jsonrpc(resp.text(), expected_id=req_id)
        else:
            rpc = resp.json()

        if "error" in rpc:
            raise RuntimeError(f"MCP `{method}` JSON-RPC error: {json.dumps(rpc['error'], ensure_ascii=False)}")

        return rpc.get("result", {})

    def notify(self, method: str, params: dict[str, Any] | None = None) -> None:
        body: dict[str, Any] = {
            "jsonrpc": "2.0",
            "method": method,
        }
        if params is not None:
            body["params"] = params

        resp = http_request(
            self.mcp_url,
            method="POST",
            headers=self._headers(include_protocol=True),
            data=json.dumps(body).encode("utf-8"),
        )
        if resp.status not in (200, 202, 204):
            raise RuntimeError(
                f"MCP notification `{method}` failed (HTTP {resp.status}): {resp.text()[:500]}"
            )

    def initialize(self) -> dict[str, Any]:
        result = self.request(
            "initialize",
            {
                "protocolVersion": PROTOCOL_VERSION,
                "capabilities": {},
                "clientInfo": {
                    "name": "kpi-diet-optimizer-auth-cli",
                    "version": "1.0.0",
                },
            },
        )
        negotiated = result.get("protocolVersion")
        if isinstance(negotiated, str) and negotiated:
            self.protocol_version = negotiated
        self.notify("notifications/initialized")
        return result

    def list_tools(self) -> list[dict[str, Any]]:
        tools: list[dict[str, Any]] = []
        cursor: str | None = None
        while True:
            params = {"cursor": cursor} if cursor else {}
            result = self.request("tools/list", params)
            batch = result.get("tools") or []
            if isinstance(batch, list):
                tools.extend(batch)
            cursor = result.get("nextCursor")
            if not cursor:
                break
        return tools


def summarize_description(text: str | None, max_len: int = 160) -> str:
    if not text:
        return "(без опису)"
    one_line = " ".join(text.split())
    if len(one_line) <= max_len:
        return one_line
    return one_line[: max_len - 1].rstrip() + "…"


def run_mcp_smoke_test(mcp_url: str, access_token: str) -> None:
    print(f"\n[mcp] Connecting to {mcp_url} ...")
    client = SimpleMcpClient(mcp_url, access_token)

    init_result = client.initialize()
    server_info = init_result.get("serverInfo") or {}
    server_name = server_info.get("name", "unknown")
    server_version = server_info.get("version", "unknown")
    print(
        f"[mcp] Initialized: server={server_name} v{server_version}, "
        f"protocolVersion={client.protocol_version}"
        + (f", sessionId={client.session_id}" if client.session_id else "")
    )

    tools = client.list_tools()
    print(f"\n[mcp] Available tools ({len(tools)}):")
    if not tools:
        print("  (no tools returned)")
        return

    for idx, tool in enumerate(tools, start=1):
        name = tool.get("name", "<unnamed>")
        desc = summarize_description(tool.get("description"))
        schema = tool.get("inputSchema") or {}
        props = schema.get("properties") if isinstance(schema, dict) else None
        req_fields = set(schema.get("required") or []) if isinstance(schema, dict) else set()
        if isinstance(props, dict) and props:
            args_preview = ", ".join(
                f"{k}*" if k in req_fields else k for k in props.keys()
            )
            print(f"  {idx:2d}. {name} ({args_preview})")
        else:
            print(f"  {idx:2d}. {name}")
        print(f"      {desc}")


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="One-time OAuth 2.1 + PKCE auth and tools discovery for Silpo MCP."
    )
    parser.add_argument(
        "--mcp-url",
        default=DEFAULT_MCP_URL,
        help=f"Silpo MCP endpoint URL (default: {DEFAULT_MCP_URL})",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=DEFAULT_TOKENS_FILE,
        help=f"Path to save tokens JSON (default: {DEFAULT_TOKENS_FILE})",
    )
    parser.add_argument(
        "--scope",
        default=None,
        help="Optional OAuth scope override (defaults to scopes_supported from discovery if present).",
    )
    parser.add_argument(
        "--no-resource",
        action="store_true",
        help="Omit RFC 8707 `resource` parameter during OAuth authorize/token requests.",
    )
    parser.add_argument(
        "--no-browser",
        action="store_true",
        help="Do not auto-open browser; print the authorization URL instead.",
    )
    parser.add_argument(
        "--timeout",
        type=int,
        default=300,
        help="Seconds to wait for OAuth callback (default: 300).",
    )
    parser.add_argument(
        "--reuse-tokens",
        action="store_true",
        help="Skip OAuth login and run initialize + tools/list with existing token file.",
    )
    return parser.parse_args()


def main() -> int:
    configure_console_utf8()
    args = parse_args()

    if args.reuse_tokens:
        if not args.output.exists():
            print(f"[error] Token file not found: {args.output}", file=sys.stderr)
            return 1
        saved = json.loads(args.output.read_text(encoding="utf-8"))
        access_token = saved.get("access_token")
        if not access_token:
            print(f"[error] No access_token in {args.output}", file=sys.stderr)
            return 1
        run_mcp_smoke_test(saved.get("mcp_url", args.mcp_url), access_token)
        return 0

    # 1. OAuth Discovery
    protected_meta = discover_protected_resource(args.mcp_url)
    auth_servers = protected_meta.get("authorization_servers") or []
    if not auth_servers or not isinstance(auth_servers, list):
        parsed = urllib.parse.urlparse(args.mcp_url)
        auth_server_url = f"{parsed.scheme}://{parsed.netloc}"
        print(f"[discovery] authorization_servers missing, falling back to {auth_server_url}")
    else:
        auth_server_url = str(auth_servers[0])
        print(f"[discovery] Authorization server: {auth_server_url}")

    auth_meta = discover_authorization_server(auth_server_url)
    authorization_endpoint = auth_meta["authorization_endpoint"]
    token_endpoint = auth_meta["token_endpoint"]
    registration_endpoint = auth_meta.get("registration_endpoint")
    if not registration_endpoint:
        raise RuntimeError(
            "Authorization server metadata does not provide a `registration_endpoint` for Dynamic Client Registration."
        )

    # 2. Dynamic Client Registration
    reg = register_dynamic_client(registration_endpoint, REDIRECT_URI, auth_meta)
    client_id = reg["client_id"]
    client_secret = reg.get("client_secret")
    token_auth_method = reg.get("token_endpoint_auth_method")

    # 3. PKCE + Authorization URL
    code_verifier, code_challenge = generate_pkce_pair()
    state = secrets.token_urlsafe(24)

    resource_param: str | None = None
    if not args.no_resource:
        resource_param = str(protected_meta.get("resource") or args.mcp_url)

    scope_param: str | None = args.scope
    if scope_param is None:
        scopes_supported = protected_meta.get("scopes_supported")
        if isinstance(scopes_supported, list) and scopes_supported:
            scope_param = " ".join(str(s) for s in scopes_supported)

    auth_query: dict[str, str] = {
        "response_type": "code",
        "client_id": client_id,
        "redirect_uri": REDIRECT_URI,
        "code_challenge": code_challenge,
        "code_challenge_method": "S256",
        "state": state,
    }
    if scope_param:
        auth_query["scope"] = scope_param
    if resource_param:
        auth_query["resource"] = resource_param

    auth_url = f"{authorization_endpoint}?{urllib.parse.urlencode(auth_query)}"

    # 4. Local callback server & browser login
    code = wait_for_oauth_callback(
        auth_url=auth_url,
        expected_state=state,
        timeout_seconds=args.timeout,
        no_browser=args.no_browser,
    )

    # 5. Token exchange
    print("[oauth] Exchanging authorization code for tokens...")
    token_data = exchange_code_for_tokens(
        token_endpoint=token_endpoint,
        client_id=client_id,
        code=code,
        code_verifier=code_verifier,
        redirect_uri=REDIRECT_URI,
        client_secret=client_secret,
        auth_method=token_auth_method,
        resource=resource_param,
    )

    now_utc = dt.datetime.now(dt.timezone.utc)
    expires_in = token_data.get("expires_in")
    expires_at_iso: str | None = None
    expires_at_epoch: int | None = None
    if isinstance(expires_in, (int, float)):
        exp_dt = now_utc + dt.timedelta(seconds=int(expires_in))
        expires_at_iso = exp_dt.isoformat()
        expires_at_epoch = int(time.time()) + int(expires_in)

    tokens_payload: dict[str, Any] = {
        "mcp_url": args.mcp_url,
        "resource": resource_param,
        "authorization_server": auth_server_url,
        "token_endpoint": token_endpoint,
        "registration_endpoint": registration_endpoint,
        "redirect_uri": REDIRECT_URI,
        "client_id": client_id,
        "client_secret": client_secret,
        "token_endpoint_auth_method": token_auth_method,
        "access_token": token_data.get("access_token"),
        "refresh_token": token_data.get("refresh_token"),
        "token_type": token_data.get("token_type", "Bearer"),
        "scope": token_data.get("scope") or scope_param,
        "expires_in": expires_in,
        "obtained_at": now_utc.isoformat(),
        "expires_at": expires_at_iso,
        "expires_at_epoch": expires_at_epoch,
    }
    save_tokens_file(args.output, tokens_payload)

    has_refresh = bool(tokens_payload.get("refresh_token"))
    print(
        f"[tokens] access_token received (expires_in={expires_in}s), "
        f"refresh_token={'present' if has_refresh else 'NOT returned'}"
    )

    # 6. Test MCP JSON-RPC: initialize + tools/list
    run_mcp_smoke_test(args.mcp_url, tokens_payload["access_token"])
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        print("\n[aborted] Interrupted by user.", file=sys.stderr)
        sys.exit(130)
    except Exception as exc:
        print(f"\n[error] {exc}", file=sys.stderr)
        sys.exit(1)
