package com.lifeassistant.core.conversation;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 同一个会话同时只能有一轮在回答：两个标签页同时发，第二条直接提示"正在回答"，不然本轮的标记、卡片通道、
 * 扣费去重都会被第二轮覆盖。在扣积分、重置本轮状态之前占用，这一轮结束（完成、出错、用户停止）时放开。
 * 超过 10 分钟还没放开的当已经结束（一轮最长 8 分钟）。只有一个后端实例，锁放在内存里。
 */
@Component
public class ConversationLocks {

    private static final long MAX_MS = 10 * 60 * 1000;

    private final Map<String, Long> busy = new ConcurrentHashMap<>();

    /** 占用这个会话：成功返回凭证（放开时要带上），已经有一轮在回答返回 null。 */
    public Long tryAcquire(String conversationId) {
        long now = System.nanoTime();
        Long previous = busy.putIfAbsent(conversationId, now);
        if (previous == null) {
            return now;
        }
        if ((now - previous) / 1_000_000 >= MAX_MS && busy.replace(conversationId, previous, now)) {
            return now;
        }
        return null;
    }

    /** 放开；凭证对不上（已经超时被别的一轮占了）时不动。 */
    public void release(String conversationId, Long token) {
        if (token != null) {
            busy.remove(conversationId, token);
        }
    }
}
