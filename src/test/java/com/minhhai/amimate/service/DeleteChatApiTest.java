package com.minhhai.amimate.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DeleteChatApiTest extends EraseApiTestBase {
    private final UUID talking = UUID.randomUUID();
    private long first;
    private long second;

    @BeforeEach
    void setUp() throws Exception {
        first = talk();
        second = talk(MAC, talking, "Kể chuyện đi", "Ngày xưa có một robot.");
    }

    @Test
    void deleted_chat_is_gone_and_others_stay() throws Exception {
        deleteChat(owner, second).andExpect(status().isNoContent());
        open(owner, second).andExpect(status().isNotFound());
        deleteChat(owner, second).andExpect(status().isNotFound());
        chats(owner).andExpect(jsonPath("$.items[*].chatId", contains((int) first)));
        assertEquals(2, count("chat_message"));
    }

    @Test
    void delete_works_while_the_robot_is_talking() throws Exception {
        deleteChat(owner, second).andExpect(status().isNoContent());
        say(MAC, talking, 2, "Robot ấy rất tò mò.").andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        say(MAC, talking, 1, "Rồi sao nữa?").andExpect(status().isOk());
        assertEquals(1, count("chat_session"));

        long next = talk();   // lần nói chuyện sau vẫn được lưu
        chats(owner).andExpect(jsonPath("$.items[*].chatId", contains((int) next, (int) first)));
    }

    @Test
    void stranger_and_former_owner_get_404() throws Exception {
        long other = createUser("b@example.com");
        deleteChat(other, first).andExpect(status().isNotFound());
        deleteChat(owner, 999_999).andExpect(status().isNotFound());
        unclaim(owner, PASSWORD).andExpect(status().isNoContent());
        deleteChat(owner, first).andExpect(status().isNotFound());
        assertEquals(2, count("chat_session"));
    }

    @Test
    void ten_parallel_deletes_of_one_chat() throws Exception {
        var codes = together(Collections.nCopies(10, () -> deleteChat(owner, second)));
        assertEquals(1, codes.stream().filter(c -> c == 204).count(), codes::toString);
        assertEquals(9, codes.stream().filter(c -> c == 404).count(), codes::toString);
        assertEquals(1, count("chat_session"));
    }
}
