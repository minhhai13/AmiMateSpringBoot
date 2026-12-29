package com.minhhai.amimate.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChatDeleteService {
    private final DeviceService devices;
    private final ChatQueryService query;
    private final ChatStore store;

    ChatDeleteService(DeviceService devices, ChatQueryService query, ChatStore store) {
        this.devices = devices;
        this.query = query;
        this.store = store;
    }

    @Transactional
    public void delete(long userId, long agentId, long chatId) {
        devices.lockOwned(userId, agentId);
        store.deleteChat(query.requireChat(userId, agentId, chatId).getId());
    }
}
