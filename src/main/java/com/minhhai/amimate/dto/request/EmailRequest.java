package com.minhhai.amimate.dto.request;

import jakarta.validation.constraints.*;

public record EmailRequest(
        @NotBlank @Email @Size(max = 255) @Pattern(regexp = "\\P{Cntrl}*", message = "Email chứa ký tự không hợp lệ") String email) {
}
