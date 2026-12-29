package com.minhhai.amimate.service;

import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.repository.DeviceRepository;
import com.minhhai.amimate.security.RobotTokenSigner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Locale;
import java.util.UUID;

/** Cho robot đã đăng ký vào máy chủ robot. */
@Service
public class RobotGateService {
    private static final Logger log = LoggerFactory.getLogger(RobotGateService.class);

    private final DeviceRepository devices;
    private final RobotTokenSigner signer;
    private final Clock clock;

    RobotGateService(DeviceRepository devices, RobotTokenSigner signer, Clock clock) {
        this.devices = devices;
        this.signer = signer;
        this.clock = clock;
    }

    /**
     * MAC dễ bị người khác biết, nên robot còn phải đúng mã firmware đã ghi ở lần kết nối đầu.
     *
     * @return thẻ vào cửa
     */
    @Transactional
    public String admit(String mac, String clientId) {
        UUID client = UUID.fromString(clientId);
        var device = devices.findByMacForUpdate(mac.toLowerCase(Locale.ROOT)).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "Robot chưa được đăng ký"));
        if (device.getClientId() == null) {
            device.setClientId(client);
        } else if (!device.getClientId().equals(client)) {
            log.warn("Robot {} kết nối bằng mã firmware khác với lần đầu", device.getAgentId());
            throw new ApiException(HttpStatus.FORBIDDEN, "Robot không khớp với lần kết nối đầu");
        }
        return signer.sign(clientId, mac, clock.instant().getEpochSecond());
    }
}
