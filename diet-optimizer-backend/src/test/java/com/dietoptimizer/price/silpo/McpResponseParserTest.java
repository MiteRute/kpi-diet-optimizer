package com.dietoptimizer.price.silpo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpResponseParserTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Parses plain application/json JSON-RPC response and extracts text JSON payload")
    void parsesJsonRpcResponseAndTextToolPayload() {
        String body = """
                {
                  "jsonrpc": "2.0",
                  "id": 7,
                  "result": {
                    "content": [
                      {
                        "type": "text",
                        "text": "{\\"exists\\": true, \\"cartId\\": \\"cart-123\\"}"
                      }
                    ]
                  }
                }
                """;

        JsonNode envelope = McpResponseParser.parseJsonRpcResponse("application/json", body, 7L, objectMapper);
        JsonNode payload = McpResponseParser.extractToolPayload(envelope, objectMapper);

        assertThat(payload.path("exists").asBoolean()).isTrue();
        assertThat(payload.path("cartId").asText()).isEqualTo("cart-123");
    }

    @Test
    @DisplayName("Parses SSE text/event-stream response with notifications and extracts structuredContent")
    void parsesSseResponseWithMultipleFramesAndStructuredContent() {
        String sse = """
                : keepalive comment
                event: message
                data: {"jsonrpc":"2.0","method":"notifications/progress","params":{"progress":1}}

                event: message
                data: {"jsonrpc":"2.0","id":42,"result":{
                data: "structuredContent":{"results":[{"query":"Молоко","products":[{"id":99,"price":49.90}]}]}
                data: }}

                """;

        JsonNode envelope = McpResponseParser.parseJsonRpcResponse(
                "text/event-stream; charset=utf-8", sse, 42L, objectMapper
        );
        JsonNode payload = McpResponseParser.extractToolPayload(envelope, objectMapper);

        assertThat(payload.path("results").isArray()).isTrue();
        assertThat(payload.path("results").get(0).path("products").get(0).path("id").asLong()).isEqualTo(99L);
    }

    @Test
    @DisplayName("Throws SilpoMcpException on JSON-RPC error or MCP tool isError=true")
    void throwsOnJsonRpcErrorAndToolError() {
        String rpcErr = """
                {"jsonrpc":"2.0","id":3,"error":{"code":-32000,"message":"Session not found"}}
                """;

        assertThatThrownBy(() -> McpResponseParser.parseJsonRpcResponse("application/json", rpcErr, 3L, objectMapper))
                .isInstanceOf(SilpoMcpException.class)
                .hasMessageContaining("Session not found");

        String toolErr = """
                {"jsonrpc":"2.0","id":4,"result":{"isError":true,"content":[{"type":"text","text":"Invalid branchId"}]}}
                """;
        JsonNode envelope = McpResponseParser.parseJsonRpcResponse("application/json", toolErr, 4L, objectMapper);

        assertThatThrownBy(() -> McpResponseParser.extractToolPayload(envelope, objectMapper))
                .isInstanceOf(SilpoMcpException.class)
                .hasMessageContaining("Invalid branchId");
    }
}
