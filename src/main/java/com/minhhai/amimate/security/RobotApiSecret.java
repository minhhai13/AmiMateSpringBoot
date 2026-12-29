package com.minhhai.amimate.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Bí mật máy chủ robot dùng để gọi /internal/robot. */
@Component
public class RobotApiSecret {
    private static final int MIN_LENGTH = 32;

    private final byte[] expected;

    public RobotApiSecret(@Value("${amimate.robot.api-secret}") String secret) {
        if (secret.length() < MIN_LENGTH) {
            throw new IllegalStateException("ROBOT_API_SECRET phải dài ít nhất " + MIN_LENGTH + " ký tự");
        }
        this.expected = ("Bearer " + secret).getBytes(StandardCharsets.UTF_8);
    }

    public boolean matches(String authorizationHeader) {
        return authorizationHeader != null
                && MessageDigest.isEqual(authorizationHeader.getBytes(StandardCharsets.UTF_8), expected);
    }
}
