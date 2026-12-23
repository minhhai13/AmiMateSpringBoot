package com.minhhai.amimate.security;

import com.minhhai.amimate.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Chạy Tomcat thật, vì MockMvc không xử lý X-Forwarded-For. Ở đây máy test đóng vai Caddy. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ForwardedIpTest extends PostgresTestBase {
    @LocalServerPort private int port;

    private int login(String forwardedFor) throws Exception {
        try (var http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
                    .header("Content-Type", "application/json").header("X-Forwarded-For", forwardedFor)
                    .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"a@example.com\",\"password\":\"sai-mat-khau\"}"))
                    .build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }

    @Test
    void limits_use_the_address_seen_by_the_proxy() throws Exception {
        for (int i = 0; i < 5; i++) assertEquals(401, login("1.2.3.4"));
        assertEquals(429, login("1.2.3.4"));
        assertEquals(429, login("9.9.9.9, 1.2.3.4"));   // phần do người dùng tự khai không được tin
        assertEquals(401, login("5.6.7.8"));
    }
}
