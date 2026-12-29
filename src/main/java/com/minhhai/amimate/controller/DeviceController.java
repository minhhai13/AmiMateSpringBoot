package com.minhhai.amimate.controller;

import com.minhhai.amimate.dto.request.ClaimDeviceRequest;
import com.minhhai.amimate.dto.request.UnclaimDeviceRequest;
import com.minhhai.amimate.dto.request.ProvisionDeviceRequest;
import com.minhhai.amimate.dto.request.RenameDeviceRequest;
import com.minhhai.amimate.dto.request.RobotHardwareRequest;
import com.minhhai.amimate.dto.response.DeviceProvisionedResponse;
import com.minhhai.amimate.dto.response.DeviceResponse;
import com.minhhai.amimate.dto.response.EraseResponse;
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

        requireAdmin(secretHeader);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(deviceService.provision(req.agentId(), req.name(), req.macAddress()));
    }

    /** Gắn hoặc đổi mạch, và dùng lại khi bộ nhớ robot bị xóa trắng. */
    @PutMapping("/{deviceId}/hardware")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setHardware(@RequestHeader(value = "X-Admin-Secret", required = false) String secretHeader,
                            @PathVariable long deviceId, @Valid @RequestBody RobotHardwareRequest req) {
        requireAdmin(secretHeader);
        deviceService.setHardware(deviceId, req.macAddress());
    }

    @PostMapping("/claim")
    public DeviceResponse claim(@AuthenticationPrincipal Long userId, @Valid @RequestBody ClaimDeviceRequest req) {
        return deviceService.claimDevice(userId, req);
    }

    /** Giữ dữ liệu: 204. Xóa dữ liệu: 200 kèm tiến độ, gọi lại đến khi done. */
    @PostMapping("/{deviceId}/unclaim")
    public ResponseEntity<EraseResponse> unclaim(@AuthenticationPrincipal Long userId, @PathVariable long deviceId,
                                                 @Valid @RequestBody UnclaimDeviceRequest req) {
        if (req.wantsDeletion()) {
            return ResponseEntity.ok(deviceService.eraseAndUnclaim(userId, deviceId, req.password()));
        }
        deviceService.unclaim(userId, deviceId, req.password());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{deviceId}")
    public DeviceResponse rename(@AuthenticationPrincipal Long userId, @PathVariable long deviceId,
                                 @Valid @RequestBody RenameDeviceRequest req) {
        return deviceService.rename(userId, deviceId, req.name());
    }

    @GetMapping
    public List<DeviceResponse> myDevices(@AuthenticationPrincipal Long userId) {
        return deviceService.listMine(userId);
    }

    private void requireAdmin(String secretHeader) {
        if (!adminSecret.matches(secretHeader)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Sai Admin Secret. Từ chối truy cập!");
        }
    }
}