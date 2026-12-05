package com.mycom0216.checkout;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import static org.assertj.core.api.Assertions.assertThat;

// 실제 앱 HTTP 포트를 실행하되 결제대행사 경계만 로컬 서버로 대체한다. 실결제는 발생하지 않는다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=${checkout.test.datasource:jdbc:h2:mem:checkout_http;DB_CLOSE_DELAY=-1}",
        "spring.datasource.username=${checkout.test.username:sa}",
        "checkout.mode=test", "checkout.toss.client-key=test_ck_http", "checkout.toss.secret-key=test_sk_http",
        "checkout.admin-token=LOCAL_TEST_ONLY_01234567890123456789"
})
class CheckoutHttpTest {
    private static final String ADMIN = "Bearer LOCAL_TEST_ONLY_01234567890123456789";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AtomicInteger CONFIRMS = new AtomicInteger(), CANCELS = new AtomicInteger();
    private static final Map<String, JsonNode> PAID = new ConcurrentHashMap<>();
    private static final Set<String> KEYS = ConcurrentHashMap.newKeySet();
    private static final Map<String, String> PROVIDER_IDS = new ConcurrentHashMap<>();
    private static HttpServer stub;
    private static ExecutorService workers;
    private final HttpClient http = HttpClient.newHttpClient();
    @LocalServerPort int port;

    @TestConfiguration
    static class Boundary {
        @Bean @Primary TossGateway fakeHttpsBoundary() throws IOException {
            stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            stub.createContext("/v1/payments", CheckoutHttpTest::remote);
            workers = Executors.newCachedThreadPool();
            stub.setExecutor(workers);
            stub.start();
            return new TossGateway("test_sk_http", "http://127.0.0.1:" + stub.getAddress().getPort());
        }
    }

    @AfterAll static void stop() { if (stub != null) stub.stop(0); if (workers != null) workers.shutdownNow(); }

