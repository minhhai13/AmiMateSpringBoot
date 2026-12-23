package com.minhhai.amimate.service;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

abstract class AuthApiTestBase extends DeviceApiTestBase {
    static final String EMAIL = "a@example.com";

    /** Địa chỉ mạng của các lời gọi tiếp theo. */
    String ip = "1.1.1.1";

    ResultActions auth(String path, String json) throws Exception {
        String from = ip;
        return mvc.perform(post("/api/v1/auth/" + path).contentType(MediaType.APPLICATION_JSON).content(json).with(r -> {
            r.setRemoteAddr(from);
            return r;
        }));
    }

    ResultActions sendCode(String action, String email) throws Exception {
        return auth(action + "/code", "{\"email\":\"%s\"}".formatted(email));
    }

    /** Xin mã rồi đọc mã trong thư vừa gửi. */
    String codeFor(String action, String email) throws Exception {
        sendCode(action, email).andExpect(status().isAccepted());
        var mails = mailer.takeAll();
        assertEquals(1, mails.size());
        assertEquals(email, mails.getFirst().to());
        return mails.getFirst().code();
    }

    ResultActions register(String email, String password, String code) throws Exception {
        return auth("register", "{\"email\":\"%s\",\"password\":\"%s\",\"code\":\"%s\"}".formatted(email, password, code));
    }

    ResultActions reset(String email, String code, String newPassword) throws Exception {
        return auth("password/reset", "{\"email\":\"%s\",\"code\":\"%s\",\"newPassword\":\"%s\"}".formatted(email, code, newPassword));
    }

    ResultActions login(String email, String password) throws Exception {
        return auth("login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
    }

    int users() {
        return jdbc.queryForObject("select count(*) from app_user", Integer.class);
    }

    static String wrong(String code) {
        return code.startsWith("0") ? "1" + code.substring(1) : "0" + code.substring(1);
    }
}
