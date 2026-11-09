package com.lifeassistant.core.conversation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeassistant.core.config.LifeProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Objects;

/**
 * 会话记忆：消息全量保存在 t_chat_message，给模型时只取最近 N 条，而且总字数不超过 MAX_CHARS（行程、比价这类长回答
 * 几条就很长），超出的从最早的开始丢，至少留最近 MIN_KEEP 条。丢掉的部分由 ConversationSummarizer 压缩成摘要。
 * <p>
 * 没用 Spring AI 的 MessageWindowChatMemory：它每次会用窗口内的消息覆盖整个会话，
 * 超出窗口的历史会被删掉，而我们要保留全部历史给前端展示。
 * <p>
 * 助手消息上带了卡片时，把卡片的文字版接在正文后面给模型，模型才知道用户看到的是哪些餐厅、航班。
 */
@Component
@RequiredArgsConstructor
public class PersistentChatMemory implements ChatMemory {

    private final ChatMessageMapper chatMessageMapper;
    private final LifeProperties properties;
    private final ObjectMapper objectMapper;

    /** 追加消息；跳过工具消息和空文本（如只含工具调用的助手消息）。 */
    @Override
    public void add(String conversationId, List<Message> messages) {
        for (Message message : messages) {
            if (message.getMessageType() == MessageType.TOOL || !StringUtils.hasText(message.getText())) {
                continue;
            }
            ChatMessageEntity entity = new ChatMessageEntity();
            entity.setConversationId(conversationId);
            entity.setRole(message.getMessageType().name());
            entity.setContent(message.getText());
            chatMessageMapper.insert(entity);
        }
    }

    /** 给模型的最近原文最多这么多字 */
    static final int MAX_CHARS = 16000;
    /** 再长也至少留最近几条 */
    static final int MIN_KEEP = 4;

    /** 取给模型的最近原文（见类注释）。 */
    @Override
    public List<Message> get(String conversationId) {
        return recent(conversationId).stream()
                .map(this::toMessage)
                .filter(Objects::nonNull)
                .toList();
    }

    /** 给模型看的最近几条原文（按时间正序）：最多 memory-window 条、总字数不超过 MAX_CHARS。 */
    public List<ChatMessageEntity> recent(String conversationId) {
        return trim(chatMessageMapper.selectRecent(conversationId, properties.getModels().getMemoryWindow()));
    }

    /** 从最早的开始丢，直到总字数不超过 MAX_CHARS，至少留 MIN_KEEP 条。 */
    static List<ChatMessageEntity> trim(List<ChatMessageEntity> messages) {
        int total = messages.stream().mapToInt(m -> m.getContent() == null ? 0 : m.getContent().length()).sum();
        int from = 0;
        while (total > MAX_CHARS && messages.size() - from > MIN_KEEP) {
            String content = messages.get(from).getContent();
            total -= content == null ? 0 : content.length();
            from++;
        }
        return messages.subList(from, messages.size());
    }

    /** 删除会话的全部消息。 */
    @Override
    public void clear(String conversationId) {
        chatMessageMapper.delete(new LambdaQueryWrapper<ChatMessageEntity>()
                .eq(ChatMessageEntity::getConversationId, conversationId));
    }

    /** 数据库行转回 Spring AI 消息；TOOL 和没有内容的助手消息返回 null，由调用方过滤。 */
    private Message toMessage(ChatMessageEntity entity) {
        return switch (MessageType.valueOf(entity.getRole())) {
            case USER -> new UserMessage(entity.getContent());
            case ASSISTANT -> {
                String text = (entity.getContent() + cardSummaries(entity.getMetadata())).strip();
                yield text.isEmpty() ? null : new AssistantMessage(text);
            }
            case SYSTEM -> new SystemMessage(entity.getContent());
            case TOOL -> null;
        };
    }

    /** metadata.cards 里每张卡片的 summary，拼成"[已展示给用户的卡片]"段落；没有卡片返回空串。 */
    private String cardSummaries(String metadata) {
        if (metadata == null || metadata.isBlank()) {
            return "";
        }
        try {
            StringBuilder out = new StringBuilder();
            for (JsonNode card : objectMapper.readTree(metadata).path("cards")) {
                if (card.hasNonNull("summary")) {
                    out.append("\n").append(card.get("summary").asText());
                }
            }
            return out.isEmpty() ? "" : "\n\n[已展示给用户的卡片]" + out;
        } catch (Exception e) {
            return "";
        }
    }
}
