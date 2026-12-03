INSERT INTO products (id, name, price)
SELECT 'P100', 'Studio Mug', 12000 WHERE NOT EXISTS (SELECT 1 FROM products WHERE id = 'P100');
INSERT INTO products (id, name, price)
SELECT 'P200', 'Desk Mat', 28000 WHERE NOT EXISTS (SELECT 1 FROM products WHERE id = 'P200');
INSERT INTO products (id, name, price)
SELECT 'P300', 'Cotton Tote', 16000 WHERE NOT EXISTS (SELECT 1 FROM products WHERE id = 'P300');
