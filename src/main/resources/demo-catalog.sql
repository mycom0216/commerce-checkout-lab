-- 같은 상품 ID가 이미 있으면 다시 넣지 않으므로 앱 재시작으로 학습용 가격이 덮어써지지 않는다.
INSERT INTO products (id, name, price)
SELECT 'P100', 'Studio Mug', 12000 WHERE NOT EXISTS (SELECT 1 FROM products WHERE id = 'P100');
INSERT INTO products (id, name, price)
SELECT 'P200', 'Desk Mat', 28000 WHERE NOT EXISTS (SELECT 1 FROM products WHERE id = 'P200');
INSERT INTO products (id, name, price)
SELECT 'P300', 'Cotton Tote', 16000 WHERE NOT EXISTS (SELECT 1 FROM products WHERE id = 'P300');
