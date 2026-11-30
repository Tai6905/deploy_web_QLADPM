package com.modernshopflow.catalog.api;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * US-16: Thông tin hồ sơ người dùng trả về sau khi cập nhật.
 */
public record UserProfileResponse(
        Long userId,
        String email,
        String displayName,
        String phone,
        LocalDate dateOfBirth,
        String avatarUrl,
        OffsetDateTime updatedAt) {}
