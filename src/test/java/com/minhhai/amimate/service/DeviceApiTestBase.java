package com.minhhai.amimate.service;

import com.minhhai.amimate.PostgresTestBase;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

abstract class DeviceApiTestBase extends PostgresTestBase {
    static final long AGENT = 2496934;
    static final String PIN = "123456";
    static final String PASSWORD = "password1";

    @Autowired private PasswordEncoder encoder;

    long createUser(String email) {
        return jdbc.queryForObject("""
                insert into app_user(email, password_hash, created_at) values (?, ?, now()) returning id""",
                Long.class, email, encoder.encode(PASSWORD));
    }

    void createDevice() {
        jdbc.update("insert into device(agent_id, name, pin_hash, created_at) values (?, 'Mimi', ?, now())",
                AGENT, encoder.encode(PIN));
    }

    Map<String, Object> device() {
        return jdbc.queryForMap("select * from device where agent_id = ?", AGENT);
    }

    ResultActions claim(long userId, String pin) throws Exception {
        return mvc.perform(post("/api/v1/devices/claim").header("Authorization", bearer(userId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deviceId\":\"%d\",\"pinCode\":\"%s\"}".formatted(AGENT, pin)));
    }

    ResultActions unclaim(long userId, String password) throws Exception {
        return mvc.perform(post("/api/v1/devices/{id}/unclaim", AGENT).header("Authorization", bearer(userId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"%s\"}".formatted(password)));
    }

    /** Chạy các lời gọi trên 20 luồng, cùng xuất phát, trả về mã HTTP theo đúng thứ tự. */
    static List<Integer> together(List<Callable<ResultActions>> calls) throws Exception {
        var start = new CountDownLatch(1);
        List<Integer> codes = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(20)) {
            List<Future<Integer>> futures = calls.stream().map(call -> pool.submit(() -> {
                start.await();
                return call.call().andReturn().getResponse().getStatus();
            })).toList();
            start.countDown();
            for (var f : futures) codes.add(f.get());
        }
        return codes;
    }
}
