package com.mycom0216.checkout;

import org.springframework.http.HttpStatus;

final class CheckoutException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    CheckoutException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    HttpStatus status() { return status; }
    String code() { return code; }
}
