package com.minhhai.amimate.dto.request;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
public record LoginRequest(@NotBlank @Pattern(regexp = "\\P{Cntrl}*", message = "Email chứa ký tự không hợp lệ") String email, @NotBlank String password) {
}