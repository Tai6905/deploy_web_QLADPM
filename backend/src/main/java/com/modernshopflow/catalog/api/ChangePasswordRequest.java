package com.modernshopflow.catalog.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;

/**
 * US-16: Yêu cầu đổi mật khẩu.
 * Bắt buộc nhập mật khẩu cũ để xác thực danh tính trước khi thay đổi.
 */
public record ChangePasswordRequest(
        @NotBlank String currentPassword,
        @NotBlank @Size(min = 8, max = 255,
                message = "Mật khẩu mới phải có ít nhất 8 ký tự")
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).{8,}$",
                message = "Mật khẩu phải chứa cả chữ cái và chữ số")
        String newPassword,
        @NotBlank String confirmPassword) {

    /** Kiểm tra newPassword == confirmPassword trước khi gửi tới service. */
    public boolean passwordsMatch() {
        return newPassword != null && newPassword.equals(confirmPassword);
    }
}
