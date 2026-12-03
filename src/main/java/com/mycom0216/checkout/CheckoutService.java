package com.mycom0216.checkout;

import java.util.ArrayList;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.mycom0216.checkout.Models.*;

@Service
public class CheckoutService {
    private static final RowMapper<Product> PRODUCT = (rs, row) ->
            new Product(rs.getString("id"), rs.getString("name"), rs.getLong("price"));
    private static final RowMapper<OrderHead> ORDER_HEAD = (rs, row) ->
            new OrderHead(rs.getObject("id", UUID.class), OrderStatus.valueOf(rs.getString("status")), rs.getLong("total_amount"));
    private final JdbcTemplate db;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final TossSettings settings;

    CheckoutService(JdbcTemplate db, TossSettings settings) { this.db = db; this.settings = settings; }

    public List<Product> products() {
        return db.query("SELECT id, name, price FROM products ORDER BY id", PRODUCT);
    }

    @Transactional
    public CreatedOrder createOrder(OrderRequest request) {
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
                throw new CheckoutException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Order amount exceeds the order limit.");
            }
            lines.add(new Line(product.id(), product.name(), item.quantity(), product.price(), subtotal));
        }
        lines.sort(java.util.Comparator.comparing(Line::productId));

        UUID id = UUID.randomUUID();
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        db.update("INSERT INTO orders (id, status, total_amount, token_hash, payment_mode) VALUES (?, 'PENDING', ?, ?, ?)",
                id, total, PaymentAccess.hash(token), settings.mode);
        db.batchUpdate("INSERT INTO order_items (order_id, product_id, product_name, quantity, unit_price) VALUES (?, ?, ?, ?, ?)",
                lines.stream().map(line -> new Object[]{id, line.productId(), line.productName(), line.quantity(), line.unitPrice()}).toList());
        return new CreatedOrder(new Order(id, OrderStatus.PENDING, total, List.copyOf(lines)), token);
    }

    @Transactional(readOnly = true)
    public Order order(UUID id, String token) {
        OrderHead head = orderHead(id, token);
        List<Line> lines = db.query(
                "SELECT product_id, product_name, quantity, unit_price FROM order_items WHERE order_id = ? ORDER BY product_id",
                (rs, row) -> {
                    int quantity = rs.getInt("quantity");
                    long unitPrice = rs.getLong("unit_price");
                    return new Line(rs.getString("product_id"), rs.getString("product_name"), quantity, unitPrice, quantity * unitPrice);
                }, id);
        return new Order(id, head.status(), head.totalAmount(), lines);
    }

    private OrderHead orderHead(UUID id, String token) {
        String query = "SELECT id, status, total_amount FROM orders WHERE id = ? AND token_hash = ?";
        return db.query(query, ORDER_HEAD, id, PaymentAccess.hash(token)).stream().findFirst().orElseThrow(() -> new CheckoutException(
                HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order does not exist."));
    }

    private record OrderHead(UUID id, OrderStatus status, long totalAmount) {}
}
