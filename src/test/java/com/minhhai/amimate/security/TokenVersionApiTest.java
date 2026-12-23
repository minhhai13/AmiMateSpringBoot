package com.minhhai.amimate.security;

import com.minhhai.amimate.PostgresTestBase;
import com.minhhai.amimate.repository.UserRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Instant;
import java.util.Date;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TokenVersionApiTest extends PostgresTestBase {
    @MockitoSpyBean private UserRepository users;
    @Value("${app.jwt.secret}") private String secret;
    private long user;

    @BeforeEach
    void setUp() {
        user = jdbc.queryForObject("insert into app_user(email, password_hash, created_at) "
                + "values ('a@example.com', 'x', now()) returning id", Long.class);
    }

    private void expect(String authorization, int code) throws Exception {
        mvc.perform(get("/api/v1/devices").header("Authorization", authorization)).andExpect(status().is(code));
    }

    @Test
    void old_token_returns_401_after_version_changes() throws Exception {
        String old = bearer(user);
        expect(old, 200);
        jdbc.update("update app_user set token_version = token_version + 1");
        expect(old, 401);
        expect(bearer(user), 200);
    }

    @Test
    void token_of_deleted_user_returns_401() throws Exception {
        String token = bearer(user);
        jdbc.update("delete from app_user");
        expect(token, 401);
    }

    @Test
    void token_issued_before_versions_existed_still_works_until_the_version_changes() throws Exception {
        String old = "Bearer " + Jwts.builder().subject(String.valueOf(user)).issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(600)))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret))).compact();
        expect(old, 200);
        jdbc.update("update app_user set token_version = 1");
        expect(old, 401);
    }

    @Test
    void health_does_not_touch_database() throws Exception {
        mvc.perform(get("/health")).andExpect(status().isOk());
        verify(users, never()).findTokenVersion(anyLong());
    }
}
