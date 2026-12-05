package com.mycom0216.checkout;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// 이 패키지를 기준으로 컨트롤러·서비스·설정 빈을 찾아 HTTP 서버를 시작한다.
@SpringBootApplication
public class CheckoutApplication {
    public static void main(String[] args) {
        // Allow running locally only by default. This intentionally unauthenticated demo is not a payment service.
        SpringApplication.run(CheckoutApplication.class, args);
    }
}
