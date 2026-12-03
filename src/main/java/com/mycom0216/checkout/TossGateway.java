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
    private PgPayment post(String uri, String idempotency, Map<String, ?> body) {
        try {
            return client.post().uri(uri).contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", idempotency).body(body).retrieve().body(PgPayment.class);
        } catch (RestClientException e) { throw toFailure(e); }
    }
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
