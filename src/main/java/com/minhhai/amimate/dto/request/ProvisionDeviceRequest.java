package com.minhhai.amimate.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ProvisionDeviceRequest(
        @NotBlank @Pattern(regexp = "^\\d{1,18}$", message = "agentId Xiaozhi phải là số, tối đa 18 chữ số") String agentId,
        @Size(max = 100) @Pattern(regexp = "\\P{Cntrl}*", message = "Tên robot chứa ký tự không hợp lệ") String name
) {}
