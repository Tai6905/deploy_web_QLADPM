-- The initializer executes this script with @@ as statement separator.
LOCK TABLE product_reviews IN SHARE ROW EXCLUSIVE MODE@@
ALTER TABLE products ADD COLUMN IF NOT EXISTS review_rating_sum BIGINT NOT NULL DEFAULT 0@@
ALTER TABLE products ADD COLUMN IF NOT EXISTS review_count BIGINT NOT NULL DEFAULT 0@@
ALTER TABLE products ADD COLUMN IF NOT EXISTS average_rating NUMERIC(12,6) NOT NULL DEFAULT 0@@
UPDATE products p SET review_rating_sum = COALESCE(r.rating_sum, 0),
    review_count = COALESCE(r.review_count, 0),
    average_rating = CASE WHEN COALESCE(r.review_count, 0) = 0 THEN 0
                     ELSE r.rating_sum::numeric / r.review_count END
FROM (SELECT p2.id, SUM(pr.rating) AS rating_sum, COUNT(pr.id) AS review_count
      FROM products p2 LEFT JOIN product_reviews pr ON pr.product_id = p2.id GROUP BY p2.id) r
WHERE p.id = r.id@@
CREATE OR REPLACE FUNCTION update_product_review_rating() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'UPDATE' AND NEW.product_id <> OLD.product_id THEN
        RAISE EXCEPTION 'A review cannot be moved to another product';
    END IF;
    IF TG_OP = 'INSERT' THEN
        UPDATE products SET review_rating_sum = review_rating_sum + NEW.rating,
            review_count = review_count + 1,
            average_rating = (review_rating_sum + NEW.rating)::numeric / (review_count + 1)
        WHERE id = NEW.product_id;
        RETURN NEW;
    ELSIF TG_OP = 'DELETE' THEN
        UPDATE products SET review_rating_sum = review_rating_sum - OLD.rating,
            review_count = review_count - 1,
            average_rating = CASE WHEN review_count <= 1 THEN 0
                                  ELSE (review_rating_sum - OLD.rating)::numeric / (review_count - 1) END
        WHERE id = OLD.product_id;
        RETURN OLD;
    ELSE
        UPDATE products SET review_rating_sum = review_rating_sum - OLD.rating + NEW.rating,
            average_rating = (review_rating_sum - OLD.rating + NEW.rating)::numeric / review_count
        WHERE id = NEW.product_id;
        RETURN NEW;
    END IF;
END;
$$ LANGUAGE plpgsql@@
DROP TRIGGER IF EXISTS product_review_rating_changed ON product_reviews@@
CREATE TRIGGER product_review_rating_changed
AFTER INSERT OR DELETE OR UPDATE OF rating, product_id ON product_reviews
FOR EACH ROW EXECUTE FUNCTION update_product_review_rating()@@
