package com.minhhai.amimate.service;

import com.jayway.jsonpath.JsonPath;
import com.minhhai.amimate.PostgresTestBase;
import com.minhhai.amimate.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProvisionApiTest extends PostgresTestBase {
    @Autowired private PasswordEncoder encoder;
    @Autowired private DeviceService devices;

    private ResultActions provision(String agentId, String secret) throws Exception {
        var request = post("/api/v1/devices/provision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"agentId\":\"%s\",\"name\":\"Mimi\"}".formatted(agentId));
        if (secret != null) request.header("X-Admin-Secret", secret);
        return mvc.perform(request);
    }

    private long userOwning(long agentId) {
        Long userId = jdbc.queryForObject("""
                insert into app_user(email, password_hash, created_at) values (?, 'x', now()) returning id""",
                Long.class, "user" + agentId + "@example.com");
        jdbc.update("update device set owner_id = ?, claimed_at = now() where agent_id = ?", userId, agentId);
        return userId;
    }

    @Test
    void provision_returns_six_digit_pin_and_stores_bcrypt_hash() throws Exception {
        String body = provision("2496934", ADMIN_SECRET).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String pin = JsonPath.read(body, "$.pinCode");
        assertTrue(pin.matches("\\d{6}"), "PIN phải đúng 6 chữ số");

        Map<String, Object> row = jdbc.queryForMap("select * from device");
        assertEquals(2496934L, row.get("agent_id"));
        assertEquals("Mimi", row.get("name"));
        assertTrue(row.get("pin_hash").toString().startsWith("$2"));
        assertTrue(encoder.matches(pin, row.get("pin_hash").toString()));
        assertNull(row.get("owner_id"));
        assertEquals(0, row.get("failed_pin_attempts"));
    }

    @Test
    void provision_same_agent_twice_returns_409() throws Exception {
        provision("2496934", ADMIN_SECRET).andExpect(status().isCreated());
        provision("2496934", ADMIN_SECRET).andExpect(status().isConflict());
    }

    @Test
    void agent_id_of_19_digits_returns_400() throws Exception {
        provision("1".repeat(19), ADMIN_SECRET).andExpect(status().isBadRequest());
        provision("9".repeat(18), ADMIN_SECRET).andExpect(status().isCreated());
    }

    @Test
    void control_characters_in_name_return_400_not_409() throws Exception {
        mvc.perform(post("/api/v1/devices/provision").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Admin-Secret", ADMIN_SECRET)
                        .content("{\"agentId\":\"1\",\"name\":\"a\\u0000\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void wrong_or_missing_admin_secret_returns_403() throws Exception {
        provision("2496934", null).andExpect(status().isForbidden());
        provision("2496934", ADMIN_SECRET + "x").andExpect(status().isForbidden());
        assertEquals(0, jdbc.queryForObject("select count(*) from device", Integer.class));
    }

    @Test
    void device_id_in_json_is_a_string() throws Exception {
        provision("2496934", ADMIN_SECRET).andExpect(jsonPath("$.deviceId").value("2496934"));
        long userId = userOwning(2496934);
        mvc.perform(get("/api/v1/devices").header("Authorization", bearer(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].deviceId").value("2496934"))
                .andExpect(jsonPath("$[0].claimedAt").isNotEmpty());
    }

    @Test
    void only_the_owner_reaches_a_device() throws Exception {
        provision("1", ADMIN_SECRET);
        provision("2", ADMIN_SECRET);
        provision("3", ADMIN_SECRET);
        long mine = userOwning(1);
        userOwning(2);

        assertEquals(1L, devices.requireOwned(mine, 1).getAgentId());
        for (long other : new long[]{2, 3, 999}) {
            assertTrue(devices.findOwned(mine, other).isEmpty());
            var e = assertThrows(ApiException.class, () -> devices.requireOwned(mine, other));
            assertEquals(HttpStatus.NOT_FOUND, e.getStatus());
        }
        mvc.perform(get("/api/v1/devices").header("Authorization", bearer(mine)))
                .andExpect(jsonPath("$.length()").value(1));
    }

    private ResultActions provisionWithMac(String agentId, String mac) throws Exception {
        return mvc.perform(post("/api/v1/devices/provision").contentType(MediaType.APPLICATION_JSON)
                .header("X-Admin-Secret", ADMIN_SECRET)
                .content("{\"agentId\":\"%s\",\"macAddress\":\"%s\"}".formatted(agentId, mac)));
    }

    private ResultActions setHardware(String agentId, String mac, String secret) throws Exception {
        var request = put("/api/v1/devices/{id}/hardware", agentId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"macAddress\":\"%s\"}".formatted(mac));
        if (secret != null) request.header("X-Admin-Secret", secret);
        return mvc.perform(request);
    }

    @Test
    void mac_is_stored_in_lower_case_and_must_be_unique() throws Exception {
        provisionWithMac("1", "AA:BB:CC:DD:EE:01").andExpect(status().isCreated());
        assertEquals("aa:bb:cc:dd:ee:01", jdbc.queryForObject("select mac from device", String.class));
        provisionWithMac("2", "aa:bb:cc:dd:ee:01").andExpect(status().isConflict());
        provisionWithMac("3", "aabbccddee01").andExpect(status().isBadRequest());
        provision("4", ADMIN_SECRET).andExpect(status().isCreated());
        setHardware("4", "aa:bb:cc:dd:ee:01", ADMIN_SECRET).andExpect(status().isConflict());
    }

    @Test
    void changing_mac_clears_client_id() throws Exception {
        provisionWithMac("1", "aa:bb:cc:dd:ee:01");
        jdbc.update("update device set client_id = gen_random_uuid()");
        setHardware("1", "AA:BB:CC:DD:EE:01", ADMIN_SECRET).andExpect(status().isNoContent());
        var row = jdbc.queryForMap("select mac, client_id from device");
        assertEquals("aa:bb:cc:dd:ee:01", row.get("mac"));
        assertNull(row.get("client_id"));
    }

    @Test
    void hardware_needs_admin_secret_and_a_known_robot() throws Exception {
        provision("1", ADMIN_SECRET);
        setHardware("1", "aa:bb:cc:dd:ee:01", null).andExpect(status().isForbidden());
        setHardware("1", "aa:bb:cc:dd:ee:01", ADMIN_SECRET + "x").andExpect(status().isForbidden());
        setHardware("9", "aa:bb:cc:dd:ee:01", ADMIN_SECRET).andExpect(status().isNotFound());
        setHardware("1", "abc", ADMIN_SECRET).andExpect(status().isBadRequest());
        assertNull(jdbc.queryForObject("select mac from device", String.class));
    }
}
