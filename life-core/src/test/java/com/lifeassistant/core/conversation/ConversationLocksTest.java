package com.lifeassistant.core.conversation;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 同一个会话同时只能有一轮在回答。 */
class ConversationLocksTest {

    @Test
    void secondTurnWaitsUntilTheFirstIsReleased() {
        ConversationLocks locks = new ConversationLocks();
        Long first = locks.tryAcquire("c1");
        assertThat(first).isNotNull();
        assertThat(locks.tryAcquire("c1")).isNull();
        assertThat(locks.tryAcquire("c2")).isNotNull();
        // 凭证不对放不开
        locks.release("c1", first + 1);
        assertThat(locks.tryAcquire("c1")).isNull();
        locks.release("c1", first);
        assertThat(locks.tryAcquire("c1")).isNotNull();
    }
}
