package com.dietoptimizer.price.silpo;

import com.dietoptimizer.price.silpo.SilpoTokenStore.SilpoTokens;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SilpoMcpClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("SilpoTokenStore saves atomically, reloads tokens, and detects expiry")
    void tokenStoreSaveReloadAndExpiry(@TempDir Path tempDir) {
        Path file = tempDir.resolve(".silpo-tokens.json");
        SilpoTokenStore store = new SilpoTokenStore(file, objectMapper);

        assertThat(store.exists()).isFalse();

        SilpoTokens tokens = SilpoTokens.builder()
                .mcpUrl("https://mcp.silpo.ua/mcp")
                .tokenEndpoint("https://auth.silpo.ua/token")
                .clientId("client-1")
                .accessToken("access-abc")
                .refreshToken("refresh-xyz")
                .expiresAt(Instant.now().plusSeconds(30).toString())
                .build();

        store.saveAtomically(tokens);

        assertThat(store.exists()).isTrue();
        SilpoTokens loaded = store.load();
        assertThat(loaded.getAccessToken()).isEqualTo("access-abc");
        assertThat(loaded.getRefreshToken()).isEqualTo("refresh-xyz");
        assertThat(store.isExpiredOrExpiringSoon(loaded, Duration.ofSeconds(60))).isTrue();
        assertThat(store.isExpiredOrExpiringSoon(loaded, Duration.ofSeconds(5))).isFalse();
    }

    @Test
    @DisplayName("SilpoMcpClient refreshes expired token, normalizes DeliveryExpressByPromise -> DeliveryHome, and parses SSE batch results")
    @SuppressWarnings("unchecked")
    void refreshesTokenResolvesStoreContextAndFindsProductsOverSse(@TempDir Path tempDir) throws Exception {
        Path tokenFile = tempDir.resolve(".silpo-tokens.json");
        SilpoTokenStore store = new SilpoTokenStore(tokenFile, objectMapper);
        store.saveAtomically(SilpoTokens.builder()
                .mcpUrl("https://mcp.silpo.ua/mcp")
                .tokenEndpoint("https://auth.silpo.ua/oauth/token")
                .clientId("client-42")
                .accessToken("expired-token")
                .refreshToken("refresh-1")
                .expiresAt(Instant.now().minusSeconds(120).toString())
                .build());

        SilpoProperties props = new SilpoProperties();
        props.setMcpUrl("https://mcp.silpo.ua/mcp");
        props.setTokensFile(tokenFile.toString());

        HttpClient httpClient = mock(HttpClient.class);
        AtomicInteger callCount = new AtomicInteger(0);
        AtomicReference<String> batchRequestBody = new AtomicReference<>();

        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(inv -> {
            HttpRequest req = inv.getArgument(0);
            URI uri = req.uri();
            int step = callCount.incrementAndGet();

            if (uri.toString().contains("/oauth/token")) {
                return mockResponse(200, "application/json", null, """
                        {"access_token":"fresh-token","refresh_token":"refresh-2","expires_in":3600,"token_type":"Bearer"}
                        """);
            }

            // Inspect MCP JSON-RPC calls in sequence
            if (step == 2) {
                // initialize
                return mockResponse(200, "application/json", "sess-1", """
                        {"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18"}}
                        """);
            }
            if (step == 3) {
                // notifications/initialized
                return mockResponse(202, "application/json", "sess-1", "");
            }
            if (step == 4) {
                // tools/list prefetch
                return mockResponse(200, "application/json", "sess-1", """
                        {"jsonrpc":"2.0","id":2,"result":{"tools":[]}}
                        """);
            }
            if (step == 5) {
                // silpo_get_my_shopping_cart
                return mockResponse(200, "application/json", "sess-1", """
                        {"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"{\\"exists\\":true,\\"cartId\\":\\"c-99\\"}"}]}}
                        """);
            }
            if (step == 6) {
                // silpo_get_shopping_cart_by_id: real shape, branch only in cart.shipments[0].branchId
                return mockResponse(200, "application/json", "sess-1", """
                        {"jsonrpc":"2.0","id":4,"result":{"content":[{"type":"text","text":"{\\"success\\":true,\\"cart\\":{\\"id\\":\\"c-99\\",\\"deliveryType\\":\\"DeliveryExpressByPromise\\",\\"shipments\\":[{\\"id\\":\\"s-1\\",\\"branchId\\":\\"br-7\\",\\"products\\":[]}]}}"}]}}
                        """);
            }
            if (step == 7) {
                // silpo_get_time_slots -> first slot unavailable, second available
                return mockResponse(200, "application/json", "sess-1", """
                        {"jsonrpc":"2.0","id":5,"result":{"content":[{"type":"text","text":"{\\"slots\\":[{\\"available\\":false,\\"start\\":\\"2026-11-30T14:00:00Z\\",\\"end\\":\\"2026-11-30T16:00:00Z\\"},{\\"available\\":true,\\"start\\":\\"2026-11-30T16:00:00Z\\",\\"end\\":\\"2026-11-30T18:00:00Z\\"}]}"}]}}
                        """);
            }
            // Capture silpo_find_products_batch JSON-RPC request body
            batchRequestBody.set(readBody(req));

            // silpo_find_products_batch returned over SSE text/event-stream in real Silpo format
            String sseBody = "event: message\n" +
                    "data: {\"jsonrpc\":\"2.0\",\"id\":6,\"result\":{\"structuredContent\":{" +
                    "\"success\":true,\"queries\":[{\"query\":\"Банани\",\"totalFound\":1,\"products\":[{" +
                    "\"id\":\"a1b2c3d4-uuid\",\"name\":\"Банани вагові\",\"price\":67.90,\"displayPrice\":\"67.90\"," +
                    "\"stock\":40,\"available\":true,\"weighted\":true,\"step\":0.1,\"displayRatio\":\"100г\",\"externalProductId\":12345," +
                    "\"slug\":\"banany-vagovi-12345\"" +
                    "}]}]}" +
                    "}}\n\n";
            return mockResponse(200, "text/event-stream", "sess-1", sseBody);
        });

        SilpoMcpClient client = new SilpoMcpClient(props, objectMapper, httpClient, store);
        StoreContext ctx = client.getStoreContext();

        assertThat(ctx.branchId()).isEqualTo("br-7");
        assertThat(ctx.deliveryType()).isEqualTo("DeliveryHome");
        assertThat(ctx.timeslotStart()).isEqualTo("2026-11-30T16:00:00Z");
        assertThat(ctx.timeslotEnd()).isEqualTo("2026-11-30T18:00:00Z");

        // Refreshed token must have been saved atomically
        SilpoTokens persisted = store.load();
        assertThat(persisted.getAccessToken()).isEqualTo("fresh-token");
        assertThat(persisted.getRefreshToken()).isEqualTo("refresh-2");

        Map<String, List<SilpoProductCandidate>> batch = client.findProductsBatch(ctx, List.of("Банани"));

        // Verify silpo_find_products_batch JSON-RPC arguments explicitly contain `products` array & required fields
        assertThat(batchRequestBody.get()).isNotBlank();
        JsonNode sentRpc = objectMapper.readTree(batchRequestBody.get());
        assertThat(sentRpc.path("method").asText()).isEqualTo("tools/call");
        assertThat(sentRpc.path("params").path("name").asText()).isEqualTo("silpo_find_products_batch");
        JsonNode sentArgs = sentRpc.path("params").path("arguments");
        assertThat(sentArgs.path("branchId").asText()).isEqualTo("br-7");
        assertThat(sentArgs.path("deliveryType").asText()).isEqualTo("DeliveryHome");
        assertThat(sentArgs.path("timeslotStart").asText()).isEqualTo("2026-11-30T16:00:00Z");
        assertThat(sentArgs.path("timeslotEnd").asText()).isEqualTo("2026-11-30T18:00:00Z");
        assertThat(sentArgs.path("limit").asInt()).isEqualTo(10);
        assertThat(sentArgs.path("products").isArray()).isTrue();
        assertThat(sentArgs.path("products")).hasSize(1);
        assertThat(sentArgs.path("products").get(0).asText()).isEqualTo("Банани");

        // Verify parsed candidates from `{ success, queries: [{ query, totalFound, products: [...] }] }`
        assertThat(batch.get("Банани")).hasSize(1);
        SilpoProductCandidate banana = batch.get("Банани").get(0);
        assertThat(banana.externalId()).isEqualTo(12345L);
        assertThat(banana.title()).isEqualTo("Банани вагові");
        assertThat(banana.price()).isEqualByComparingTo("67.90");
        assertThat(banana.weighted()).isTrue();
        assertThat(banana.displayRatio()).isEqualTo("100г");
        assertThat(banana.available()).isTrue();
        assertThat(banana.stock()).isEqualTo(40.0);
        assertThat(banana.reportedStock()).isEqualByComparingTo("40");
        assertThat(banana.slug()).isEqualTo("banany-vagovi-12345");
    }

    @Test
    @DisplayName("Fixed store app.silpo.store.*: branch from config, Silpo cart is never read")
    @SuppressWarnings("unchecked")
    void fixedStoreFromConfigSkipsCart(@TempDir Path tempDir) throws Exception {
        Path tokenFile = tempDir.resolve(".silpo-tokens.json");
        SilpoTokenStore store = new SilpoTokenStore(tokenFile, objectMapper);
        store.saveAtomically(SilpoTokens.builder()
                .mcpUrl("https://mcp.silpo.ua/mcp").tokenEndpoint("https://auth.silpo.ua/oauth/token")
                .clientId("client-42").accessToken("valid-token").refreshToken("refresh-1")
                .expiresAt(Instant.now().plusSeconds(3600).toString()).build());

        SilpoProperties props = new SilpoProperties();
        props.setMcpUrl("https://mcp.silpo.ua/mcp");
        props.setTokensFile(tokenFile.toString());
        props.getStore().setBranchId("1edb6b68-3321-6ff6-9ff3-b1c3429a642e");
        props.getStore().setDeliveryType("DeliveryHome");
        props.getStore().setLabel("Одеса, вул. Євгена Танцюри, 51");

        HttpClient httpClient = mock(HttpClient.class);
        List<String> toolsCalled = new java.util.concurrent.CopyOnWriteArrayList<>();
        AtomicReference<String> slotsBody = new AtomicReference<>();
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(inv -> {
            String body = readBody(inv.getArgument(0));
            JsonNode rpc = objectMapper.readTree(body);
            String method = rpc.path("method").asText();
            if ("initialize".equals(method)) {
                return mockResponse(200, "application/json", "sess-1",
                        "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"protocolVersion\":\"2025-06-18\"}}");
            }
            if ("tools/list".equals(method)) {
                return mockResponse(200, "application/json", "sess-1",
                        "{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"tools\":[]}}");
            }
            if (!"tools/call".equals(method)) {
                return mockResponse(202, "application/json", "sess-1", "");
            }
            String tool = rpc.path("params").path("name").asText();
            toolsCalled.add(tool);
            if ("silpo_get_time_slots".equals(tool)) {
                slotsBody.set(body);
                return mockResponse(200, "application/json", "sess-1", """
                        {"jsonrpc":"2.0","id":5,"result":{"content":[{"type":"text","text":"{\\"slots\\":[{\\"available\\":true,\\"start\\":\\"2026-12-09T08:00:00Z\\",\\"end\\":\\"2026-12-09T10:00:00Z\\"}]}"}]}}
                        """);
            }
            return mockResponse(200, "application/json", "sess-1",
                    "{\"jsonrpc\":\"2.0\",\"id\":9,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"{}\"}]}}");
        });

        StoreContext ctx = new SilpoMcpClient(props, objectMapper, httpClient, store).getStoreContext();

        assertThat(ctx.branchId()).isEqualTo("1edb6b68-3321-6ff6-9ff3-b1c3429a642e");
        assertThat(ctx.deliveryType()).isEqualTo("DeliveryHome");
        assertThat(ctx.source()).isEqualTo("config");
        assertThat(ctx.branchName()).isEqualTo("Одеса, вул. Євгена Танцюри, 51");
        assertThat(ctx.timeslotStart()).isEqualTo("2026-12-09T08:00:00Z");
        assertThat(toolsCalled).containsExactly("silpo_get_time_slots");
        assertThat(slotsBody.get()).contains("1edb6b68-3321-6ff6-9ff3-b1c3429a642e");
    }

    private String readBody(HttpRequest req) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        req.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<>() {
            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(ByteBuffer item) {
                byte[] bytes = new byte[item.remaining()];
                item.get(bytes);
                out.writeBytes(bytes);
            }

            @Override
            public void onError(Throwable throwable) {
                throw new RuntimeException(throwable);
            }

            @Override
            public void onComplete() {}
        });
        return out.toString(StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    private HttpResponse<String> mockResponse(int status, String contentType, String sessionId, String body) {
        HttpResponse<String> resp = mock(HttpResponse.class);
        when(resp.statusCode()).thenReturn(status);
        when(resp.body()).thenReturn(body);
        Map<String, List<String>> headersMap = sessionId != null
                ? Map.of("Content-Type", List.of(contentType), "Mcp-Session-Id", List.of(sessionId))
                : Map.of("Content-Type", List.of(contentType));
        when(resp.headers()).thenReturn(HttpHeaders.of(headersMap, (a, b) -> true));
        return resp;
    }
}
