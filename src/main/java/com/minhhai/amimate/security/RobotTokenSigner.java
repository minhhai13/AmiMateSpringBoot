package com.minhhai.amimate.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;

/** Ký thẻ vào cửa cho robot. Máy chủ robot tính lại chữ ký bằng cùng khóa (core/auth.py). */
@Component
public class RobotTokenSigner {
    private static final int MIN_LENGTH = 32;

    private final SecretKeySpec key;

    public RobotTokenSigner(@Value("${amimate.robot.token-key}") String key) {
        if (key.length() < MIN_LENGTH) {
            throw new IllegalStateException("ROBOT_TOKEN_KEY phải dài ít nhất " + MIN_LENGTH + " ký tự");
        }
        this.key = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    /** clientId và mac phải đúng từng ký tự như robot gửi. */
    public String sign(String clientId, String mac, long epochSeconds) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(key);
            byte[] signature = hmac.doFinal((clientId + "|" + mac + "|" + epochSeconds).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(signature) + "." + epochSeconds;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
