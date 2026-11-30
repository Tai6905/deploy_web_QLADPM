-- Additive integration: preserve the storefront payment status and customer ownership model.
ALTER TABLE orders ADD COLUMN IF NOT EXISTS tracking_number VARCHAR(100);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS carrier VARCHAR(100);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS note TEXT;
ALTER TABLE orders ADD COLUMN IF NOT EXISTS tracking_stage VARCHAR(30);
ALTER TABLE order_items ADD COLUMN IF NOT EXISTS variant_info VARCHAR(255);
CREATE OR REPLACE VIEW integrated_tracking_orders AS
SELECT id, CAST(order_ref AS VARCHAR(50)) AS order_code, customer_id AS user_id,
 CASE WHEN status='CANCELLED' THEN 'CANCELLED'
      WHEN delivery_status='DELIVERED' THEN 'DELIVERED'
      WHEN delivery_status='SHIPPED' THEN 'SHIPPING'
      WHEN delivery_status='PREPARING' THEN 'PROCESSING'
      WHEN status='PAID' OR tracking_stage='CONFIRMED' THEN 'CONFIRMED' ELSE 'PENDING' END AS status,
 total_amount, CONCAT(COALESCE(address_line,''), ', ',COALESCE(district,''), ', ',COALESCE(city,'')) AS shipping_address,
 tracking_number,carrier,note,created_at,updated_at FROM orders;
CREATE TABLE IF NOT EXISTS order_status_history (
 id BIGSERIAL PRIMARY KEY, order_id BIGINT NOT NULL REFERENCES orders(id),
 old_status VARCHAR(30), new_status VARCHAR(30) NOT NULL,changed_by VARCHAR(255),note TEXT,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS notifications (
 id BIGSERIAL PRIMARY KEY,user_id BIGINT NOT NULL REFERENCES users(id),order_id BIGINT REFERENCES orders(id),
 type VARCHAR(30) NOT NULL DEFAULT 'ORDER_STATUS',title VARCHAR(500) NOT NULL,message TEXT NOT NULL,
 is_read BOOLEAN NOT NULL DEFAULT FALSE,is_email_sent BOOLEAN NOT NULL DEFAULT FALSE,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_integrated_notifications_user ON notifications(user_id,id DESC);
CREATE INDEX IF NOT EXISTS idx_integrated_tracking_history ON order_status_history(order_id,id DESC);
ALTER TABLE return_requests ADD COLUMN IF NOT EXISTS request_type VARCHAR(20) NOT NULL DEFAULT 'RETURN';
ALTER TABLE return_requests ADD COLUMN IF NOT EXISTS admin_note TEXT;
ALTER TABLE return_requests ADD COLUMN IF NOT EXISTS refund_amount NUMERIC(18,0);
ALTER TABLE return_requests ADD COLUMN IF NOT EXISTS refund_method VARCHAR(50);
ALTER TABLE return_requests ADD COLUMN IF NOT EXISTS resolved_by BIGINT REFERENCES users(id);
ALTER TABLE return_requests ADD COLUMN IF NOT EXISTS resolved_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE return_requests DROP CONSTRAINT IF EXISTS chk_return_status;
ALTER TABLE return_requests ADD CONSTRAINT chk_return_status CHECK (status IN ('REQUESTED','APPROVED','RESTOCKED','REJECTED','RETURNING','COMPLETED'));
CREATE TABLE IF NOT EXISTS return_request_attachments (
 id BIGSERIAL PRIMARY KEY,return_request_id BIGINT NOT NULL REFERENCES return_requests(id),
 file_url VARCHAR(500) NOT NULL,file_type VARCHAR(20) NOT NULL DEFAULT 'IMAGE',
 created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS return_request_history (
 id BIGSERIAL PRIMARY KEY,return_request_id BIGINT NOT NULL REFERENCES return_requests(id),
 old_status VARCHAR(30),new_status VARCHAR(30) NOT NULL,changed_by BIGINT REFERENCES users(id),note TEXT,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
ALTER TABLE support_rooms ADD COLUMN IF NOT EXISTS admin_id BIGINT REFERENCES users(id);
ALTER TABLE support_rooms ADD COLUMN IF NOT EXISTS resolved BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE support_rooms ADD COLUMN IF NOT EXISTS related_product_id BIGINT REFERENCES products(id);
ALTER TABLE support_rooms ADD COLUMN IF NOT EXISTS related_order_id BIGINT REFERENCES orders(id);
ALTER TABLE support_messages ADD COLUMN IF NOT EXISTS message_type VARCHAR(20) NOT NULL DEFAULT 'TEXT';
ALTER TABLE support_messages ADD COLUMN IF NOT EXISTS ref_product_id BIGINT REFERENCES products(id);
ALTER TABLE support_messages ADD COLUMN IF NOT EXISTS ref_order_id BIGINT REFERENCES orders(id);
ALTER TABLE support_messages ADD COLUMN IF NOT EXISTS link_attachment_url VARCHAR(500);
