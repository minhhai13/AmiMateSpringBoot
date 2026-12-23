package com.minhhai.amimate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.security.core.userdetails.UserDetailsService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HttpBasicsTest extends PostgresTestBase {
    @Autowired private ApplicationContext context;

    @Test
    void health_needs_no_login() throws Exception {
        mvc.perform(get("/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(head("/health")).andExpect(status().isOk());
    }

    @Test
    void no_default_login_user_is_created() {
        // Spring tự tạo user kèm mật khẩu và in ra log nếu không tắt.
        assertEquals(0, context.getBeanNamesForType(UserDetailsService.class).length);
    }

    @Test
    void unknown_url_with_valid_token_returns_404_not_401() throws Exception {
        long user = jdbc.queryForObject("insert into app_user(email, password_hash, created_at) "
                + "values ('a@example.com', 'x', now()) returning id", Long.class);
        mvc.perform(get("/api/v1/khong-ton-tai").header("Authorization", bearer(user))).andExpect(status().isNotFound());
    }

    @Test
    void api_without_token_returns_401() throws Exception {
        mvc.perform(get("/api/v1/devices")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/khong-ton-tai")).andExpect(status().isUnauthorized());
    }
}
