package com.minhhai.amimate.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class AdminSecretVerifier {
    private static final int MIN_LENGTH = 16;

    private final byte[] secret;

    public AdminSecretVerifier(@Value("${amimate.admin.secret}") String secret) {
        if (secret.isBlank() || secret.length() < MIN_LENGTH) {
            throw new IllegalStateException("ADMIN_SECRET phải dài ít nhất " + MIN_LENGTH + " ký tự");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public boolean matches(String candidate) {
        return candidate != null
                && MessageDigest.isEqual(candidate.getBytes(StandardCharsets.UTF_8), secret);
    }
}
