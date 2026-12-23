package com.minhhai.amimate.dto.request;

import jakarta.validation.constraints.*;

public record ResetPasswordRequest(
        @NotBlank @Email @Size(max = 255) @Pattern(regexp = "\\P{Cntrl}*", message = "Email chứa ký tự không hợp lệ") String email,
        @NotNull @Pattern(regexp = "[0-9]{6}", message = "Mã gồm 6 chữ số") String code,
        @NotBlank @Size(min = 8, max = 72) String newPassword) {
}
