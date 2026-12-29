package com.minhhai.amimate.service;

import com.jayway.jsonpath.JsonPath;
import com.minhhai.amimate.security.RobotTokenSigner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RobotGateApiTest extends DeviceApiTestBase {
    private static final String MAC = "aa:bb:cc:dd:ee:ff";
    private static final String CLIENT = "8f1b6a52-3c1e-4d0a-9f58-2f6f0f3a7b11";
    private static final String OTHER = "11111111-3c1e-4d0a-9f58-2f6f0f3a7b11";

    @Autowired private RobotTokenSigner signer;

    @BeforeEach
    void setUp() {
        createDevice();
        jdbc.update("update device set mac = ?", MAC);
    }

    private ResultActions ota(String mac, String client) throws Exception {
        var request = post("/robot/ota/").contentType(MediaType.APPLICATION_JSON).content("{\"version\":2}");
        if (mac != null) request.header("Device-Id", mac);
        if (client != null) request.header("Client-Id", client);
        return mvc.perform(request);
    }

    private Object savedClient() {
        return device().get("client_id");
    }

    /** Giá trị mẫu tính bằng core/auth.py của máy chủ robot. */
    @Test
    void token_matches_python_server() {
        assertEquals("kqfj3C48fEL1IRKXqaNbT4Dig_EhlabvV12uqP5LJwI.1767000000", signer.sign(CLIENT, MAC, 1_767_000_000));
    }

    @Test
    void known_robot_gets_url_and_token() throws Exception {
        String body = ota(MAC, CLIENT).andExpect(status().isOk())
                .andExpect(jsonPath("$.websocket.url").value("wss://example.test/robot/ws"))
                .andExpect(jsonPath("$.websocket.version").value(1))
                .andExpect(jsonPath("$.server_time.timezone_offset").value(420))
                .andExpect(jsonPath("$.firmware").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.websocket.token");
        long issued = Long.parseLong(token.substring(token.indexOf('.') + 1));
        assertEquals(signer.sign(CLIENT, MAC, issued), token);
        assertTrue(Math.abs(issued - clock.instant().getEpochSecond()) < 5);
        long millis = JsonPath.<Number>read(body, "$.server_time.timestamp").longValue();
        assertTrue(Math.abs(millis - clock.millis()) < 5000);
    }

    @Test
    void first_client_id_is_remembered_and_others_are_refused() throws Exception {
        ota(MAC, CLIENT).andExpect(status().isOk());
        assertEquals(CLIENT, savedClient().toString());
        ota(MAC, OTHER).andExpect(status().isForbidden());
        ota(MAC, CLIENT).andExpect(status().isOk());
        assertEquals(CLIENT, savedClient().toString());
    }

    @Test
    void two_first_calls_at_once_keep_one_client_id() throws Exception {
        var codes = together(List.of(() -> ota(MAC, CLIENT), () -> ota(MAC, OTHER)));
        assertEquals(List.of(200, 403), codes.stream().sorted().toList());
        assertEquals(codes.get(0) == 200 ? CLIENT : OTHER, savedClient().toString());
    }

    @Test
    void mac_is_case_insensitive_and_signed_as_sent() throws Exception {
        String upper = MAC.toUpperCase();
        String body = ota(upper, CLIENT).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.websocket.token");
        assertEquals(signer.sign(CLIENT, upper, Long.parseLong(token.split("\\.")[1])), token);
    }

    @Test
    void unknown_mac_returns_404() throws Exception {
        ota("aa:bb:cc:dd:ee:00", CLIENT).andExpect(status().isNotFound());
    }

    @Test
    void missing_or_bad_headers_return_400() throws Exception {
        ota(null, CLIENT).andExpect(status().isBadRequest());
        ota(MAC, null).andExpect(status().isBadRequest());
        ota("x", CLIENT).andExpect(status().isBadRequest());
        ota(MAC, "x").andExpect(status().isBadRequest());
        assertNull(savedClient());
    }

    @Test
    void too_many_calls_from_one_ip_return_429() throws Exception {
        for (int i = 0; i < 30; i++) ota("aa:bb:cc:dd:ee:00", CLIENT).andExpect(status().isNotFound());
        ota(MAC, CLIENT).andExpect(status().isTooManyRequests());
    }
}
