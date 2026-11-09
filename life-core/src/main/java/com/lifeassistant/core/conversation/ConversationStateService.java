package com.lifeassistant.core.conversation;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

/** 读写会话的对话状态（t_conversation.state，JSON）；读坏了当空状态，不影响对话。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConversationStateService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    /** 这个会话当前的状态；没有或读不出来返回空状态。 */
    public ConversationState get(String conversationId) {
        List<String> rows = jdbc.queryForList("SELECT state FROM t_conversation WHERE id = ?", String.class, conversationId);
        String json = rows.isEmpty() ? null : rows.get(0);
        if (json == null || json.isBlank()) {
            return ConversationState.EMPTY;
        }
        try {
            return objectMapper.readValue(json, ConversationState.class);
        } catch (Exception e) {
            log.warn("会话 {} 的对话状态读不出来，当空的：{}", conversationId, e.getMessage());
            return ConversationState.EMPTY;
        }
    }

    /** 保存；空状态存成 null。 */
    public void save(String conversationId, ConversationState state) {
        String json = null;
        if (state != null && !state.empty()) {
            try {
                json = objectMapper.writeValueAsString(state);
            } catch (Exception e) {
                log.warn("对话状态存不了：{}", e.getMessage());
                return;
            }
        }
        jdbc.update("UPDATE t_conversation SET state = ? WHERE id = ?", json, conversationId);
    }

    /** 用户点了"×"：清掉，下一句当新话题。 */
    public void clear(String conversationId) {
        save(conversationId, null);
    }
}
