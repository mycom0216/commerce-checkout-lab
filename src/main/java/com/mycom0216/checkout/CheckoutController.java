package com.mycom0216.checkout;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import static com.mycom0216.checkout.Models.*;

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

    @GetMapping("/payment-config")
    public PaymentConfig paymentConfig() { return settings.publicConfig(); }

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
