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
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Content-Security-Policy",
                "default-src 'self'; script-src 'self' https://js.tosspayments.com; "
                + "connect-src 'self' https://*.tosspayments.com; style-src 'self' 'unsafe-inline'; "
                + "img-src 'self' data: https://*.tosspayments.com; frame-src https://*.tosspayments.com; "
                + "frame-ancestors 'none'; object-src 'none'; base-uri 'none'");
        chain.doFilter(request, response);
    }
}
