-- Dữ liệu giả tối thiểu cho CSDL local mới. Không chạy lên CSDL dùng chung.
-- Chạy sau khi backend đã áp dụng đầy đủ migration.
BEGIN;

INSERT INTO categories (name, slug, description)
VALUES ('Guitar mẫu', 'local-demo-guitar', 'Danh mục giả để kiểm thử local')
ON CONFLICT (slug) DO NOTHING;

INSERT INTO products (category_id, sku, name, slug, description, cost_price, list_price)
SELECT id, 'LOCAL-DEMO-GUITAR-001', 'Guitar mẫu kiểm thử', 'local-demo-guitar-001',
       'Sản phẩm giả dùng để kiểm thử cài đặt.', 0, 1000000
FROM categories WHERE slug = 'local-demo-guitar'
ON CONFLICT (sku) DO NOTHING;

INSERT INTO product_variants (product_id, color, size)
SELECT p.id, 'Tự nhiên', 'Mẫu'
FROM products p WHERE p.sku = 'LOCAL-DEMO-GUITAR-001'
AND NOT EXISTS (SELECT 1 FROM product_variants v WHERE v.product_id = p.id);

INSERT INTO inventory_items (variant_id, quantity, reserved_quantity)
SELECT v.id, 10, 0 FROM product_variants v
JOIN products p ON p.id = v.product_id
WHERE p.sku = 'LOCAL-DEMO-GUITAR-001'
ON CONFLICT (variant_id) DO NOTHING;

COMMIT;
