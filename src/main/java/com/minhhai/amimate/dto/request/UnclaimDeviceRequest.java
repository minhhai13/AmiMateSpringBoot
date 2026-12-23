package com.minhhai.amimate.dto.request;

import jakarta.validation.constraints.NotBlank;

public record UnclaimDeviceRequest(@NotBlank String password) {}
