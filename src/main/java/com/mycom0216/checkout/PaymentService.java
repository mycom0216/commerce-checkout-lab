package com.mycom0216.checkout;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static com.mycom0216.checkout.Models.*;
import static com.mycom0216.checkout.Models.OrderStatus.*;
import static com.mycom0216.checkout.TossGateway.*;

@Service
class PaymentService {
    private static final Set<String> FINAL_DECLINES = Set.of("REJECT_CARD_COMPANY", "EXCEED_MAX_DAILY_PAYMENT_COUNT",
            "REJECT_CARD_PAYMENT", "INVALID_CARD_EXPIRATION", "INVALID_CARD_NUMBER");
    private final JdbcTemplate db;
    private final TransactionTemplate txn;
    private final TossSettings settings;
    private final TossGateway gateway;

    PaymentService(JdbcTemplate db, PlatformTransactionManager manager, TossSettings settings, TossGateway gateway) {
        this.db = db;
        this.txn = new TransactionTemplate(manager);
        this.settings = settings;
        this.gateway = gateway;
    }

    // 승인 1단계: 주문을 잠그고 기대 금액을 검증한 뒤 인증 키와 재시도에 사용할 요청 ID를 먼저 저장한다.
    PaymentResult confirm(UUID id, String token, ConfirmRequest input) {
        enabled();
        Snapshot p;
        try {
            p = txn.execute(tx -> {
                Snapshot order = load(id, token, false, true);
                if (order.amount != input.amount())
                    throw error(HttpStatus.BAD_REQUEST, "AMOUNT_MISMATCH", "주문 금액과 인증 금액이 다릅니다.");
                if (order.key != null && !order.key.equals(input.paymentKey()))
                    throw error(HttpStatus.CONFLICT, "PAYMENT_KEY_CONFLICT", "이 주문에 이미 결제 인증이 연결되어 있습니다.");
                if (order.status == PENDING) {
                    if (Duration.between(order.created, Instant.now()).compareTo(Duration.ofMinutes(30)) >= 0)
                        throw error(HttpStatus.CONFLICT, "ORDER_EXPIRED", "주문 시간이 만료되었습니다. 새 주문을 시작해 주세요.");
                    db.update("""
                            UPDATE orders SET status = 'CONFIRMING', payment_key = ?, approval_id = ?,
                            approval_started_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP WHERE id = ?
                            """, input.paymentKey(), UUID.randomUUID(), id);
                    return load(id, token, false, false);
                }
                return order;
            });
        } catch (DuplicateKeyException e) {
            throw error(HttpStatus.CONFLICT, "PAYMENT_KEY_CONFLICT", "결제 인증을 이 주문에 연결할 수 없습니다.");
        }
        if (p.status != CONFIRMING) return p.result();
        // 승인 2단계: DB 트랜잭션을 닫고 PG에 요청한다. 같은 결제를 재시도할 때는 같은 요청 ID를 보낸다.
        // Never keep a DB connection/lock across a network call. All retried writes use the stored key.
        if (!within(p.approvalStarted, Duration.ofMinutes(10))) return reconcile(p);
        try {
            return accept(p, gateway.confirm(p.key, id.toString(), p.amount, p.approvalId.toString()), CONFIRMING);
        } catch (PgFailure e) {
            try {
                PgPayment found = gateway.lookup(p.key);
                OrderStatus observed = verifiedStatus(p, found);
                if (observed == FAILED || observed == PAID || observed == CANCELLED || observed == REVIEW)
                    return transition(p, CONFIRMING, observed);
            } catch (PgFailure ignored) { /* left pending unless the confirm code is terminal */ }
            // 조회까지 실패해 결과가 불확실하면 섣불리 실패로 바꾸지 않는다. 확정 거절 코드만 예외다.
            if (FINAL_DECLINES.contains(e.getMessage())) return transition(p, CONFIRMING, FAILED);
            return current(p.id).result();
        }
    }

