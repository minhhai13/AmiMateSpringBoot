package com.minhhai.amimate.dto.request;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
public record RegisterRequest(
        @NotBlank @Email @Size(max = 255) @Pattern(regexp = "\\P{Cntrl}*", message = "Email chứa ký tự không hợp lệ") String email,
        @NotBlank @Size(min = 8, max = 72) String password,
        @NotNull @Pattern(regexp = "[0-9]{6}", message = "Mã gồm 6 chữ số") String code) {
}