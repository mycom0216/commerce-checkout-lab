package com.mycom0216.checkout;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import static com.mycom0216.checkout.Models.ErrorResponse;

// 비즈니스 오류와 잘못된 HTTP 입력을 일정한 JSON 구조로 응답해 클라이언트가 구분하게 한다.
@RestControllerAdvice
class CheckoutErrors {
    @ExceptionHandler(CheckoutException.class)
    ResponseEntity<ErrorResponse> business(CheckoutException error) {
        return ResponseEntity.status(error.status()).body(new ErrorResponse(error.code(), error.getMessage()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, MissingRequestHeaderException.class,
            HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorResponse> invalid() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("INVALID_REQUEST", "Request body, path or required header is invalid."));
    }
}
