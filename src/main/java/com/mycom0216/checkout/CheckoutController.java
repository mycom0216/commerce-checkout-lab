package com.mycom0216.checkout;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import static com.mycom0216.checkout.Models.*;

// HTTP 요청을 주문과 결제 서비스로 전달한다. 금액 확정이나 PG 상태 판단은 여기서 하지 않는다.
@RestController
@RequestMapping("/api")
public class CheckoutController {
    private final CheckoutService service;
    private final PaymentService payments;
    private final TossSettings settings;

    CheckoutController(CheckoutService service, PaymentService payments, TossSettings settings) {
        this.service = service;
        this.payments = payments;
        this.settings = settings;
    }

    @GetMapping("/products")
    public List<Product> products() { return service.products(); }

    // 이 API는 브라우저가 결제창을 초기화하는 데 필요한 공개 설정만 제공합니다.
    // PG 승인에 쓰는 서버 시크릿은 공개 응답에 넣지 않습니다. 새 설정을 추가할 때는 브라우저 공개 가능 여부를 먼저 구분하세요.
    @GetMapping("/payment-config")
    public PaymentConfig paymentConfig() { return settings.publicConfig(); }

    // 입력 DTO를 검증하고, 생성된 주문 위치와 한 번만 발급하는 조회용 토큰을 반환한다.
    @PostMapping("/orders")
    public ResponseEntity<CreatedOrder> createOrder(@Valid @RequestBody OrderRequest request) {
        var order = service.createOrder(request);
        return ResponseEntity.created(URI.create("/api/orders/" + order.order().id())).body(order);
    }

    @GetMapping("/orders/{id}")
    public Order getOrder(@PathVariable UUID id, @RequestHeader(value = "X-Checkout-Token", required = false) String token) {
        return service.order(id, token);
    }

    @PostMapping("/orders/{id}/payment/confirm")
    public PaymentResult confirm(@PathVariable UUID id, @RequestHeader(value = "X-Checkout-Token", required = false) String token,
                                 @Valid @RequestBody ConfirmRequest request) {
        return payments.confirm(id, token, request);
    }

    // 구매자 조회 토큰과 별개로, 취소·대사는 운영자 Authorization 헤더를 사용한다.
    @PostMapping("/admin/orders/{id}/payment/cancel")
    public PaymentResult cancel(@PathVariable UUID id, @RequestHeader(value = "Authorization", required = false) String authorization,
                                @Valid @RequestBody CancelRequest request) {
        return payments.cancel(id, authorization, request);
    }

    @PostMapping("/admin/orders/{id}/payment/reconcile")
    public PaymentResult reconcile(@PathVariable UUID id,
                                   @RequestHeader(value = "Authorization", required = false) String authorization) {
        return payments.reconcile(id, authorization);
    }
}
