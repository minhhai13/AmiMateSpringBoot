package com.minhhai.amimate.service;

import com.minhhai.amimate.service.HistoryEraser.Robot;
import org.springframework.stereotype.Service;

@Service
public class ChatDeleteService {
    private final DeviceService devices;
    private final ChatQueryService query;
    private final HistoryEraser eraser;
    private final ChatStore store;

    ChatDeleteService(DeviceService devices, ChatQueryService query, HistoryEraser eraser, ChatStore store) {
        this.devices = devices;
        this.query = query;
        this.eraser = eraser;
        this.store = store;
    }

    public void delete(long userId, long agentId, long chatId) {
        query.requireChat(userId, agentId, chatId);
        var robot = new Robot(devices.requireOwned(userId, agentId).getId(), agentId);
        eraser.eraseChat(robot, chatId, () -> devices.requireStillOwned(userId, agentId),
                () -> store.deleteChat(robot.deviceId(), chatId));
    }
}
