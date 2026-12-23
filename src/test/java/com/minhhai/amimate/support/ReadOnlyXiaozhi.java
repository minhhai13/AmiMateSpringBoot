package com.minhhai.amimate.support;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient;

import java.time.Instant;
import java.util.List;

/** Cho test chỉ đọc: gọi nhầm lệnh xóa là hỏng test. */
public abstract class ReadOnlyXiaozhi implements XiaozhiClient {
    @Override
    public void deleteChat(long agentId, long chatId, Instant deadline) {
        throw new AssertionError();
    }

    @Override
    public List<Long> listMemoryIds(long agentId, Instant deadline) {
        throw new AssertionError();
    }

    @Override
    public void deleteMemory(long agentId, long memoryId, Instant deadline) {
        throw new AssertionError();
    }
}
