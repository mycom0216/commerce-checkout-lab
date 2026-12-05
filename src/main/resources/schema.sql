CREATE TABLE IF NOT EXISTS products (
    id VARCHAR(32) PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    price BIGINT NOT NULL CHECK (price > 0 AND price <= 1000000000)
);
-- 앱 상태와 PG 요청 식별자를 함께 남겨, 서버 재시작 후에도 기존 결제를 이어서 확인할 수 있다.
CREATE TABLE IF NOT EXISTS orders (
    id UUID PRIMARY KEY,
    status VARCHAR(12) NOT NULL CHECK (status IN ('PENDING','CONFIRMING','PAID','FAILED','CANCELLING','CANCELLED','REVIEW')),
    token_hash CHAR(64) NOT NULL,
    payment_mode VARCHAR(8) NOT NULL,
    payment_key VARCHAR(200) UNIQUE,
    approval_id UUID,
    approval_started_at TIMESTAMP WITH TIME ZONE,
    cancellation_id UUID,
    cancellation_started_at TIMESTAMP WITH TIME ZONE,
    cancellation_reason VARCHAR(200),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    total_amount BIGINT NOT NULL CHECK (total_amount > 0 AND total_amount <= 1000000000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
-- 이름과 단가를 복사해 저장해 카탈로그 변경이 이전 주문의 표시와 합계에 영향을 주지 않게 한다.
CREATE TABLE IF NOT EXISTS order_items (
    order_id UUID NOT NULL REFERENCES orders(id),
    product_id VARCHAR(32) NOT NULL REFERENCES products(id),
    product_name VARCHAR(120) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 100),
    unit_price BIGINT NOT NULL CHECK (unit_price > 0 AND unit_price <= 1000000000),
    PRIMARY KEY (order_id, product_id)
);
