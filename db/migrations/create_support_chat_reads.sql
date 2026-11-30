CREATE TABLE IF NOT EXISTS support_room_reads (
    room_id BIGINT NOT NULL REFERENCES support_rooms(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    last_message_id BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (room_id, user_id)
);
