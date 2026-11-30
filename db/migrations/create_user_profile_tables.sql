-- US-16: Chỉnh sửa thông tin cá nhân và đổi mật khẩu
-- Mở rộng bảng users bằng cách thêm bảng user_profiles để không sửa bảng gốc

CREATE TABLE IF NOT EXISTS user_profiles (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT      NOT NULL UNIQUE,
    display_name VARCHAR(255) NOT NULL DEFAULT '',
    phone        VARCHAR(20),
    date_of_birth DATE,
    avatar_url   VARCHAR(500),
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_profile_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

-- password change audit log (ghi lại lịch sử đổi mật khẩu, không chứa hash)
CREATE TABLE IF NOT EXISTS password_change_log (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT      NOT NULL,
    changed_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ip_address  VARCHAR(45),
    user_agent  VARCHAR(500),
    CONSTRAINT fk_pwlog_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_user_profiles_user_id ON user_profiles(user_id);
CREATE INDEX IF NOT EXISTS idx_pwlog_user_id ON password_change_log(user_id);
