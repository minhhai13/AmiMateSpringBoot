package com.minhhai.amimate.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Gỡ robot kèm xóa chat. */
class EraseHistoryApiTest extends EraseApiTestBase {
    @Test
    void erase_removes_history_name_and_owner_but_keeps_pin_and_hardware() throws Exception {
        talk();
        talk();
        Object pin = device().get("pin_hash");

        erase(owner, PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.done").value(true)).andExpect(jsonPath("$.remaining").value(0));

        assertEquals(0, count("chat_session"));
        assertEquals(0, count("chat_message"));
        var robot = device();
        assertNull(robot.get("owner_id"));
        assertNull(robot.get("claimed_at"));
        assertEquals("AmiMate Robot", robot.get("name"));
        assertEquals(pin, robot.get("pin_hash"));
        assertEquals(MAC, robot.get("mac"));
        erase(owner, PASSWORD).andExpect(status().isNotFound());   // bấm lại sau khi đã xong

        long next = createUser("b@example.com");
        claim(next, PIN).andExpect(status().isOk());
        chats(next).andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void unclaim_with_delete_drops_later_reports() throws Exception {
        var talking = UUID.randomUUID();
        talk(MAC, talking, "Bí mật nhé", "Ừ, mình nghe.");
        erase(owner, PASSWORD).andExpect(jsonPath("$.done").value(true));
        say(MAC, talking, 1, "Còn nữa").andExpect(status().isOk());
        claim(createUser("b@example.com"), PIN).andExpect(status().isOk());
        say(MAC, talking, 1, "Vẫn là người cũ đang nói").andExpect(status().isOk());
        assertEquals(0, count("chat_session"));
    }

    @Test
    void kept_history_is_still_visible_to_next_owner() throws Exception {
        long chat = talk();
        unclaim(owner, PASSWORD).andExpect(status().isNoContent());   // app cũ không gửi deleteHistory
        long next = createUser("b@example.com");
        claim(next, PIN).andExpect(status().isOk());
        open(next, chat).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
        open(owner, chat).andExpect(status().isNotFound());
    }

    @Test
    void wrong_password_stranger_and_other_robot() throws Exception {
        long other = createUser("b@example.com");
        addSecondRobot(other);
        talk();
        talk(SECOND_MAC, UUID.randomUUID(), "Chào", "Chào bạn.");
        erase(owner, "sai-mat-khau").andExpect(status().isBadRequest());
        erase(other, PASSWORD).andExpect(status().isNotFound());
        assertEquals(2, count("chat_session"));

        erase(owner, PASSWORD).andExpect(jsonPath("$.done").value(true));
        assertEquals(1, count("chat_session"));
        assertEquals(2, count("chat_message"));
    }
}
