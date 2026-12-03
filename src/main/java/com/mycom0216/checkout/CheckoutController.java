package com.mycom0216.checkout;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.mycom0216.checkout.Models.*;

@RestController
@RequestMapping("/api")
public class CheckoutController {
    private final CheckoutService service;

    CheckoutController(CheckoutService service) { this.service = service; }

    @GetMapping("/products")
    public List<Product> products() { return service.products(); }

    @PostMapping("/orders")
    public ResponseEntity<Order> createOrder(@Valid @RequestBody OrderRequest request) {
        var order = service.createOrder(request);
        return ResponseEntity.created(URI.create("/api/orders/" + order.id())).body(order);
    }

    @GetMapping("/orders/{id}")
    public Order getOrder(@PathVariable UUID id) { return service.order(id); }

    @PostMapping("/orders/{id}/payments")
    public Payment pay(@PathVariable UUID id, @RequestHeader("Idempotency-Key") String key,
                       @Valid @RequestBody PaymentRequest request) {
        if (!key.matches("[A-Za-z0-9._-]{1,80}")) {
            throw new CheckoutException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Invalid Idempotency-Key.");
        }
        return service.pay(id, key, request);
    }
}