    // 취소도 먼저 로컬에 요청 ID와 사유를 저장한다. 중복 호출이 새 전액 취소 요청으로 바뀌지 않게 한다.
    PaymentResult cancel(UUID id, String authorization, CancelRequest input) {
        admin(authorization);
        enabled();
        Snapshot p = txn.execute(tx -> {
            Snapshot order = load(id, null, true, true);
            if (order.status == PAID) {
                db.update("""
                        UPDATE orders SET status = 'CANCELLING', cancellation_id = ?, cancellation_reason = ?,
                        cancellation_started_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP WHERE id = ?
                        """, UUID.randomUUID(), input.reason().strip(), id);
                return load(id, null, true, false);
            }
            if (order.status == CANCELLED) return order;
            if (order.status != CANCELLING || !Objects.equals(order.reason, input.reason().strip()))
                throw error(HttpStatus.CONFLICT, "CANCEL_CONFLICT", "현재 상태 또는 기존 취소 사유를 확인해 주세요.");
            return order;
        });
        if (p.status == CANCELLED) return p.result();
        if (!within(p.cancellationStarted, Duration.ofDays(1))) return reconcile(p);
        try {
            return accept(p, gateway.cancel(p.key, p.reason, p.cancellationId.toString()), CANCELLING);
        } catch (PgFailure e) {
            return reconcile(p);
        }
    }

    // 운영자 대사는 구매자의 재시도와 달리, PG와 대조하지 못한 상태를 성공 응답으로 돌려주지 않는다.
    PaymentResult reconcile(UUID id, String authorization) {
        admin(authorization);
        enabled();
        Snapshot snapshot = load(id, null, true, false);
        if (snapshot.key == null)
            throw error(HttpStatus.CONFLICT, "PAYMENT_NOT_STARTED", "이 주문에는 아직 결제 인증이 연결되지 않았습니다.");
        try {
            PgPayment observed = gateway.lookup(snapshot.key);
            OrderStatus seen = verifiedStatus(snapshot, observed);
            if ((snapshot.status == CANCELLED && seen != CANCELLED)
                    || (snapshot.status == PAID && (seen == null || seen == FAILED))
                    || (snapshot.status == FAILED && seen == null)) {
                // Never present a conflicting lookup as a fresh verification of a terminal state.
                throw new PgFailure("UNVERIFIED");
            }
            return accept(snapshot, seen, snapshot.status);
        } catch (PgFailure e) {
            // Unlike the buyer's retry path, the operator needs to distinguish stale local
            // state from a successful PG lookup. Do not expose PSP payloads or error codes.
            throw error(HttpStatus.BAD_GATEWAY, "PAYMENT_LOOKUP_UNVERIFIED",
                    "PG에서 결제 상태를 확인하지 못했습니다. 저장된 주문 상태는 변경하지 않았습니다.");
        }
    }

    private PaymentResult reconcile(Snapshot p) {
        if (p.key == null || p.status == CANCELLED) return p.result();
        try {
            return accept(p, gateway.lookup(p.key), p.status);
        } catch (PgFailure e) {
            return current(p.id).result();
        }
    }

    private PaymentResult accept(Snapshot p, PgPayment result, OrderStatus expected) {
        return accept(p, verifiedStatus(p, result), expected);
    }

    // PG 결과를 그대로 덮어쓰지 않는다. 현재 취소·검토 단계에서 허용되는 상태만 반영한다.
    private PaymentResult accept(Snapshot p, OrderStatus seen, OrderStatus expected) {
        if (seen == null || seen == expected || (expected == CANCELLING && seen != CANCELLED && seen != REVIEW)
                || (expected == PAID && seen == FAILED)
                || (expected == REVIEW && seen != CANCELLED && seen != PAID))
            return current(p.id).result();
        return transition(p, expected, seen);
    }

