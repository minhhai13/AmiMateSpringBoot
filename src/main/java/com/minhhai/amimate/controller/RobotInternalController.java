package com.minhhai.amimate.controller;

import com.minhhai.amimate.dto.request.RobotReportRequest;
import com.minhhai.amimate.service.ChatRecorder;
import com.minhhai.amimate.service.RobotConfigService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** API cho máy chủ robot. Đường dẫn và dạng trả lời do phần mềm máy chủ robot quy định. Không mở ra internet. */
@RestController
@RequestMapping("/internal/robot")
public class RobotInternalController {
    private static final int UNKNOWN_ROBOT = 10041;

    public record Reply(int code, String msg, Object data) {
        static Reply ok(Object data) {
            return new Reply(0, "success", data);
        }

        static Reply unknownRobot() {
            return new Reply(UNKNOWN_ROBOT, "Robot chưa được đăng ký", null);
        }
    }

    public record RobotRequest(@NotNull String macAddress) {}

    public record TitleRequest(String title) {}

    private final RobotConfigService config;
    private final ChatRecorder recorder;

    RobotInternalController(RobotConfigService config, ChatRecorder recorder) {
        this.config = config;
        this.recorder = recorder;
    }

    @PostMapping("/config/server-base")
    public Reply serverBase() {
        return Reply.ok(config.serverBase());
    }

    @PostMapping("/config/agent-models")
    public Reply agentModels(@Valid @RequestBody RobotRequest req) {
        return config.agentModels(req.macAddress()).map(Reply::ok).orElseGet(Reply::unknownRobot);
    }

    @PostMapping("/config/correct-words")
    public Reply correctWords() {
        return Reply.ok(List.of());
    }

    @PostMapping("/agent/chat-history/report")
    public Reply report(@Valid @RequestBody RobotReportRequest req) {
        return recorder.record(req.macAddress(), req.sessionId(), req.chatType(), req.content(), req.reportTime())
                ? Reply.ok(true) : Reply.unknownRobot();
    }

    /** Máy chủ robot tự tóm tắt khi nói xong; không gửi tên thì giữ tên tạm. */
    @PostMapping("/agent/chat-title/{sessionKey}/generate")
    public Reply title(@PathVariable UUID sessionKey, @RequestBody(required = false) TitleRequest req) {
        if (req != null) recorder.rename(sessionKey, req.title());
        return Reply.ok(true);
    }

    /** Robot không nhớ chuyện giữa các cuộc trò chuyện. */
    @PostMapping("/agent/chat-summary/{sessionKey}/save")
    public Reply summary(@PathVariable UUID sessionKey) {
        return Reply.ok(true);
    }
}