    @Test void hostedCheckoutAndCallbackRoutesAreServedAndSecretIsNotExposed() throws Exception {
        var page = request("GET", "/", null, null, null);
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body()).contains("https://js.tosspayments.com/v2/standard", "/checkout.js");
        assertThat(request("GET", "/payment-success.html?paymentKey=do-not-render", null, null, null).body())
                .contains("결제 결과").doesNotContain("do-not-render");
        assertThat(page.headers().firstValue("referrer-policy")).hasValue("no-referrer");
        var config = request("GET", "/api/payment-config", null, null, null);
        assertThat(config.body()).contains("test_ck_http").doesNotContain("test_sk_http", "LOCAL_TEST_ONLY");
    }

    @Test void orderUsesServerPriceAndRequiresTokenForRead() throws Exception {
        var order = order();
        assertThat(order.amount).isEqualTo(24000);
        assertThat(request("GET", order.path(), null, null, null).statusCode()).isEqualTo(404);
        assertThat(request("GET", order.path(), null, "other-token", null).statusCode()).isEqualTo(404);
        assertThat(request("GET", order.path(), null, order.token, null).statusCode()).isEqualTo(200);
    }

    @Test void browserCannotForgeAmountOrCallLegacySimulation() throws Exception {
        var order = order();
        int before = CONFIRMS.get();
        assertThat(confirm(order, key("ok"), 123).statusCode()).isEqualTo(400);
        assertThat(request("POST", order.path() + "/payments", "{\"amount\":24000,\"outcome\":\"APPROVE\"}", order.token, null)
                .statusCode()).isEqualTo(404);
        assertThat(CONFIRMS.get()).isEqualTo(before);
    }

    @Test void allowsOneBoundPaymentAndReplaysWithoutSecondProviderRequest() throws Exception {
        var order = order();
        String key = key("ok");
        assertStatus(confirm(order, key, order.amount), "PAID");
        int after = CONFIRMS.get();
        assertStatus(confirm(order, key, order.amount), "PAID");
        assertThat(confirm(order, key("ok"), order.amount).statusCode()).isEqualTo(409);
        assertThat(CONFIRMS.get()).isEqualTo(after);
        assertThat(PROVIDER_IDS.get(key)).isNotBlank();
    }

    // 같은 주문에 서로 다른 인증이 동시에 도착할 때 한 건만 연결되는지 확인한다.
    @Test void concurrentDifferentKeysOnlyApproveOne() throws Exception {
        var order = order();
        try (var pool = new Pool()) {
            var a = pool.executor.submit(() -> confirm(order, key("ok"), order.amount));
            var b = pool.executor.submit(() -> confirm(order, key("ok"), order.amount));
            assertThat(java.util.List.of(a.get().statusCode(), b.get().statusCode())).containsExactlyInAnyOrder(200, 409);
        }
    }

    @Test void concurrentSameKeyReusesPersistedProviderIdempotencyKey() throws Exception {
        var order = order();
        String pay = key("slow");
        try (var pool = new Pool()) {
            var a = pool.executor.submit(() -> confirm(order, pay, order.amount));
            var b = pool.executor.submit(() -> confirm(order, pay, order.amount));
            assertStatus(a.get(), "PAID");
            assertStatus(b.get(), "PAID");
        }
        assertThat(KEYS).contains("confirm:" + pay + ":" + PROVIDER_IDS.get(pay));
    }

    // 승인 요청 결과가 불확실해도 같은 주문을 조회해서 상태를 복구하는 경로를 검증한다.
    @Test void uncertainApprovalRecoversViaGatewayLookup() throws Exception {
        var order = order();
        assertStatus(confirm(order, key("lost"), order.amount), "PAID");
    }

    @Test void rejectionAndUnverifiedProviderResponseNeverBecomePaid() throws Exception {
        var rejected = order();
        assertStatus(confirm(rejected, key("decline"), rejected.amount), "FAILED");
        var wrong = order();
        assertStatus(confirm(wrong, key("wrong"), wrong.amount), "CONFIRMING");
        assertStatus(request("GET", wrong.path(), null, wrong.token, null), "CONFIRMING");
    }

    @Test void cancellationRequiresAdminAndReplaysResults() throws Exception {
        var order = order();
        assertStatus(confirm(order, key("ok"), order.amount), "PAID");
        String url = "/api/admin/orders/" + order.id + "/payment/cancel";
        String reason = "{\"reason\":\"구매자 요청\"}";
        assertThat(request("POST", url, reason, order.token, null).statusCode()).isEqualTo(404);
        int before = CANCELS.get();
        assertStatus(request("POST", url, reason, null, ADMIN), "CANCELLED");
        assertStatus(request("POST", url, reason, null, ADMIN), "CANCELLED");
        assertThat(CANCELS.get()).isEqualTo(before + 1);
    }

    @Test void adminReconciliationReflectsExternalPartialCancellation() throws Exception {
        var order = order();
        String key = key("ok");
        assertStatus(confirm(order, key, order.amount), "PAID");
        PAID.put(key, pg(key, order.id, order.amount, "PARTIAL_CANCELED"));
        assertStatus(request("POST", "/api/admin/orders/" + order.id + "/payment/reconcile", null, null, ADMIN), "REVIEW");
    }

    // 관리용 대사에서 PG 확인 실패를 저장된 상태나 성공 응답으로 숨기지 않는지 검증한다.
    @Test void reconciliationReportsMissingOrUnverifiedPgDataWithoutRewritingLocalState() throws Exception {
        var pending = order();
        String unstarted = "/api/admin/orders/" + pending.id + "/payment/reconcile";
        var notReady = request("POST", unstarted, null, null, ADMIN);
        assertThat(notReady.statusCode()).isEqualTo(409);
        assertThat(JSON.readTree(notReady.body()).get("code").asText()).isEqualTo("PAYMENT_NOT_STARTED");

        var order = order();
        String key = key("ok");
        assertStatus(confirm(order, key, order.amount), "PAID");
        String url = "/api/admin/orders/" + order.id + "/payment/reconcile";

        // An upstream error must not look like a fresh verification of the previous PAID state.
        PAID.remove(key);
        var unavailable = request("POST", url, null, null, ADMIN);
        assertThat(unavailable.statusCode()).isEqualTo(502);
        assertThat(JSON.readTree(unavailable.body()).get("code").asText()).isEqualTo("PAYMENT_LOOKUP_UNVERIFIED");
        assertThat(unavailable.body()).doesNotContain(key, "NOT_FOUND_PAYMENT");
        assertStatus(request("GET", order.path(), null, order.token, null), "PAID");

        PAID.put(key, pg(key, order.id, order.amount + 1, "DONE"));
        assertThat(request("POST", url, null, null, ADMIN).statusCode()).isEqualTo(502);
        assertStatus(request("GET", order.path(), null, order.token, null), "PAID");

        for (String conflicting : java.util.List.of("NOT_A_PG_STATUS", "IN_PROGRESS", "ABORTED")) {
            PAID.put(key, pg(key, order.id, order.amount, conflicting));
            assertThat(request("POST", url, null, null, ADMIN).statusCode()).isEqualTo(502);
            assertStatus(request("GET", order.path(), null, order.token, null), "PAID");
        }

        PAID.put(key, pg(key, order.id, order.amount, "CANCELED"));
        assertStatus(request("POST", url, null, null, ADMIN), "CANCELLED");
        PAID.put(key, pg(key, order.id, order.amount, "DONE"));
        assertThat(request("POST", url, null, null, ADMIN).statusCode()).isEqualTo(502);
        assertStatus(request("GET", order.path(), null, order.token, null), "CANCELLED");
    }

    private static void remote(HttpExchange x) throws IOException {
        try {
            String auth = "Basic " + Base64.getEncoder().encodeToString("test_sk_http:".getBytes(StandardCharsets.US_ASCII));
            if (!auth.equals(x.getRequestHeaders().getFirst("Authorization"))) {
                send(x, 401, Map.of("code","UNAUTHORIZED_KEY"));
                return;
            }
            String suffix = x.getRequestURI().getPath().substring("/v1/payments/".length());
            if (x.getRequestMethod().equals("GET")) {
                var state = PAID.get(suffix);
                if (state == null) send(x, 404, Map.of("code", "NOT_FOUND_PAYMENT"));
                else send(x, 200, state);
                return;
            }
            String idempotency = x.getRequestHeaders().getFirst("Idempotency-Key");
            UUID.fromString(idempotency);
            var data = JSON.readTree(x.getRequestBody());
            if (suffix.equals("confirm")) {
                CONFIRMS.incrementAndGet();
                String pay = data.get("paymentKey").asText();
                String earlier = PROVIDER_IDS.putIfAbsent(pay, idempotency);
                if (earlier != null && !earlier.equals(idempotency)) {
                    send(x, 499, Map.of("code","ID_CHANGED"));
                    return;
                }
                KEYS.add("confirm:" + pay + ":" + idempotency);
                if (pay.startsWith("decline")) {
                    send(x, 400, Map.of("code","REJECT_CARD_COMPANY"));
                    return;
                }
                long total = data.get("amount").asLong();
                var pg = pg(pay, data.get("orderId").asText(), total + (pay.startsWith("wrong") ? 1 : 0), "DONE");
                PAID.put(pay, pg);
                if (pay.startsWith("slow")) {
                    try { Thread.sleep(250); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
                if (pay.startsWith("lost")) send(x, 502, Map.of("code", "PROVIDER_ERROR"));
                else send(x, 200, pg);
            } else if (suffix.endsWith("/cancel")) {
                CANCELS.incrementAndGet();
                String pay = suffix.substring(0, suffix.length() - "/cancel".length());
                var old = PAID.get(pay);
                assertThat(data.get("cancelReason").asText()).isNotBlank();
                var pg = pg(pay, old.get("orderId").asText(), old.get("totalAmount").asLong(), "CANCELED");
                PAID.put(pay, pg);
                send(x, 200, pg);
            } else send(x, 404, Map.of("code","UNKNOWN"));
        } finally { x.close(); }
    }

    private static JsonNode pg(String key, String id, long amount, String state) {
        return JSON.valueToTree(Map.of("paymentKey", key, "orderId", id, "totalAmount", amount, "status", state,
                "currency", "KRW", "balanceAmount", state.equals("CANCELED") ? 0 : amount, "extraField", "ignored"));
    }
    private static void send(HttpExchange x, int status, Object value) throws IOException {
        byte[] json = JSON.writeValueAsBytes(value);
        x.getResponseHeaders().add("Content-Type", "application/json");
        x.sendResponseHeaders(status, json.length);
        x.getResponseBody().write(json);
    }
    private static String key(String prefix) { return prefix + "_" + UUID.randomUUID(); }
    private Order order() throws Exception {
        var result = request("POST", "/api/orders", "{\"items\":[{\"productId\":\"P100\",\"quantity\":2}]}", null, null);
        assertThat(result.statusCode()).isEqualTo(201);
        var payload = JSON.readTree(result.body());
        return new Order(payload.at("/order/id").asText(), payload.get("checkoutToken").asText(),
                payload.at("/order/totalAmount").asLong());
    }
    private HttpResponse<String> confirm(Order order, String payment, long amount) throws Exception {
        return request("POST", order.path() + "/payment/confirm", JSON.writeValueAsString(Map.of(
                "paymentKey", payment, "amount", amount)), order.token, null);
    }
    private HttpResponse<String> request(String method, String path, String body, String token, String admin) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(12));
        if (token != null) request.header("X-Checkout-Token", token);
        if (admin != null) request.header("Authorization", admin);
        if (body != null) request.header("Content-Type", "application/json");
        return http.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() :
                HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
    private static void assertStatus(HttpResponse<String> response, String status) throws IOException {
        assertThat(response.statusCode()).withFailMessage(response.body()).isEqualTo(200);
        assertThat(JSON.readTree(response.body()).get("status").asText()).isEqualTo(status);
    }
    private record Order(String id, String token, long amount) { String path() { return "/api/orders/" + id; } }
    private static class Pool implements AutoCloseable {
        final ExecutorService executor = Executors.newFixedThreadPool(2);
        public void close() { executor.shutdownNow(); }
    }
}
