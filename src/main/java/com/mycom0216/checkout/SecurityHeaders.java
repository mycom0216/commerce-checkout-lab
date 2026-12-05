package com.mycom0216.checkout;

import java.io.IOException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
class SecurityHeaders extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 주문 응답을 캐시에 남기지 않고, 콜백 주소가 다른 사이트로 참조 URL에 실리는 것을 막는다.
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        // 결제 SDK와 PG 프레임에 필요한 출처는 허용하되 앱 자체를 다른 사이트가 프레임에 넣지 못하게 한다.
        response.setHeader("Content-Security-Policy",
                "default-src 'self'; script-src 'self' https://js.tosspayments.com; "
                + "connect-src 'self' https://*.tosspayments.com; style-src 'self' 'unsafe-inline'; "
                + "img-src 'self' data: https://*.tosspayments.com; frame-src https://*.tosspayments.com; "
                + "frame-ancestors 'none'; object-src 'none'; base-uri 'none'");
        chain.doFilter(request, response);
    }
}
