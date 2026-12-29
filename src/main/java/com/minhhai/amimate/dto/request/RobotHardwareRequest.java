package com.minhhai.amimate.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record RobotHardwareRequest(
        @NotNull @Pattern(regexp = ProvisionDeviceRequest.MAC, message = ProvisionDeviceRequest.MAC_MESSAGE) String macAddress
) {}
