package com.mycom0216.checkout;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:checkout-test;DB_CLOSE_DELAY=-1"
})
class CheckoutHttpTest {
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;

    @Test
    void orderAndApprovedPayment() {
        var catalog = http.getForEntity("/api/products", JsonNode.class);
        assertThat(catalog.getStatusCode().value()).isEqualTo(200);
        assertThat(body(catalog).get(0).path("id").asText()).isEqualTo("P100");
        assertThat(body(catalog).get(0).path("price").asLong()).isEqualTo(12_000);
        var response = postOrder(Map.of("items", List.of(
                Map.of("productId", "P200", "quantity", 1),
                Map.of("productId", "P100", "quantity", 2))));
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        var order = body(response);
        String id = order.path("id").asText();
        assertThat(response.getHeaders().getLocation().toString()).isEqualTo("/api/orders/" + id);
        assertThat(order.path("status").asText()).isEqualTo("PENDING");
        assertThat(order.path("totalAmount").asLong()).isEqualTo(52_000);
        assertThat(order.path("items").get(0).path("unitPrice").asLong()).isEqualTo(12_000);
        assertThat(order.path("items").get(0).path("lineTotal").asLong()).isEqualTo(24_000);
        assertThat(body(http.getForEntity("/api/orders/" + id, JsonNode.class))).isEqualTo(order);
        var payment = pay(id, "receipt-1", 52_000, "APPROVE");
        assertThat(payment.getStatusCode().value()).isEqualTo(200);
        assertThat(body(payment).path("status").asText()).isEqualTo("APPROVED");
        assertThat(body(payment).path("orderStatus").asText()).isEqualTo("PAID");
        assertThat(body(http.getForEntity("/api/orders/" + id, JsonNode.class)).path("status").asText()).isEqualTo("PAID");
        assertThat(http.getForEntity("/actuator/health", JsonNode.class).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void orderKeepsCatalogSnapshotAfterProductPriceChanges() {
        String id = freshOrder();
        db.update("UPDATE products SET price = ?, name = ? WHERE id = ?", 18_000, "Renamed Studio Mug", "P100");
        try {
            var order = body(http.getForEntity("/api/orders/" + id, JsonNode.class));
            assertThat(order.path("totalAmount").asLong()).isEqualTo(12_000);
            assertThat(order.path("items").get(0).path("unitPrice").asLong()).isEqualTo(12_000);
            assertThat(order.path("items").get(0).path("productName").asText()).isEqualTo("Studio Mug");
            var response = pay(id, "snapshot", 12_000, "APPROVE");
            assertThat(response.getStatusCode().value()).isEqualTo(200);
            assertThat(body(response).path("amount").asLong()).isEqualTo(12_000);
        } finally {
            db.update("UPDATE products SET price = ?, name = ? WHERE id = ?", 12_000, "Studio Mug", "P100");
        }
    }

    @Test
    void rejectsInvalidOrdersAndPaymentInputs() {
        error(postOrder(Map.of("items", List.of())), 400, "INVALID_REQUEST");
        error(postOrder("{\"items\":[null]}"), 400, "INVALID_REQUEST");
        error(postOrder("{\"items\":[{\"productId\":\"P100\",\"quantity\":1.5}]}"), 400, "INVALID_REQUEST");
        error(postOrder("{\"items\":[{\"productId\":\"P100\",\"quantity\":\"2\"}]}"), 400, "INVALID_REQUEST");
        error(postOrder(Map.of("items", List.of(Map.of("productId", "P100", "quantity", 101)))), 400, "INVALID_REQUEST");
        error(postOrder(Map.of("items", List.of(Map.of("productId", "P999", "quantity", 1)))), 404, "PRODUCT_NOT_FOUND");
        error(postOrder(Map.of("items", List.of(Map.of("productId", "P100", "quantity", 1),
                Map.of("productId", "P100", "quantity", 2)))), 400, "INVALID_REQUEST");
        error(http.getForEntity("/api/orders/not-a-uuid", JsonNode.class), 400, "INVALID_REQUEST");
        error(http.getForEntity("/api/orders/" + UUID.randomUUID(), JsonNode.class), 404, "ORDER_NOT_FOUND");
        error(pay(UUID.randomUUID().toString(), "key", 12_000, "APPROVE"), 404, "ORDER_NOT_FOUND");
        var id = freshOrder();
        error(pay(id, "key", 11_999, "APPROVE"), 400, "AMOUNT_MISMATCH");
        error(pay(id, null, 12_000, "APPROVE"), 400, "INVALID_REQUEST");
        error(pay(id, "invalid/key", 12_000, "APPROVE"), 400, "INVALID_REQUEST");
        error(pay(id, "key", 12_000, "unknown"), 400, "INVALID_REQUEST");
        assertThat(body(pay(id, "key", 12_000, "APPROVE")).path("status").asText()).isEqualTo("APPROVED");
    }

    @Test
    void replaysSamePayloadAndRejectsAChangedOrAdditionalRequest() {
        String id = freshOrder();
        var approval = pay(id, "replay-key", 12_000, "APPROVE");
        assertThat(approval.getStatusCode().value()).isEqualTo(200);
        assertThat(body(pay(id, "replay-key", 12_000, "APPROVE"))).isEqualTo(body(approval));
        error(pay(id, "replay-key", 13_000, "APPROVE"), 409, "IDEMPOTENCY_CONFLICT");
        error(pay(id, "replay-key", 12_000, "DECLINE"), 409, "IDEMPOTENCY_CONFLICT");
        error(pay(id, "other-key", 12_000, "APPROVE"), 409, "ORDER_ALREADY_PAID");
        assertThat(attempts(id)).isEqualTo(1);
    }

    @Test
    void retriesDeclineWithNewKeyAndReplaysOriginalBusinessState() {
        String id = freshOrder();
        var decline = pay(id, "decline-key", 12_000, "DECLINE");
        assertThat(decline.getStatusCode().value()).isEqualTo(200);
        assertThat(body(decline).path("status").asText()).isEqualTo("DECLINED");
        assertThat(body(decline).path("orderStatus").asText()).isEqualTo("PENDING");
        assertThat(body(http.getForEntity("/api/orders/" + id, JsonNode.class)).path("status").asText()).isEqualTo("PENDING");
        error(pay(id, "decline-key", 12_000, "APPROVE"), 409, "IDEMPOTENCY_CONFLICT");
        assertThat(body(pay(id, "retry-key", 12_000, "APPROVE")).path("orderStatus").asText()).isEqualTo("PAID");
        assertThat(body(pay(id, "decline-key", 12_000, "DECLINE"))).isEqualTo(body(decline));
        assertThat(attempts(id)).isEqualTo(2);
    }

    @Test
    void concurrentSameKeyCommitsOneAttemptAndReturnsSameBody() throws Exception {
        String id = freshOrder();
        var responses = concurrentPay(id, "same", "same");
        assertThat(responses).allMatch(r -> r.getStatusCode().value() == 200);
        assertThat(body(responses.get(0))).isEqualTo(body(responses.get(1)));
        assertThat(attempts(id)).isEqualTo(1);
    }

    @Test
    void concurrentDifferentKeysCommitAtMostOneApproval() throws Exception {
        String id = freshOrder();
        var responses = concurrentPay(id, "one", "two");
        assertThat(responses.stream().map(r -> r.getStatusCode().value())).containsExactlyInAnyOrder(200, 409);
        var conflict = responses.stream().filter(r -> r.getStatusCode().value() == 409).findFirst().orElseThrow();
        error(conflict, 409, "ORDER_ALREADY_PAID");
        assertThat(attempts(id)).isEqualTo(1);
    }

    private List<ResponseEntity<JsonNode>> concurrentPay(String id, String key1, String key2) throws Exception {
        var gate = new CyclicBarrier(2);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(() -> { gate.await(5, TimeUnit.SECONDS); return pay(id, key1, 12_000, "APPROVE"); });
            var second = workers.submit(() -> { gate.await(5, TimeUnit.SECONDS); return pay(id, key2, 12_000, "APPROVE"); });
            return List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        } finally {
            workers.shutdownNow();
        }
    }

    private int attempts(String id) {
        return db.queryForObject("SELECT COUNT(*) FROM payments WHERE order_id = ?", Integer.class, UUID.fromString(id));
    }
    private String freshOrder() {
        var response = postOrder(Map.of("items", List.of(Map.of("productId", "P100", "quantity", 1))));
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        return body(response).path("id").asText();
    }
    private ResponseEntity<JsonNode> postOrder(Object payload) {
        return post("/api/orders", null, payload);
    }
    private ResponseEntity<JsonNode> pay(String id, String key, long amount, String outcome) {
        return post("/api/orders/" + id + "/payments", key, Map.of("amount", amount, "outcome", outcome));
    }
    private ResponseEntity<JsonNode> post(String path, String key, Object payload) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (key != null) headers.set("Idempotency-Key", key);
        return http.postForEntity(path, new HttpEntity<>(payload, headers), JsonNode.class);
    }
    private static JsonNode body(ResponseEntity<JsonNode> response) {
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }
    private static void error(ResponseEntity<JsonNode> response, int status, String code) {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(body(response).path("code").asText()).isEqualTo(code);
    }
}
