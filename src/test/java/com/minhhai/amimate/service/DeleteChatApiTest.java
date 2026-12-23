package com.minhhai.amimate.service;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.BadData;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.TokenRejected;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DeleteChatApiTest extends EraseApiTestBase {
    @BeforeEach
    void setUp() throws Exception {
        xiaozhi.addChats(AGENT, 1, 3, 4);
        xiaozhi.addMemories(AGENT, 901L);
        sync(owner, AGENT).andExpect(status().isOk());
        xiaozhi.takeRequests();
    }

    @Test
    void deleted_chat_does_not_come_back_after_sync() throws Exception {
        deleteChat(owner, 2).andExpect(status().isNoContent());
        assertEquals(1, xiaozhi.takeRequests());
        assertEquals(List.of(3L, 1L), xiaozhi.chatIds(AGENT));
        assertEquals(List.of(901L), xiaozhi.memoryIds(AGENT));
        assertEquals(8, count("chat_message"));
        open(owner, 2).andExpect(status().isNotFound());
        deleteChat(owner, 2).andExpect(status().isNotFound());

        xiaozhi.addChat(AGENT, 4, 2);
        sync(owner, AGENT).andExpect(jsonPath("$.newChats").value(1))
                .andExpect(jsonPath("$.chats.items[*].chatId", contains(4, 3, 1)));
    }

    @Test
    void deleting_every_chat_leaves_a_working_empty_list() throws Exception {
        for (long id = 1; id <= 3; id++) deleteChat(owner, id).andExpect(status().isNoContent());
        sync(owner, AGENT).andExpect(status().isOk()).andExpect(jsonPath("$.chats.items.length()").value(0));
    }

    @Test
    void xiaozhi_failure_keeps_the_chat() throws Exception {
        xiaozhi.onDelete(id -> {
            throw new Unavailable();
        });
        deleteChat(owner, 2).andExpect(status().isBadGateway());
        xiaozhi.onDelete(id -> {
            throw new TokenRejected();
        });
        deleteChat(owner, 2).andExpect(status().isServiceUnavailable());
        xiaozhi.onDelete(id -> {
            throw new BadData();   // Xiaozhi từ chối và chat vẫn còn
        });
        deleteChat(owner, 2).andExpect(status().isBadGateway());
        assertEquals(3, count("chat_session"));
        open(owner, 2).andExpect(status().isOk());
    }

    @Test
    void refused_because_already_gone_is_success() throws Exception {
        xiaozhi.deleteChat(2);
        xiaozhi.onDelete(id -> {
            throw new BadData();
        });
        deleteChat(owner, 2).andExpect(status().isNoContent());
        assertEquals(2, count("chat_session"));
    }

    @Test
    void stranger_and_former_owner_get_404_and_xiaozhi_is_not_called() throws Exception {
        long other = createUser("b@example.com");
        deleteChat(other, 2).andExpect(status().isNotFound());
        deleteChat(owner, 99).andExpect(status().isNotFound());
        unclaim(owner, PASSWORD).andExpect(status().isNoContent());
        deleteChat(owner, 2).andExpect(status().isNotFound());
        assertEquals(0, xiaozhi.takeRequests());
        assertEquals(3, count("chat_session"));
    }

    @Test
    void ten_parallel_deletes_of_one_chat() throws Exception {
        var codes = together(Collections.nCopies(10, () -> deleteChat(owner, 2)));
        assertTrue(codes.contains(204), codes::toString);
        assertTrue(codes.stream().allMatch(c -> c == 204 || c == 404), codes::toString);
        assertEquals(2, count("chat_session"));
    }
}
