package com.minhhai.amimate.controller;

import com.minhhai.amimate.dto.request.ProvisionDeviceRequest;
import com.minhhai.amimate.exception.TooManyAttemptsException;
import com.minhhai.amimate.security.AttemptLimiter;
import com.minhhai.amimate.security.AttemptLimiter.Limit;
import com.minhhai.amimate.service.RobotGateService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

/** Robot gọi mỗi lần bật lên, để biết phải kết nối vào đâu. */
@RestController
public class RobotGateController {
    private static final String UUID = "(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final int VIETNAM_OFFSET_MINUTES = 7 * 60;

    public record ServerTime(long timestamp, int timezone_offset) {}

    public record Websocket(String url, String token, int version) {}

    /** Tên trường theo firmware. Không có mục firmware, để robot không tự nâng cấp. */
    public record OtaResponse(ServerTime server_time, Websocket websocket) {}

    private final RobotGateService gate;
    private final AttemptLimiter limiter;
    private final Clock clock;
    private final String url;

    RobotGateController(RobotGateService gate, AttemptLimiter limiter, Clock clock,
                        @Value("${amimate.robot.ws-url}") String url) {
        if (!url.matches("wss?://.+")) throw new IllegalStateException("ROBOT_WS_URL phải bắt đầu bằng wss://");
        this.gate = gate;
        this.limiter = limiter;
        this.clock = clock;
        this.url = url;
    }

    @PostMapping({"/robot/ota", "/robot/ota/"})
    public OtaResponse ota(@RequestHeader("Device-Id") @Pattern(regexp = ProvisionDeviceRequest.MAC) String mac,
                           @RequestHeader("Client-Id") @Pattern(regexp = UUID) String clientId,
                           HttpServletRequest request) {
        Duration wait = limiter.tryUse(List.of(new Limit("ota:" + request.getRemoteAddr(), 30, Duration.ofMinutes(10))));
        if (!wait.isZero()) throw new TooManyAttemptsException(wait);
        String token = gate.admit(mac, clientId);
        return new OtaResponse(new ServerTime(clock.instant().toEpochMilli(), VIETNAM_OFFSET_MINUTES),
                new Websocket(url, token, 1));
    }
}
