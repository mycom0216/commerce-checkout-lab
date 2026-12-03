package com.mycom0216.checkout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.mycom0216.checkout.Models.*;

@Service
public class CheckoutService {
    private static final RowMapper<Product> PRODUCT = (rs, row) ->
            new Product(rs.getString("id"), rs.getString("name"), rs.getLong("price"));
    private static final RowMapper<OrderHead> ORDER_HEAD = (rs, row) ->
            new OrderHead(rs.getObject("id", UUID.class), OrderStatus.valueOf(rs.getString("status")), rs.getLong("total_amount"));
    private final JdbcTemplate db;

    CheckoutService(JdbcTemplate db) { this.db = db; }

    public List<Product> products() {
        return db.query("SELECT id, name, price FROM products ORDER BY id", PRODUCT);
    }

    @Transactional
    public Order createOrder(OrderRequest request) {
        var lines = new ArrayList<Line>();
        var seen = new HashSet<String>();
        long total = 0;
        for (ItemRequest item : request.items()) {
            if (!seen.add(item.productId())) {
                throw new CheckoutException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Duplicate product line.");
            }
            Product product = db.query("SELECT id, name, price FROM products WHERE id = ?", PRODUCT, item.productId())
                    .stream().findFirst().orElseThrow(() -> new CheckoutException(
                            HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Product does not exist."));
            long subtotal = product.price() * item.quantity();
            total += subtotal;
            if (total > MAX_AMOUNT) {
                throw new CheckoutException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Order amount exceeds the demo limit.");
            }
            lines.add(new Line(product.id(), product.name(), item.quantity(), product.price(), subtotal));
        }
        lines.sort(java.util.Comparator.comparing(Line::productId));

        UUID id = UUID.randomUUID();
        db.update("INSERT INTO orders (id, status, total_amount) VALUES (?, ?, ?)", id, OrderStatus.PENDING.name(), total);
        db.batchUpdate("INSERT INTO order_items (order_id, product_id, product_name, quantity, unit_price) VALUES (?, ?, ?, ?, ?)",
                lines.stream().map(line -> new Object[]{id, line.productId(), line.productName(), line.quantity(), line.unitPrice()}).toList());
        return new Order(id, OrderStatus.PENDING, total, List.copyOf(lines));
    }

    @Transactional(readOnly = true)
    public Order order(UUID id) {
        OrderHead head = orderHead(id, false);
        List<Line> lines = db.query(
                "SELECT product_id, product_name, quantity, unit_price FROM order_items WHERE order_id = ? ORDER BY product_id",
                (rs, row) -> {
                    int quantity = rs.getInt("quantity");
                    long unitPrice = rs.getLong("unit_price");
                    return new Line(rs.getString("product_id"), rs.getString("product_name"), quantity, unitPrice, quantity * unitPrice);
                }, id);
        return new Order(id, head.status(), head.totalAmount(), lines);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Payment pay(UUID id, String key, PaymentRequest request) {
        // The row lock serializes every payment attempt for this order, including attempts with different keys.
        OrderHead head = orderHead(id, true);
        var prior = db.query("""
                SELECT id, amount, outcome, status, order_status FROM payments
                WHERE order_id = ? AND idempotency_key = ?
                """, (rs, row) -> new StoredPayment(
                        Outcome.valueOf(rs.getString("outcome")),
                        new Payment(rs.getObject("id", UUID.class), id, PaymentStatus.valueOf(rs.getString("status")),
                                rs.getLong("amount"), OrderStatus.valueOf(rs.getString("order_status")))), id, key);
        if (!prior.isEmpty()) {
            StoredPayment old = prior.get(0);
            if (old.response().amount() != request.amount() || old.outcome() != request.outcome()) {
                throw new CheckoutException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "This key already has a different payment request.");
            }
            return old.response();
        }
        if (head.status() == OrderStatus.PAID) {
            throw new CheckoutException(HttpStatus.CONFLICT, "ORDER_ALREADY_PAID", "Order has already been paid.");
        }
        if (head.totalAmount() != request.amount()) {
            throw new CheckoutException(HttpStatus.BAD_REQUEST, "AMOUNT_MISMATCH", "Payment amount does not match the order.");
        }
        boolean approved = request.outcome() == Outcome.APPROVE;
        var result = new Payment(UUID.randomUUID(), id, approved ? PaymentStatus.APPROVED : PaymentStatus.DECLINED,
                request.amount(), approved ? OrderStatus.PAID : OrderStatus.PENDING);
        db.update("""
                INSERT INTO payments (id, order_id, idempotency_key, amount, outcome, status, order_status)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, result.id(), id, key, result.amount(), request.outcome().name(), result.status().name(), result.orderStatus().name());
        if (approved) {
            db.update("UPDATE orders SET status = ? WHERE id = ?", OrderStatus.PAID.name(), id);
        }
        return result;
    }

    private OrderHead orderHead(UUID id, boolean lock) {
        String query = "SELECT id, status, total_amount FROM orders WHERE id = ?" + (lock ? " FOR UPDATE" : "");
        return db.query(query, ORDER_HEAD, id).stream().findFirst().orElseThrow(() -> new CheckoutException(
                HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order does not exist."));
    }

    private record OrderHead(UUID id, OrderStatus status, long totalAmount) {}
    private record StoredPayment(Outcome outcome, Payment response) {}
}
