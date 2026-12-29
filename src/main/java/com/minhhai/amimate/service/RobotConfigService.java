package com.minhhai.amimate.service;

import com.minhhai.amimate.repository.DeviceRepository;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;

/** Cấu hình cho máy chủ robot. Khóa Google và OpenAI không nằm ở đây: máy chủ robot tự giữ. */
@Service
public class RobotConfigService {
    private final DeviceRepository devices;
    private final JsonNode serverBase;
    private final JsonNode agentModels;

    RobotConfigService(DeviceRepository devices, JsonMapper json) {
        this.devices = devices;
        this.serverBase = json.readTree(read("server-base.json"));
        ObjectNode agent = (ObjectNode) json.readTree(read("agent-models.json"));
        this.agentModels = agent.put("prompt", read("persona.txt").strip());
    }

    public JsonNode serverBase() {
        return serverBase;
    }

    /** Rỗng nếu MAC chưa đăng ký. */
    public Optional<JsonNode> agentModels(String mac) {
        return devices.existsByMac(mac.toLowerCase(Locale.ROOT)) ? Optional.of(agentModels) : Optional.empty();
    }

    private static String read(String name) {
        try {
            return new ClassPathResource("robot/" + name).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
