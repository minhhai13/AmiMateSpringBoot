package com.minhhai.amimate.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Một câu vừa nói, do máy chủ robot gửi. chatType: 1 người nói, 2 robot, 3 công cụ. */
public record RobotReportRequest(
        @NotNull String macAddress,
        @NotNull UUID sessionId,
        @NotNull Integer chatType,
        String content,
        @NotNull Long reportTime
) {}
