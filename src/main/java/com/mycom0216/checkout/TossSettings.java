package com.mycom0216.checkout;

import java.net.URI;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static com.mycom0216.checkout.Models.PaymentConfig;

// 시작 시 결제 모드, 키 종류, 콜백 주소 조합을 검사한다. 기본값은 결제 비활성화다.
@Component
final class TossSettings {
    final String mode, clientKey, secretKey, baseUrl, adminToken;
    TossSettings(@Value("${checkout.mode:disabled}") String mode,
                 @Value("${checkout.toss.client-key:}") String clientKey,
                 @Value("${checkout.toss.secret-key:}") String secretKey,
                 @Value("${checkout.base-url:http://localhost:8080}") String baseUrl,
                 @Value("${checkout.admin-token:}") String adminToken,
                 @Value("${spring.datasource.url}") String database,
                 @Value("${checkout.seed-catalog:true}") boolean seedCatalog) {
        this.mode = mode;
        this.clientKey = clientKey;
        this.secretKey = secretKey;
        this.baseUrl = baseUrl.strip().replaceFirst("/$", "");
        this.adminToken = adminToken;
        URI origin = URI.create(this.baseUrl);
        boolean https = "https".equals(origin.getScheme());
        boolean local = origin.getHost() != null && Set.of("localhost", "127.0.0.1").contains(origin.getHost());
        if (origin.getHost() == null || origin.getUserInfo() != null || origin.getQuery() != null
                || origin.getFragment() != null || !origin.getPath().isEmpty()
                || !(https || (local && "http".equals(origin.getScheme()))))
            throw new IllegalStateException("Configure checkout.base-url as an HTTPS origin or localhost.");
        if (!(mode.equals("disabled") || mode.equals("test") || mode.equals("live")))
            throw new IllegalStateException("Select one of disabled/test/live.");
        if (enabled() && (!clientKey.matches(mode + "_ck_[A-Za-z0-9_-]+")
                || !secretKey.matches(mode + "_sk_[A-Za-z0-9_-]+")))
            throw new IllegalStateException("Configure matching Toss Payments API integration key types.");
        // 운영 환경이 실수로 데모 카탈로그나 파일 DB를 쓰지 못하도록 시작 단계에서 검증한다.
        if (mode.equals("live") && (!https || local || !database.startsWith("jdbc:postgresql:") || seedCatalog))
            throw new IllegalStateException("Live mode requires a public HTTPS origin, a PostgreSQL database and no demo catalog.");
        if (!adminToken.isBlank() && !adminToken.matches("[A-Za-z0-9_-]{32,128}"))
            throw new IllegalStateException("The optional admin token must have at least 32 URL-safe characters.");
    }
    boolean enabled() { return !mode.equals("disabled"); }
    // 결제창에 필요한 공개 키만 브라우저에 보낸다. 승인용 비밀 키는 서버에만 둔다.
    PaymentConfig publicConfig() { return new PaymentConfig(enabled(), mode, enabled() ? clientKey : null, baseUrl); }
}
