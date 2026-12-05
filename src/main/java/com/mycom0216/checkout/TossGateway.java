package com.mycom0216.checkout;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

// PG HTTP 통신만 담당한다. 주문 상태를 바꿀지는 PaymentService가 응답을 대조한 뒤 결정한다.
@Component
class TossGateway {
    private final RestClient client;
    @Autowired
    TossGateway(TossSettings config) { this(config.secretKey, "https://api.tosspayments.com"); }
    // Package-private constructor permits wire-level tests against a local stub only.
    TossGateway(String secret, String baseUrl) {
        var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build());
        requests.setReadTimeout(Duration.ofSeconds(65));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(requests)
                .defaultHeaders(h -> h.setBasicAuth(secret, "")).build();
    }
    PgPayment confirm(String key, String orderId, long amount, String idempotency) {
        return post("/v1/payments/confirm", idempotency,
                Map.of("paymentKey", key, "orderId", orderId, "amount", amount));
    }
    PgPayment cancel(String key, String reason, String idempotency) {
        return post("/v1/payments/" + key + "/cancel", idempotency, Map.of("cancelReason", reason));
    }
    PgPayment lookup(String key) {
        try {
            return client.get().uri("/v1/payments/{key}", key).retrieve().body(PgPayment.class);
        } catch (RestClientException e) { throw toFailure(e); }
    }
    // 저장된 요청 식별자를 승인·취소 헤더에 싣는다. 재시도가 발생해도 논리적으로 같은 요청이다.
    private PgPayment post(String uri, String idempotency, Map<String, ?> body) {
        try {
            return client.post().uri(uri).contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", idempotency).body(body).retrieve().body(PgPayment.class);
        } catch (RestClientException e) { throw toFailure(e); }
    }
    // 승인 판단에 필요한 PG 오류 코드만 남기고, 인식할 수 없는 응답은 미확인으로 취급한다.
    private static PgFailure toFailure(RestClientException e) {
        if (e instanceof RestClientResponseException r) {
            try {
                var error = r.getResponseBodyAs(PgError.class);
                if (error != null && error.code() != null) return new PgFailure(error.code());
            } catch (RuntimeException ignored) { /* no upstream body in logs/client */ }
        }
        return new PgFailure("UNVERIFIED");
    }
    @JsonIgnoreProperties(ignoreUnknown = true)
    record PgPayment(String paymentKey, String orderId, String status, String currency, Long totalAmount, Long balanceAmount) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    record PgError(String code) {}
    static final class PgFailure extends RuntimeException {
        PgFailure(String code) { super(code); }
    }
}