    // 주문 번호·인증 키·통화·원 금액이 모두 일치해야 이 주문의 PG 응답으로 인정한다.
    // 잔액도 검사해 전액 승인/취소와 부분 취소·불일치 검토를 구분한다.
    private static OrderStatus verifiedStatus(Snapshot p, PgPayment result) {
        if (result == null || !p.id.toString().equals(result.orderId()) || !p.key.equals(result.paymentKey())
                || !"KRW".equals(result.currency()) || !Objects.equals(p.amount, result.totalAmount())
                || result.status() == null)
            throw new PgFailure("UNVERIFIED");
        return switch (result.status()) {
            case "DONE" -> Objects.equals(result.balanceAmount(), p.amount) ? PAID : REVIEW;
            case "CANCELED" -> Objects.equals(result.balanceAmount(), 0L) ? CANCELLED : REVIEW;
            case "PARTIAL_CANCELED", "WAITING_FOR_DEPOSIT" -> REVIEW;
            case "ABORTED", "EXPIRED" -> FAILED;
            case "READY", "IN_PROGRESS" -> null;
            default -> throw new PgFailure("UNVERIFIED");
        };
    }

    // 상태가 조회한 때와 같을 때만 갱신한다. 먼저 끝난 다른 요청의 결과를 덮어쓰지 않는다.
    private PaymentResult transition(Snapshot p, OrderStatus expected, OrderStatus next) {
        return txn.execute(tx -> {
            db.update("UPDATE orders SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND status = ?",
                    next.name(), p.id, expected.name());
            return current(p.id).result();
        });
    }

    private Snapshot current(UUID id) { return load(id, null, true, false); }
    private Snapshot load(UUID id, String token, boolean internal, boolean lock) {
        Snapshot p = db.query("""
                SELECT id, status, total_amount, payment_mode, token_hash, payment_key, approval_id, approval_started_at,
                cancellation_id, cancellation_started_at, cancellation_reason, created_at FROM orders WHERE id = ?
                """ + (lock ? " FOR UPDATE" : ""), (rs, row) -> new Snapshot(rs.getObject("id", UUID.class),
                OrderStatus.valueOf(rs.getString("status")), rs.getLong("total_amount"), rs.getString("payment_mode"),
                rs.getString("token_hash"), rs.getString("payment_key"), rs.getObject("approval_id", UUID.class),
                instant(rs.getObject("approval_started_at", OffsetDateTime.class)), rs.getObject("cancellation_id", UUID.class),
                instant(rs.getObject("cancellation_started_at", OffsetDateTime.class)), rs.getString("cancellation_reason"),
                instant(rs.getObject("created_at", OffsetDateTime.class))), id).stream().findFirst().orElse(null);
        if (p == null || (!internal && !java.security.MessageDigest.isEqual(
                p.tokenHash.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                PaymentAccess.hash(token).getBytes(java.nio.charset.StandardCharsets.US_ASCII))))
            throw error(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "주문을 찾을 수 없습니다.");
        if (!settings.mode.equals(p.mode))
            throw error(HttpStatus.CONFLICT, "PAYMENT_MODE_MISMATCH", "결제 환경이 주문과 일치하지 않습니다.");
        return p;
    }
    private void enabled() {
        if (!settings.enabled()) throw error(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENTS_DISABLED", "결제가 설정되지 않았습니다.");
    }
    private void admin(String authorization) {
        if (settings.adminToken.isBlank() || authorization == null || !authorization.startsWith("Bearer ")
                || !PaymentAccess.matches(settings.adminToken, authorization.substring(7)))
            throw error(HttpStatus.NOT_FOUND, "NOT_FOUND", "요청을 찾을 수 없습니다.");
    }
    private static Instant instant(OffsetDateTime value) { return value == null ? null : value.toInstant(); }
    private static boolean within(Instant start, Duration duration) {
        return start != null && Duration.between(start, Instant.now()).compareTo(duration) < 0;
    }
    private static CheckoutException error(HttpStatus status, String code, String message) {
        return new CheckoutException(status, code, message);
    }
    private record Snapshot(UUID id, OrderStatus status, long amount, String mode, String tokenHash, String key,
                            UUID approvalId, Instant approvalStarted, UUID cancellationId, Instant cancellationStarted,
                            String reason, Instant created) {
        PaymentResult result() { return new PaymentResult(id, status, amount, "KRW"); }
    }
}
