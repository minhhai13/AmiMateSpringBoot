package com.minhhai.amimate.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RenameDeviceRequest(
        @NotBlank @Size(max = 50) @Pattern(regexp = "\\P{Cntrl}*", message = "Tên robot chứa ký tự không hợp lệ") String name
) {}
