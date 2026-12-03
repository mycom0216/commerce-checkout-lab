package com.mycom0216.checkout;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class CheckoutApplication {
    public static void main(String[] args) {
        // Allow running locally only by default. This intentionally unauthenticated demo is not a payment service.
        SpringApplication.run(CheckoutApplication.class, args);
    }
}
