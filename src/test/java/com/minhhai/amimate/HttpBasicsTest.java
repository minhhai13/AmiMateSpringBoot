package com.minhhai.amimate;

import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HttpBasicsTest extends PostgresTestBase {
    @Test
    void health_needs_no_login() throws Exception {
        mvc.perform(get("/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void unknown_url_with_valid_token_returns_404_not_401() throws Exception {
        mvc.perform(get("/api/v1/khong-ton-tai").header("Authorization", bearer(1))).andExpect(status().isNotFound());
    }

    @Test
    void api_without_token_returns_401() throws Exception {
        mvc.perform(get("/api/v1/devices")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/khong-ton-tai")).andExpect(status().isUnauthorized());
    }
}
