package com.minhhai.amimate.controller;

import com.minhhai.amimate.dto.request.ClaimDeviceRequest;
import com.minhhai.amimate.dto.request.UnclaimDeviceRequest;
import com.minhhai.amimate.dto.request.ProvisionDeviceRequest;
import com.minhhai.amimate.dto.response.DeviceProvisionedResponse;
import com.minhhai.amimate.dto.response.DeviceResponse;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.security.AdminSecretVerifier;
import com.minhhai.amimate.service.DeviceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/devices")
public class DeviceController {
    private final DeviceService deviceService;
    private final AdminSecretVerifier adminSecret;

    public DeviceController(DeviceService deviceService, AdminSecretVerifier adminSecret) {
        this.deviceService = deviceService;
        this.adminSecret = adminSecret;
    }

    @PostMapping("/provision")
    public ResponseEntity<DeviceProvisionedResponse> provision(
            @RequestHeader(value = "X-Admin-Secret", required = false) String secretHeader,
            @Valid @RequestBody ProvisionDeviceRequest req) {

        if (!adminSecret.matches(secretHeader)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Sai Admin Secret. Từ chối truy cập!");
        }

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(deviceService.provision(req.agentId(), req.name()));
    }

    @PostMapping("/claim")
    public DeviceResponse claim(@AuthenticationPrincipal Long userId, @Valid @RequestBody ClaimDeviceRequest req) {
        return deviceService.claimDevice(userId, req);
    }

    @PostMapping("/{deviceId}/unclaim")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unclaim(@AuthenticationPrincipal Long userId, @PathVariable long deviceId,
                        @Valid @RequestBody UnclaimDeviceRequest req) {
        deviceService.unclaim(userId, deviceId, req.password());
    }

    @GetMapping
    public List<DeviceResponse> myDevices(@AuthenticationPrincipal Long userId) {
        return deviceService.listMine(userId);
    }

}