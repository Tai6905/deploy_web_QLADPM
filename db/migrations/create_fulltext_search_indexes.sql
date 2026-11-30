-- Full-text search support for products and categories.
-- Uses PostgreSQL tsvector for optimized FTS queries and autocomplete.

-- Add tsvector column for full-text search on products
ALTER TABLE products ADD COLUMN IF NOT EXISTS search_vector tsvector;
@@

-- Populate search_vector from name and description
UPDATE products SET search_vector =
    setweight(to_tsvector('simple', COALESCE(name, '')), 'A') ||
    setweight(to_tsvector('simple', COALESCE(description, '')), 'B');
@@

-- GIN index for fast full-text search
CREATE INDEX IF NOT EXISTS idx_products_search_vector
    ON products USING GIN (search_vector) WHERE is_deleted = FALSE;
@@

-- Trigram index on product name for autocomplete LIKE queries
-- (pg_trgm extension already created in create_catalog_api_indexes.sql)
CREATE INDEX IF NOT EXISTS idx_products_name_lower_trgm
    ON products USING GIN (LOWER(name) gin_trgm_ops) WHERE is_deleted = FALSE;
@@

-- Trigram index on category name for autocomplete
CREATE INDEX IF NOT EXISTS idx_categories_name_lower_trgm
    ON categories USING GIN (LOWER(name) gin_trgm_ops) WHERE is_deleted = FALSE;
@@

-- Function to auto-update search_vector on INSERT/UPDATE
CREATE OR REPLACE FUNCTION products_search_vector_update() RETURNS trigger AS $$
BEGIN
    NEW.search_vector :=
        setweight(to_tsvector('simple', COALESCE(NEW.name, '')), 'A') ||
        setweight(to_tsvector('simple', COALESCE(NEW.description, '')), 'B');
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
@@

-- Drop trigger if exists then create
DROP TRIGGER IF EXISTS trg_products_search_vector ON products;
@@
CREATE TRIGGER trg_products_search_vector
    BEFORE INSERT OR UPDATE OF name, description ON products
    FOR EACH ROW EXECUTE FUNCTION products_search_vector_update();
@@
