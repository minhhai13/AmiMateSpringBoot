package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.response.DeviceProvisionedResponse;
import com.minhhai.amimate.dto.response.DeviceResponse;
import com.minhhai.amimate.entity.Device;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.repository.DeviceRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.List;
import java.util.Optional;

@Service
public class DeviceService {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final DeviceRepository devices;
    private final PasswordEncoder encoder;

    public DeviceService(DeviceRepository devices, PasswordEncoder encoder) {
        this.devices = devices;
        this.encoder = encoder;
    }

    /**
     * Đăng ký robot đã được nạp firmware từ Xiaozhi. deviceId chính là agentId của Xiaozhi;
     * PIN do BE sinh và chỉ trả về một lần để in lên hộp.
     */
    public DeviceProvisionedResponse provision(String agentId, String name) {
        long id = Long.parseLong(agentId);
        if (devices.existsByAgentId(id)) {
            throw alreadyProvisioned();
        }

        String rawPin = String.format("%06d", RANDOM.nextInt(1_000_000));

        Device device = new Device();
        device.setAgentId(id);
        device.setName(name != null && !name.isBlank() ? name : "AmiMate Robot");
        device.setPinHash(encoder.encode(rawPin));
        try {
            devices.saveAndFlush(device);
        } catch (DataIntegrityViolationException e) {
            throw alreadyProvisioned();
        }

        return new DeviceProvisionedResponse(device.getAgentId().toString(), device.getName(), rawPin);
    }

    public List<DeviceResponse> listMine(long userId) {
        return devices.findByOwner_IdOrderByCreatedAtDesc(userId).stream()
                .map(DeviceResponse::from)
                .toList();
    }

    public Optional<Device> findOwned(long userId, long agentId) {
        return devices.findByAgentIdAndOwner_Id(agentId, userId);
    }

    /** Không tồn tại và không phải của mình đều trả 404, để không lộ robot nào có thật. */
    public Device requireOwned(long userId, long agentId) {
        return findOwned(userId, agentId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy thiết bị hoặc bạn không có quyền truy cập"));
    }

    private static ApiException alreadyProvisioned() {
        return new ApiException(HttpStatus.CONFLICT, "Robot này đã được đăng ký");
    }
}
