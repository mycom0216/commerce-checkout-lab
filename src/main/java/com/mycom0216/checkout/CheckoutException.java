package com.mycom0216.checkout;

import org.springframework.http.HttpStatus;

// 내부 예외 정보 대신 HTTP 상태와 안정적인 오류 코드를 API 계층에 전달한다.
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
