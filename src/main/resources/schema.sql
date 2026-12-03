CREATE TABLE IF NOT EXISTS products (
    id VARCHAR(32) PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    price BIGINT NOT NULL CHECK (price > 0 AND price <= 1000000000)
);
CREATE TABLE IF NOT EXISTS orders (
    id UUID PRIMARY KEY,
    status VARCHAR(10) NOT NULL CHECK (status IN ('PENDING', 'PAID')),
    total_amount BIGINT NOT NULL CHECK (total_amount > 0 AND total_amount <= 1000000000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS order_items (
    order_id UUID NOT NULL REFERENCES orders(id),
    product_id VARCHAR(32) NOT NULL REFERENCES products(id),
    product_name VARCHAR(120) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 100),
    unit_price BIGINT NOT NULL CHECK (unit_price > 0 AND unit_price <= 1000000000),
    PRIMARY KEY (order_id, product_id)
);
CREATE TABLE IF NOT EXISTS payments (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders(id),
    idempotency_key VARCHAR(80) NOT NULL,
    amount BIGINT NOT NULL CHECK (amount > 0 AND amount <= 1000000000),
    outcome VARCHAR(10) NOT NULL CHECK (outcome IN ('APPROVE', 'DECLINE')),
    status VARCHAR(10) NOT NULL CHECK (status IN ('APPROVED', 'DECLINED')),
    order_status VARCHAR(10) NOT NULL CHECK (order_status IN ('PAID', 'PENDING')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (order_id, idempotency_key),
    CHECK ((outcome = 'APPROVE' AND status = 'APPROVED' AND order_status = 'PAID') OR
           (outcome = 'DECLINE' AND status = 'DECLINED' AND order_status = 'PENDING'))
);
