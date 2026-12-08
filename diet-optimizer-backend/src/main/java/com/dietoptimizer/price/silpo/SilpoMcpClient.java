package com.dietoptimizer.price.silpo;

import com.dietoptimizer.price.silpo.SilpoTokenStore.SilpoTokens;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Streamable HTTP MCP client for the official Silpo MCP server ({@code https://mcp.silpo.ua/mcp}).
 * Manages OAuth 2.1 token loading/refresh, MCP session lifecycle, store context caching,
 * and batched product price lookup via {@code silpo_find_products_batch}.
 */
@Slf4j
@Component
public class SilpoMcpClient {

    static final String MCP_PROTOCOL_VERSION = "2025-06-18";
    private static final String USER_AGENT = "diet-optimizer-backend-silpo-mcp/1.0";
    private static final Duration TOKEN_EXPIRY_LEEWAY = Duration.ofSeconds(60);

    private final SilpoProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final SilpoTokenStore tokenStore;

    private final AtomicLong requestIdSeq = new AtomicLong(1);
    private final ReentrantLock authLock = new ReentrantLock();
    private final ReentrantLock sessionLock = new ReentrantLock();
    private final ReentrantLock contextLock = new ReentrantLock();

    private volatile SilpoTokens cachedTokens;
    private volatile String mcpSessionId;
    private volatile String negotiatedProtocolVersion = MCP_PROTOCOL_VERSION;
    private volatile boolean sessionInitialized = false;
    private volatile StoreContext cachedStoreContext;
    private final Map<String, JsonNode> toolSchemas = new ConcurrentHashMap<>();

    @Autowired
    public SilpoMcpClient(SilpoProperties properties, ObjectMapper objectMapper) {
        this(
                properties,
                objectMapper,
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(Math.max(1000, properties.getConnectTimeoutMs())))
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build(),
                new SilpoTokenStore(Path.of(properties.getTokensFile()), objectMapper)
        );
    }

    SilpoMcpClient(
            SilpoProperties properties,
            ObjectMapper objectMapper,
            HttpClient httpClient,
            SilpoTokenStore tokenStore
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.tokenStore = tokenStore;
    }

    public boolean hasTokensFile() {
        return tokenStore.exists();
    }

    /**
     * Resolves and caches store context (branchId, deliveryType, available timeslot) for 1 hour.
     */
    public StoreContext getStoreContext() {
        StoreContext existing = cachedStoreContext;
        if (isContextValid(existing)) {
            return existing;
        }

        contextLock.lock();
        try {
            existing = cachedStoreContext;
            if (isContextValid(existing)) {
                return existing;
            }
            StoreContext fresh = fetchStoreContext();
            cachedStoreContext = fresh;
            return fresh;
        } finally {
            contextLock.unlock();
        }
    }

    /**
     * Queries Silpo catalog via {@code silpo_find_products_batch} in chunks of up to 30 queries.
     */
    public Map<String, List<SilpoProductCandidate>> findProductsBatch(
            StoreContext context,
            List<String> queries
    ) {
        if (queries == null || queries.isEmpty()) {
            return Map.of();
        }

        List<String> uniqueQueries = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String q : queries) {
            if (q != null && !q.isBlank()) {
                String trimmed = q.trim();
                if (seen.add(trimmed)) {
                    uniqueQueries.add(trimmed);
                }
            }
        }
        if (uniqueQueries.isEmpty()) {
            return Map.of();
        }

        int batchSize = Math.max(1, Math.min(30, properties.getBatchSize()));
        int limit = Math.max(1, properties.getSearchLimit());
        Map<String, List<SilpoProductCandidate>> combined = new LinkedHashMap<>();

        for (int offset = 0; offset < uniqueQueries.size(); offset += batchSize) {
            List<String> batch = uniqueQueries.subList(offset, Math.min(uniqueQueries.size(), offset + batchSize));
            Map<String, Object> args = buildFindProductsBatchArgs(context, batch, limit);
            JsonNode payload = callTool("silpo_find_products_batch", args);
            Map<String, List<SilpoProductCandidate>> batchMap = parseBatchSearchResponse(payload, batch);
            combined.putAll(batchMap);
        }

        return combined;
    }

    private boolean isContextValid(StoreContext ctx) {
        if (ctx == null || ctx.cachedAt() == null) {
            return false;
        }
        long ttlMinutes = Math.max(1, properties.getStoreContextCacheTtlMinutes());
        return ctx.cachedAt().plus(Duration.ofMinutes(ttlMinutes)).isAfter(Instant.now());
    }

    private StoreContext fetchStoreContext() {
        String branchId = null;
        boolean numericBranchId = false;
        String deliveryType = null;
        String branchSource = "cart";
        String branchName = null;

        SilpoProperties.Store fixedStore = properties.getStore();
        if (fixedStore != null && fixedStore.isFixed()) {
            // 0. Зафіксований магазин з конфігурації (app.silpo.store.*): кошик Сільпо не читаємо
            branchId = fixedStore.getBranchId().trim();
            numericBranchId = branchId.chars().allMatch(Character::isDigit);
            deliveryType = fixedStore.getDeliveryType();
            branchSource = "config";
            branchName = fixedStore.getLabel();
        }

        // 1. Check user's active shopping cart first
        if (branchId == null) try {
            JsonNode myCart = callTool("silpo_get_my_shopping_cart", Map.of());
            boolean exists = myCart.path("exists").asBoolean(false);
            if (exists) {
                JsonNode cartDetails = myCart;
                String cartId = extractTextField(myCart, "id", "cartId", "shoppingCartId", "basketId");
                if (cartId == null && myCart.has("cart")) {
                    cartId = extractTextField(myCart.get("cart"), "id", "cartId", "shoppingCartId", "basketId");
                }
                if (cartId != null && !cartId.isBlank()) {
                    cartDetails = callTool("silpo_get_shopping_cart_by_id", buildCartByIdArgs(cartId));
                }

                JsonNode branchNode = findNestedNode(cartDetails, "branchId", "branch_id");
                if (branchNode == null) {
                    // Реальна відповідь: {"cart": {"shipments": [{"branchId": ...}]}} — магазин кошика в shipments
                    branchNode = findShipmentBranchId(cartDetails);
                }
                if (branchNode == null && cartDetails.has("branch")) {
                    branchNode = findNestedNode(cartDetails.get("branch"), "id", "branchId");
                }
                if (branchNode != null && !branchNode.isNull()) {
                    branchId = branchNode.asText();
                    numericBranchId = branchNode.isIntegralNumber();
                }

                deliveryType = findNestedText(cartDetails, "deliveryType", "delivery_type");
                if ("DeliveryExpressByPromise".equalsIgnoreCase(deliveryType)) {
                    deliveryType = "DeliveryHome";
                }
            }
        } catch (Exception ex) {
            log.warn("Could not read Silpo shopping cart context; falling back to pickup branch list: {}", ex.getMessage());
        }

        // 2. Fall back to open pickup branch if no active cart branch was found
        if (branchId == null || branchId.isBlank()) {
            log.warn("Silpo cart branch not found; falling back to the first open pickup branch "
                    + "(prices and assortment may differ from the user's store)");
            Map<String, Object> branchArgs = new LinkedHashMap<>();
            branchArgs.put("hasPickup", true);
            branchArgs.put("limit", 5);
            JsonNode branchesPayload = callTool("silpo_list_branches", branchArgs);
            JsonNode selectedBranch = selectFirstOpenBranch(branchesPayload);
            if (selectedBranch == null) {
                throw new SilpoMcpException("No open Silpo pickup branches returned by silpo_list_branches");
            }
            JsonNode idNode = firstNonNull(selectedBranch.get("id"), selectedBranch.get("branchId"));
            if (idNode == null || idNode.isNull()) {
                throw new SilpoMcpException("Selected Silpo branch is missing id/branchId: " + selectedBranch);
            }
            branchId = idNode.asText();
            numericBranchId = idNode.isIntegralNumber();
            deliveryType = "SelfPickup";
            branchSource = "first open pickup branch (fallback)";
            branchName = describeBranchNode(selectedBranch);
        }

        if (deliveryType == null || deliveryType.isBlank()) {
            deliveryType = "SelfPickup";
        }

        // 3. Query available delivery/pickup time slots
        Object branchIdVal = numericBranchId ? Long.parseLong(branchId) : branchId;
        Map<String, Object> slotArgs = buildTimeSlotsArgs(branchIdVal, deliveryType);
        JsonNode slotsPayload = callTool("silpo_get_time_slots", slotArgs);
        JsonNode availableSlot = selectFirstAvailableSlot(slotsPayload);

        String timeslotStart = null;
        String timeslotEnd = null;
        if (availableSlot != null) {
            timeslotStart = extractTextField(availableSlot, "start", "timeslotStart", "startTime", "from", "dateFrom");
            timeslotEnd = extractTextField(availableSlot, "end", "timeslotEnd", "endTime", "to", "dateTo");
        } else {
            log.warn("No available timeslot found for branchId={}, deliveryType={}; proceeding without timeslot bounds",
                    branchId, deliveryType);
        }

        if (branchName == null) {
            branchName = lookupBranchName(branchId);
        }
        log.info("Resolved Silpo store context: branchId={} ({}; {}), deliveryType={}, timeslot=[{} .. {}]",
                branchId, branchName != null ? branchName : "name unknown", branchSource, deliveryType,
                timeslotStart, timeslotEnd);

        return new StoreContext(branchId, numericBranchId, deliveryType, timeslotStart, timeslotEnd, Instant.now(),
                branchName, branchSource);
    }

    JsonNode callTool(String toolName, Map<String, Object> arguments) {
        ensureSessionInitialized();

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", toolName);
        params.put("arguments", arguments != null ? arguments : Map.of());

        try {
            JsonNode envelope = sendJsonRpc("tools/call", params, true, true);
            return McpResponseParser.extractToolPayload(envelope, objectMapper);
        } catch (SilpoMcpException ex) {
            if (isSessionExpiredError(ex)) {
                log.info("Silpo MCP session expired during `{}` ({}); reinitializing and retrying once",
                        toolName, ex.getMessage());
                resetSession();
                ensureSessionInitialized();
                JsonNode envelope = sendJsonRpc("tools/call", params, true, false);
                return McpResponseParser.extractToolPayload(envelope, objectMapper);
            }
            throw ex;
        }
    }

    private void ensureSessionInitialized() {
        if (sessionInitialized) {
            return;
        }
        sessionLock.lock();
        try {
            if (sessionInitialized) {
                return;
            }
            Map<String, Object> initParams = new LinkedHashMap<>();
            initParams.put("protocolVersion", MCP_PROTOCOL_VERSION);
            initParams.put("capabilities", Map.of());
            initParams.put("clientInfo", Map.of(
                    "name", "diet-optimizer-backend",
                    "version", "1.0.0"
            ));

            JsonNode envelope = sendJsonRpc("initialize", initParams, false, true);
            String negotiated = envelope.path("result").path("protocolVersion").asText("");
            if (!negotiated.isBlank()) {
                negotiatedProtocolVersion = negotiated;
            }

            sendNotification("notifications/initialized");
            sessionInitialized = true;

            // Best-effort fetch of tool schemas so argument keys match the live Silpo MCP contract
            loadToolSchemasQuietly();
        } finally {
            sessionLock.unlock();
        }
    }

    private void loadToolSchemasQuietly() {
        if (!toolSchemas.isEmpty()) {
            return;
        }
        try {
            JsonNode envelope = sendJsonRpc("tools/list", Map.of(), true, true);
            JsonNode tools = envelope.path("result").path("tools");
            if (tools.isArray()) {
                for (JsonNode tool : tools) {
                    String name = tool.path("name").asText("");
                    JsonNode schema = tool.get("inputSchema");
                    if (!name.isBlank() && schema != null && schema.isObject()) {
                        toolSchemas.put(name, schema);
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("Could not prefetch Silpo MCP tool schemas (using defaults): {}", ex.getMessage());
        }
    }

    private void resetSession() {
        sessionLock.lock();
        try {
            sessionInitialized = false;
            mcpSessionId = null;
        } finally {
            sessionLock.unlock();
        }
    }

    private JsonNode sendJsonRpc(
            String method,
            Map<String, Object> params,
            boolean includeProtocolHeader,
            boolean allowAuthRetry
    ) {
        long id = requestIdSeq.getAndIncrement();
        Map<String, Object> bodyMap = new LinkedHashMap<>();
        bodyMap.put("jsonrpc", "2.0");
        bodyMap.put("id", id);
        bodyMap.put("method", method);
        bodyMap.put("params", params != null ? params : Map.of());

        String accessToken = getValidAccessToken(false);
        HttpResponse<String> response = executeMcpPost(bodyMap, accessToken, includeProtocolHeader);

        if (response.statusCode() == 401 && allowAuthRetry) {
            log.info("Silpo MCP returned 401 on `{}`; refreshing OAuth access token and retrying once", method);
            accessToken = getValidAccessToken(true);
            response = executeMcpPost(bodyMap, accessToken, includeProtocolHeader);
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new SilpoMcpException(
                    "Silpo MCP `" + method + "` failed with HTTP " + response.statusCode() + ": " + truncate(response.body()),
                    response.statusCode()
            );
        }

        response.headers().firstValue("Mcp-Session-Id").ifPresent(sid -> {
            if (!sid.isBlank()) {
                mcpSessionId = sid;
            }
        });

        String contentType = response.headers().firstValue("Content-Type").orElse("application/json");
        return McpResponseParser.parseJsonRpcResponse(contentType, response.body(), id, objectMapper);
    }

    private void sendNotification(String method) {
        Map<String, Object> bodyMap = new LinkedHashMap<>();
        bodyMap.put("jsonrpc", "2.0");
        bodyMap.put("method", method);
        bodyMap.put("params", Map.of());

        String accessToken = getValidAccessToken(false);
        HttpResponse<String> response = executeMcpPost(bodyMap, accessToken, true);
        if (response.statusCode() != 200 && response.statusCode() != 202 && response.statusCode() != 204) {
            log.debug("MCP notification `{}` returned HTTP {}: {}", method, response.statusCode(), truncate(response.body()));
        }
    }

    private HttpResponse<String> executeMcpPost(
            Map<String, Object> bodyMap,
            String accessToken,
            boolean includeProtocolHeader
    ) {
        try {
            String json = objectMapper.writeValueAsString(bodyMap);
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(resolveMcpUrl()))
                    .timeout(Duration.ofMillis(Math.max(1000, properties.getReadTimeoutMs())))
                    .header("Authorization", "Bearer " + accessToken)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json, text/event-stream")
                    .header("User-Agent", USER_AGENT)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));

            if (includeProtocolHeader && negotiatedProtocolVersion != null && !negotiatedProtocolVersion.isBlank()) {
                builder.header("MCP-Protocol-Version", negotiatedProtocolVersion);
            }
            String sid = mcpSessionId;
            if (sid != null && !sid.isBlank()) {
                builder.header("Mcp-Session-Id", sid);
            }

            return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new SilpoMcpException("Interrupted while calling Silpo MCP server", ex);
        } catch (IOException ex) {
            throw new SilpoMcpException("Network error calling Silpo MCP server: " + ex.getMessage(), ex);
        }
    }

    private String resolveMcpUrl() {
        if (properties.getMcpUrl() != null && !properties.getMcpUrl().isBlank()) {
            return properties.getMcpUrl();
        }
        SilpoTokens tokens = cachedTokens;
        if (tokens != null && tokens.getMcpUrl() != null && !tokens.getMcpUrl().isBlank()) {
            return tokens.getMcpUrl();
        }
        return "https://mcp.silpo.ua/mcp";
    }

    private String getValidAccessToken(boolean forceRefresh) {
        SilpoTokens tokens = cachedTokens;
        if (!forceRefresh && tokens != null && !tokenStore.isExpiredOrExpiringSoon(tokens, TOKEN_EXPIRY_LEEWAY)) {
            return tokens.getAccessToken();
        }

        authLock.lock();
        try {
            if (cachedTokens == null) {
                cachedTokens = tokenStore.load();
            }
            tokens = cachedTokens;
            boolean shouldRefresh = forceRefresh || tokenStore.isExpiredOrExpiringSoon(tokens, TOKEN_EXPIRY_LEEWAY);
            if (shouldRefresh) {
                if (tokens.getRefreshToken() != null && !tokens.getRefreshToken().isBlank()
                        && tokens.getTokenEndpoint() != null && !tokens.getTokenEndpoint().isBlank()) {
                    cachedTokens = refreshAccessToken(tokens);
                    tokens = cachedTokens;
                } else if (forceRefresh) {
                    throw new SilpoMcpException("Silpo OAuth access token rejected (401) and no refresh_token is available", 401);
                }
            }
            return tokens.getAccessToken();
        } finally {
            authLock.unlock();
        }
    }

    private SilpoTokens refreshAccessToken(SilpoTokens current) {
        log.info("Refreshing Silpo OAuth access token via {}", current.getTokenEndpoint());
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", current.getRefreshToken());
        if (current.getClientId() != null && !current.getClientId().isBlank()) {
            form.put("client_id", current.getClientId());
        }
        if (current.getResource() != null && !current.getResource().isBlank()) {
            form.put("resource", current.getResource());
        }

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(current.getTokenEndpoint()))
                .timeout(Duration.ofMillis(Math.max(1000, properties.getReadTimeoutMs())))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT);

        if (current.getClientSecret() != null && !current.getClientSecret().isBlank()) {
            if ("client_secret_basic".equalsIgnoreCase(current.getTokenEndpointAuthMethod())) {
                String credentials = (current.getClientId() != null ? current.getClientId() : "")
                        + ":" + current.getClientSecret();
                String basic = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
                reqBuilder.header("Authorization", "Basic " + basic);
            } else {
                form.put("client_secret", current.getClientSecret());
            }
        }

        String encodedForm = encodeForm(form);
        HttpRequest req = reqBuilder
                .POST(HttpRequest.BodyPublishers.ofString(encodedForm, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200) {
                throw new SilpoMcpException(
                        "Failed to refresh Silpo OAuth token (HTTP " + resp.statusCode() + "): " + truncate(resp.body()),
                        resp.statusCode()
                );
            }
            JsonNode json = objectMapper.readTree(resp.body());
            String newAccessToken = json.path("access_token").asText("");
            if (newAccessToken.isBlank()) {
                throw new SilpoMcpException("OAuth token refresh response missing access_token");
            }

            String newRefreshToken = json.path("refresh_token").asText("");
            Long expiresIn = json.has("expires_in") && json.get("expires_in").isNumber()
                    ? json.get("expires_in").asLong()
                    : current.getExpiresIn();
            Instant now = Instant.now();
            Instant expiresAt = (expiresIn != null && expiresIn > 0) ? now.plusSeconds(expiresIn) : null;

            SilpoTokens updated = SilpoTokens.builder()
                    .mcpUrl(current.getMcpUrl())
                    .resource(current.getResource())
                    .authorizationServer(current.getAuthorizationServer())
                    .tokenEndpoint(current.getTokenEndpoint())
                    .registrationEndpoint(current.getRegistrationEndpoint())
                    .redirectUri(current.getRedirectUri())
                    .clientId(current.getClientId())
                    .clientSecret(current.getClientSecret())
                    .tokenEndpointAuthMethod(current.getTokenEndpointAuthMethod())
                    .accessToken(newAccessToken)
                    .refreshToken(!newRefreshToken.isBlank() ? newRefreshToken : current.getRefreshToken())
                    .tokenType(json.path("token_type").asText(current.getTokenType() != null ? current.getTokenType() : "Bearer"))
                    .scope(json.path("scope").asText(current.getScope()))
                    .expiresIn(expiresIn)
                    .obtainedAt(now.toString())
                    .expiresAt(expiresAt != null ? expiresAt.toString() : null)
                    .expiresAtEpoch(expiresAt != null ? expiresAt.getEpochSecond() : null)
                    .build();

            tokenStore.saveAtomically(updated);
            return updated;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new SilpoMcpException("Interrupted during Silpo OAuth token refresh", ex);
        } catch (IOException ex) {
            throw new SilpoMcpException("Failed to refresh Silpo OAuth token: " + ex.getMessage(), ex);
        }
    }

    private boolean isSessionExpiredError(SilpoMcpException ex) {
        if (ex.getHttpStatus() == 404 || ex.getHttpStatus() == 400) {
            return true;
        }
        String msg = ex.getMessage();
        if (msg == null) {
            return false;
        }
        String lower = msg.toLowerCase(Locale.ROOT);
        return lower.contains("session") && (lower.contains("not found")
                || lower.contains("expired")
                || lower.contains("invalid")
                || lower.contains("missing")
                || lower.contains("terminated"));
    }

    private Map<String, Object> buildCartByIdArgs(String cartId) {
        JsonNode schemaProps = toolSchemas.get("silpo_get_shopping_cart_by_id") != null
                ? toolSchemas.get("silpo_get_shopping_cart_by_id").path("properties")
                : null;
        String key = pickSchemaKey(schemaProps, "cartId", List.of("id", "cartId", "shoppingCartId", "basketId"));
        return Map.of(key, cartId);
    }

    private Map<String, Object> buildTimeSlotsArgs(Object branchId, String deliveryType) {
        JsonNode schemaProps = toolSchemas.get("silpo_get_time_slots") != null
                ? toolSchemas.get("silpo_get_time_slots").path("properties")
                : null;
        Map<String, Object> args = new LinkedHashMap<>();
        args.put(pickSchemaKey(schemaProps, "branchId", List.of("branchId", "branch_id")), branchId);
        if (schemaProps != null && schemaProps.has("deliveryType") && !schemaProps.has("deliveryTypes")) {
            args.put("deliveryType", deliveryType);
        } else {
            args.put("deliveryTypes", List.of(deliveryType));
        }
        args.put(pickSchemaKey(schemaProps, "start", List.of("start", "from", "startDate", "dateFrom")),
                Instant.now().toString());
        args.put("limit", 10);
        return args;
    }

    Map<String, Object> buildFindProductsBatchArgs(
            StoreContext context,
            List<String> batchQueries,
            int limit
    ) {
        Map<String, Object> args = new LinkedHashMap<>();
        if (context != null) {
            args.put("branchId", context.branchId());
            args.put("deliveryType", context.deliveryType());
            if (context.timeslotStart() != null) {
                args.put("timeslotStart", context.timeslotStart());
            }
            if (context.timeslotEnd() != null) {
                args.put("timeslotEnd", context.timeslotEnd());
            }
        }
        args.put("products", batchQueries);
        args.put("limit", limit);
        return args;
    }

    Map<String, List<SilpoProductCandidate>> parseBatchSearchResponse(JsonNode payload, List<String> batchQueries) {
        Map<String, List<SilpoProductCandidate>> resultMap = new LinkedHashMap<>();
        for (String q : batchQueries) {
            resultMap.put(q, List.of());
        }
        if (payload == null || payload.isNull() || payload.isMissingNode()) {
            return resultMap;
        }

        JsonNode entriesNode = payload.isArray()
                ? payload
                : firstArrayNode(payload, "queries", "results", "items", "data", "responses");

        if (entriesNode != null && entriesNode.isArray()) {
            for (int i = 0; i < entriesNode.size(); i++) {
                JsonNode entry = entriesNode.get(i);
                String entryQuery = extractTextField(entry, "query", "search", "searchQuery", "text");
                if ((entryQuery == null || entryQuery.isBlank()) && i < batchQueries.size()) {
                    entryQuery = batchQueries.get(i);
                }
                if (entryQuery == null) {
                    continue;
                }
                JsonNode productsNode = entry.isArray()
                        ? entry
                        : firstArrayNode(entry, "products", "items", "data", "results");
                resultMap.put(entryQuery, parseProductCandidates(productsNode));
            }
            return resultMap;
        }

        // Handle map-shaped response: { "<query>": { "products": [...] } | [...] }
        if (payload.isObject()) {
            for (String q : batchQueries) {
                JsonNode node = payload.get(q);
                if (node != null && !node.isNull()) {
                    JsonNode productsNode = node.isArray()
                            ? node
                            : firstArrayNode(node, "products", "items", "data", "results");
                    resultMap.put(q, parseProductCandidates(productsNode));
                }
            }
        }

        return resultMap;
    }

    private List<SilpoProductCandidate> parseProductCandidates(JsonNode productsNode) {
        if (productsNode == null || !productsNode.isArray()) {
            return List.of();
        }
        List<SilpoProductCandidate> list = new ArrayList<>(productsNode.size());
        for (JsonNode p : productsNode) {
            if (!p.isObject()) {
                continue;
            }
            Long externalId = extractLongField(p, "externalProductId", "id", "productId", "externalId", "sku");
            String title = extractTextField(p, "name", "title", "productName");
            BigDecimal price = extractBigDecimalField(p, "price", "displayPrice", "currentPrice");
            boolean weighted = extractBooleanField(p, false, "weighted", "isWeighted", "byWeight");
            String displayRatio = extractTextField(p, "displayRatio", "ratio", "weight", "unit");
            boolean available = extractBooleanField(p, true, "available", "isAvailable", "inStock");
            double stock = extractDoubleField(p, available ? 1.0 : 0.0, "stock", "stockQuantity", "quantity", "availableQuantity");
            // Сільпо віддає oldPrice (ціна до акції) або null; specialPrices у реальних відповідях порожні
            BigDecimal oldPrice = extractBigDecimalField(p, "oldPrice");
            String slug = extractTextField(p, "slug");
            boolean stockReported = p.hasNonNull("stock") || p.hasNonNull("stockQuantity")
                    || p.hasNonNull("availableQuantity");

            list.add(new SilpoProductCandidate(
                    externalId,
                    title != null ? title : "",
                    price,
                    weighted,
                    displayRatio,
                    available,
                    stock,
                    oldPrice,
                    slug,
                    stockReported
            ));
        }
        return list;
    }

    private JsonNode selectFirstOpenBranch(JsonNode payload) {
        JsonNode branches = payload.isArray()
                ? payload
                : firstArrayNode(payload, "branches", "items", "data", "results");
        if (branches == null || !branches.isArray() || branches.isEmpty()) {
            return null;
        }
        for (JsonNode b : branches) {
            boolean isOpen = extractBooleanField(b, true, "isOpen", "open", "active");
            boolean closed = extractBooleanField(b, false, "isClosed", "closed");
            String status = extractTextField(b, "status");
            if (isOpen && !closed && !"CLOSED".equalsIgnoreCase(status)) {
                return b;
            }
        }
        return branches.get(0);
    }

    private JsonNode selectFirstAvailableSlot(JsonNode payload) {
        JsonNode slots = payload.isArray()
                ? payload
                : firstArrayNode(payload, "slots", "timeSlots", "timeslots", "items", "data", "results");
        if (slots == null || !slots.isArray()) {
            return null;
        }
        for (JsonNode slot : slots) {
            if (extractBooleanField(slot, false, "available", "isAvailable")) {
                return slot;
            }
        }
        return null;
    }

    private String pickSchemaKey(JsonNode props, String defaultKey, List<String> candidates) {
        if (props != null && props.isObject()) {
            for (String key : candidates) {
                if (props.has(key)) {
                    return key;
                }
            }
        }
        return defaultKey;
    }

    private JsonNode firstArrayNode(JsonNode node, String... fieldNames) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String field : fieldNames) {
            JsonNode candidate = node.get(field);
            if (candidate != null && candidate.isArray()) {
                return candidate;
            }
        }
        return null;
    }

    private JsonNode firstNonNull(JsonNode... nodes) {
        for (JsonNode n : nodes) {
            if (n != null && !n.isNull() && !n.isMissingNode()) {
                return n;
            }
        }
        return null;
    }

    private JsonNode findNestedNode(JsonNode root, String... fieldNames) {
        if (root == null || root.isNull()) {
            return null;
        }
        for (String name : fieldNames) {
            JsonNode direct = root.get(name);
            if (direct != null && !direct.isNull()) {
                return direct;
            }
        }
        for (String container : List.of("cart", "delivery", "branch", "data")) {
            JsonNode nested = root.get(container);
            if (nested != null && nested.isObject()) {
                for (String name : fieldNames) {
                    JsonNode val = nested.get(name);
                    if (val != null && !val.isNull()) {
                        return val;
                    }
                }
            }
        }
        return null;
    }

    /** Назва магазину («Одеса, вул. …») зі списку магазинів; один запит на оновлення контексту (раз на годину). */
    private String lookupBranchName(String branchId) {
        try {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("limit", 500);
            JsonNode payload = callTool("silpo_list_branches", args);
            JsonNode branches = payload.isArray() ? payload : firstArrayNode(payload, "branches", "items", "data", "results");
            if (branches != null && branches.isArray()) {
                for (JsonNode b : branches) {
                    String id = extractTextField(b, "branchId", "id");
                    if (branchId.equals(id)) {
                        return describeBranchNode(b);
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("Could not resolve Silpo branch name for {}: {}", branchId, ex.getMessage());
        }
        return null;
    }

    private String describeBranchNode(JsonNode branch) {
        String city = extractTextField(branch, "city");
        String address = extractTextField(branch, "address");
        if (city == null && address == null) {
            return null;
        }
        return city == null ? address : address == null ? city : city + ", " + address;
    }

    /** branchId першої відправки кошика: {@code cart.shipments[0].branchId} (або {@code shipments[0]}). */
    private JsonNode findShipmentBranchId(JsonNode root) {
        if (root == null || root.isNull()) {
            return null;
        }
        for (JsonNode container : List.of(root, root.path("cart"), root.path("data"))) {
            JsonNode shipments = container.path("shipments");
            if (shipments.isArray()) {
                for (JsonNode shipment : shipments) {
                    JsonNode id = firstNonNull(shipment.get("branchId"), shipment.get("branch_id"));
                    if (id != null && !id.isNull() && !id.asText("").isBlank()) {
                        return id;
                    }
                }
            }
        }
        return null;
    }

    private String findNestedText(JsonNode root, String... fieldNames) {
        JsonNode node = findNestedNode(root, fieldNames);
        if (node != null && !node.isNull() && !node.asText("").isBlank()) {
            return node.asText();
        }
        return null;
    }

    private String extractTextField(JsonNode node, String... fieldNames) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String field : fieldNames) {
            JsonNode v = node.get(field);
            if (v != null && !v.isNull() && !v.asText("").isBlank()) {
                return v.asText();
            }
        }
        return null;
    }

    private Long extractLongField(JsonNode node, String... fieldNames) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String field : fieldNames) {
            JsonNode v = node.get(field);
            if (v == null || v.isNull()) {
                continue;
            }
            if (v.isIntegralNumber()) {
                return v.asLong();
            }
            if (v.isTextual()) {
                try {
                    return Long.parseLong(v.asText().trim());
                } catch (NumberFormatException ignored) {
                    // try next field
                }
            }
        }
        return null;
    }

    private BigDecimal extractBigDecimalField(JsonNode node, String... fieldNames) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String field : fieldNames) {
            JsonNode v = node.get(field);
            if (v == null || v.isNull()) {
                continue;
            }
            if (v.isNumber()) {
                return v.decimalValue();
            }
            if (v.isTextual()) {
                try {
                    return new BigDecimal(v.asText().trim().replace(',', '.'));
                } catch (NumberFormatException ignored) {
                    // try next field
                }
            }
        }
        return null;
    }

    private double extractDoubleField(JsonNode node, double defaultValue, String... fieldNames) {
        if (node == null || !node.isObject()) {
            return defaultValue;
        }
        for (String field : fieldNames) {
            JsonNode v = node.get(field);
            if (v == null || v.isNull()) {
                continue;
            }
            if (v.isNumber()) {
                return v.asDouble();
            }
            if (v.isTextual()) {
                try {
                    return Double.parseDouble(v.asText().trim().replace(',', '.'));
                } catch (NumberFormatException ignored) {
                    // try next
                }
            }
        }
        return defaultValue;
    }

    private boolean extractBooleanField(JsonNode node, boolean defaultValue, String... fieldNames) {
        if (node == null || !node.isObject()) {
            return defaultValue;
        }
        for (String field : fieldNames) {
            JsonNode v = node.get(field);
            if (v != null && v.isBoolean()) {
                return v.asBoolean();
            }
        }
        return defaultValue;
    }

    private String encodeForm(Map<String, String> form) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : form.entrySet()) {
            if (!sb.isEmpty()) {
                sb.append('&');
            }
            sb.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8));
            sb.append('=');
            sb.append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private String truncate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 400 ? s : s.substring(0, 400) + "...";
    }
}
