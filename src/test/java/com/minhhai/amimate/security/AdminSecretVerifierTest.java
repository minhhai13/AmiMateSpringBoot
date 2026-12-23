package com.minhhai.amimate.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AdminSecretVerifierTest {
    @Test
    void refuses_to_start_with_empty_or_short_secret() {
        assertThrows(IllegalStateException.class, () -> new AdminSecretVerifier(""));
        assertThrows(IllegalStateException.class, () -> new AdminSecretVerifier("123456789012345"));
        assertThrows(IllegalStateException.class, () -> new AdminSecretVerifier(" ".repeat(20)));
    }

    @Test
    void matches_only_the_exact_secret() {
        var verifier = new AdminSecretVerifier("1234567890123456");
        assertTrue(verifier.matches("1234567890123456"));
        assertFalse(verifier.matches("1234567890123457"));
        assertFalse(verifier.matches(""));
        assertFalse(verifier.matches(null));
    }
}
