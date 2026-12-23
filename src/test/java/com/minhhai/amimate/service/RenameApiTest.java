package com.minhhai.amimate.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RenameApiTest extends DeviceApiTestBase {
    private long owner;

    @BeforeEach
    void setUp() throws Exception {
        owner = createUser("a@example.com");
        createDevice();
        claim(owner, PIN).andExpect(status().isOk());
    }

    private ResultActions rename(long userId, String name) throws Exception {
        return mvc.perform(patch("/api/v1/devices/{id}", AGENT).header("Authorization", bearer(userId))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"));
    }

    @Test
    void owner_renames_robot_and_spaces_are_trimmed() throws Exception {
        rename(owner, "  Bạn nhỏ 🤖  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceId").value(String.valueOf(AGENT)))
                .andExpect(jsonPath("$.name").value("Bạn nhỏ 🤖"))
                .andExpect(jsonPath("$.claimedAt").isNotEmpty());
        mvc.perform(get("/api/v1/devices").header("Authorization", bearer(owner)))
                .andExpect(jsonPath("$[0].name").value("Bạn nhỏ 🤖"));
    }

    @Test
    void robot_of_someone_else_and_unknown_robot_return_404() throws Exception {
        rename(createUser("b@example.com"), "Của tôi").andExpect(status().isNotFound());
        assertEquals("Mimi", device().get("name"));
        jdbc.update("delete from device");
        rename(owner, "Của tôi").andExpect(status().isNotFound());
    }

    @Test
    void bad_names_return_400() throws Exception {
        for (String bad : new String[]{"", "   ", "a".repeat(51), "a\\nb", "a\\u0000b"}) {
            rename(owner, bad).andExpect(status().isBadRequest());
        }
        mvc.perform(patch("/api/v1/devices/{id}", AGENT).header("Authorization", bearer(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        assertEquals("Mimi", device().get("name"));
        rename(owner, "a".repeat(50)).andExpect(status().isOk());
    }

    @Test
    void needs_login() throws Exception {
        mvc.perform(patch("/api/v1/devices/{id}", AGENT).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"X\"}")).andExpect(status().isUnauthorized());
        assertEquals("Mimi", device().get("name"));
    }

    @Test
    void keeping_the_data_when_removing_the_robot_keeps_the_name() throws Exception {
        rename(owner, "Phòng khách").andExpect(status().isOk());
        unclaim(owner, PASSWORD).andExpect(status().isNoContent());
        assertEquals("Phòng khách", device().get("name"));
    }
}
