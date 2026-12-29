package com.minhhai.amimate.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ProvisionDeviceRequest(
        @NotBlank @Pattern(regexp = "^\\d{1,18}$", message = "ID robot phải là số, tối đa 18 chữ số") String agentId,
        @Size(max = 100) @Pattern(regexp = "\\P{Cntrl}*", message = "Tên robot chứa ký tự không hợp lệ") String name,
        @Pattern(regexp = MAC, message = MAC_MESSAGE) String macAddress
) {
    public static final String MAC = "(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}";
    public static final String MAC_MESSAGE = "MAC phải có dạng aa:bb:cc:dd:ee:ff";
}
