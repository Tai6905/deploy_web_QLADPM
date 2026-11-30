CREATE TABLE IF NOT EXISTS support_message_media (
    id BIGSERIAL PRIMARY KEY,
    message_id BIGINT NOT NULL UNIQUE REFERENCES support_messages(id) ON DELETE CASCADE,
    content_type VARCHAR(50) NOT NULL,
    content BYTEA NOT NULL
);
