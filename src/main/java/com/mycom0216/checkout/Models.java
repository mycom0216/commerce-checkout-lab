package com.mycom0216.checkout;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

final class Models {
    static final long MAX_AMOUNT = 1_000_000_000L;

    record Product(String id, String name, long price) {}
    record ItemRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9._-]{1,32}") String productId,
                       @NotNull @Min(1) @Max(100) Integer quantity) {}
    record OrderRequest(@NotEmpty @Size(max = 20) List<@NotNull @Valid ItemRequest> items) {}
    record Line(String productId, String productName, int quantity, long unitPrice, long lineTotal) {}
    enum OrderStatus { PENDING, CONFIRMING, PAID, FAILED, CANCELLING, CANCELLED, REVIEW }
    record Order(UUID id, OrderStatus status, long totalAmount, List<Line> items) {}
    record CreatedOrder(Order order, String checkoutToken) {}
    record ConfirmRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9._=~\\-]{1,200}") String paymentKey,
                          @NotNull @Min(1) @Max(MAX_AMOUNT) Long amount) {}
    record CancelRequest(@NotBlank @Size(max = 200) String reason) {}
    record PaymentResult(UUID orderId, OrderStatus status, long amount, String currency) {}
    record PaymentConfig(boolean enabled, String mode, String clientKey, String baseUrl) {}
    record ErrorResponse(String code, String message) {}
    private Models() {}
}
