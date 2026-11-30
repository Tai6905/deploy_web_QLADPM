-- Preserve legacy product reviews while allowing one review per purchased order item.
ALTER TABLE product_reviews ADD COLUMN IF NOT EXISTS order_item_id BIGINT REFERENCES order_items(id);
ALTER TABLE product_reviews DROP CONSTRAINT IF EXISTS uq_product_review_customer;
CREATE UNIQUE INDEX IF NOT EXISTS idx_product_reviews_order_item ON product_reviews(order_item_id);
CREATE TABLE IF NOT EXISTS product_review_media (
    id BIGSERIAL PRIMARY KEY,
    review_id BIGINT NOT NULL REFERENCES product_reviews(id) ON DELETE CASCADE,
    content_type VARCHAR(50) NOT NULL,
    content BYTEA NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_product_review_media_review ON product_review_media(review_id, id);
