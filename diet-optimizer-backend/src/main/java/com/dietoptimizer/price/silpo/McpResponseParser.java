package com.dietoptimizer.price.silpo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Parses MCP Streamable HTTP responses returned as either {@code application/json}
 * or {@code text/event-stream} (SSE {@code data: {...}} frames), and unwraps MCP tool results.
 */
public final class McpResponseParser {

    private McpResponseParser() {}

    public static JsonNode parseJsonRpcResponse(
            String contentType,
            String body,
            Long expectedId,
            ObjectMapper objectMapper
    ) {
        if (body == null || body.isBlank()) {
            throw new SilpoMcpException("Empty response body from Silpo MCP server");
        }

        String normalizedCt = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        JsonNode envelope;
        if (normalizedCt.contains("text/event-stream") || looksLikeSse(body)) {
            envelope = parseSsePayload(body, expectedId, objectMapper);
        } else {
            envelope = parseJsonObject(body, objectMapper);
        }

        if (envelope.has("error") && !envelope.get("error").isNull()) {
            JsonNode err = envelope.get("error");
            String msg = err.has("message") ? err.get("message").asText() : err.toString();
            int code = err.has("code") ? err.get("code").asInt(-1) : -1;
            throw new SilpoMcpException("MCP JSON-RPC error (" + code + "): " + msg);
        }

        return envelope;
    }

    public static JsonNode extractToolPayload(JsonNode rpcEnvelope, ObjectMapper objectMapper) {
        JsonNode result = rpcEnvelope.path("result");
        if (result.isMissingNode() || result.isNull()) {
            return objectMapper.createObjectNode();
        }

        if (result.path("isError").asBoolean(false)) {
            String errText = extractFirstText(result);
            throw new SilpoMcpException("MCP tool returned error: " + (errText != null ? errText : result.toString()));
        }

        JsonNode structured = result.get("structuredContent");
        if (structured != null && !structured.isNull() && !structured.isMissingNode()) {
            return structured;
        }

        String text = extractFirstText(result);
        if (text != null) {
            String trimmed = text.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                try {
                    return objectMapper.readTree(trimmed);
                } catch (IOException ex) {
                    throw new SilpoMcpException("Failed to parse JSON payload from MCP tool text content", ex);
                }
            }
            return objectMapper.getNodeFactory().textNode(text);
        }

        return result;
    }

    private static String extractFirstText(JsonNode result) {
        JsonNode content = result.get("content");
        if (content != null && content.isArray()) {
            StringBuilder combined = new StringBuilder();
            for (JsonNode item : content) {
                if ("text".equalsIgnoreCase(item.path("type").asText()) && item.has("text")) {
                    if (!combined.isEmpty()) {
                        combined.append('\n');
                    }
                    combined.append(item.get("text").asText());
                }
            }
            if (!combined.isEmpty()) {
                return combined.toString();
            }
        }
        return null;
    }

    private static boolean looksLikeSse(String body) {
        String trimmed = body.stripLeading();
        return trimmed.startsWith("event:") || trimmed.startsWith("data:") || trimmed.startsWith(":");
    }

    private static JsonNode parseJsonObject(String body, ObjectMapper objectMapper) {
        try {
            JsonNode node = objectMapper.readTree(body);
            if (node == null || !node.isObject()) {
                throw new SilpoMcpException("Expected JSON-RPC object from MCP server, got: " + truncate(body));
            }
            return node;
        } catch (IOException ex) {
            throw new SilpoMcpException("Failed to parse JSON response from MCP server: " + truncate(body), ex);
        }
    }

    private static JsonNode parseSsePayload(String rawBody, Long expectedId, ObjectMapper objectMapper) {
        List<JsonNode> messages = new ArrayList<>();
        List<String> dataLines = new ArrayList<>();

        String[] lines = rawBody.split("\\r?\\n", -1);
        for (String line : lines) {
            if (line.isEmpty()) {
                flushSseEvent(dataLines, messages, objectMapper);
            } else if (line.startsWith("data:")) {
                String value = line.substring(5);
                if (value.startsWith(" ")) {
                    value = value.substring(1);
                }
                dataLines.add(value);
            }
        }
        flushSseEvent(dataLines, messages, objectMapper);

        if (expectedId != null) {
            for (JsonNode msg : messages) {
                JsonNode idNode = msg.get("id");
                if (idNode != null && idNode.isIntegralNumber() && idNode.asLong() == expectedId) {
                    return msg;
                }
            }
        }

        for (JsonNode msg : messages) {
            if (msg.has("result") || msg.has("error")) {
                return msg;
            }
        }

        throw new SilpoMcpException("No JSON-RPC message found in SSE response: " + truncate(rawBody));
    }

    private static void flushSseEvent(
            List<String> dataLines,
            List<JsonNode> outMessages,
            ObjectMapper objectMapper
    ) {
        if (dataLines.isEmpty()) {
            return;
        }
        String joined = String.join("\n", dataLines).trim();
        dataLines.clear();
        if (joined.isEmpty() || "[DONE]".equals(joined)) {
            return;
        }
        try {
            JsonNode parsed = objectMapper.readTree(joined);
            if (parsed != null && parsed.isObject()) {
                outMessages.add(parsed);
            }
        } catch (IOException ignored) {
            // Skip non-JSON SSE control/keepalive events
        }
    }

    private static String truncate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 300 ? s : s.substring(0, 300) + "...";
    }
}
