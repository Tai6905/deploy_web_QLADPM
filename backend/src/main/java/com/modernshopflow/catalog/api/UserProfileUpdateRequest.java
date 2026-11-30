package com.modernshopflow.catalog.api;

import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * US-16: Yêu cầu cập nhật thông tin cá nhân (họ tên, SĐT, ngày sinh, avatar).
 * Email không được đổi trực tiếp từ endpoint này.
 */
public record UserProfileUpdateRequest(
        @Size(min = 1, max = 255) String displayName,
        @Pattern(regexp = "^(\\+84|0)[0-9]{8,10}$", message = "Số điện thoại không hợp lệ")
        String phone,
        /** ISO date string yyyy-MM-dd */
        String dateOfBirth,
        @Size(max = 500) String avatarUrl) {}
