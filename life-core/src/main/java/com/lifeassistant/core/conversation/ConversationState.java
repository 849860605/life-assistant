package com.lifeassistant.core.conversation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对话状态：这个会话现在在做什么事（task，用的哪个技能 skill），以及已经确定的条件（slots：地点、出发地、日期……）。
 * 技能可以每轮换，正在聊的对象要一直保留：问完信阳美食再问"4 天推荐什么"，地点还是信阳。
 * 只有用户说了新的值、明确换话题（RESET）或开始新会话时才变；临时插问（ASIDE）不动它。
 */
public record ConversationState(String task, String skill, Map<String, String> slots) {

    /** 条件的 key 和中文名，按这个顺序展示 */
    public static final Map<String, String> LABELS;
    /** 每个条件最长多少字 */
    private static final int MAX_VALUE = 40;

    static {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("place", "地点");
        labels.put("origin", "出发地");
        labels.put("dates", "日期");
        labels.put("days", "天数");
        labels.put("people", "人数");
        labels.put("budget", "预算");
        labels.put("prefs", "偏好");
        LABELS = java.util.Collections.unmodifiableMap(labels);
    }

    public static final ConversationState EMPTY = new ConversationState(null, null, Map.of());

    public ConversationState {
        slots = slots == null ? Map.of() : Map.copyOf(slots);
    }

    /** 这句话和当前状态的关系：接着说、开始新的事、临时插问、明确换话题。 */
    public enum Relation { CONTINUE, NEW, ASIDE, RESET }

    /** 路由模型给出的这一轮的变化：relation、新的事（可空）、这句话新说出或改掉的条件。 */
    public record Update(Relation relation, String task, Map<String, String> slots) {
    }

    public boolean empty() {
        return (task == null || task.isBlank()) && slots.isEmpty();
    }

    /**
     * 合并这一轮的变化（由代码合并，不让模型整份重写，免得它把已有条件弄丢）：
     * ASIDE 不动；RESET 先清空再记这句话说的；NEW 换成新的事，条件沿用（这句话说了新值的覆盖）；
     * CONTINUE 事情不变（给了新描述就更新），条件按这句话说的覆盖。skill 是这一轮实际用的技能。
     */
    public ConversationState merge(Update update, String skill) {
        if (update == null || update.relation() == null || update.relation() == Relation.ASIDE) {
            return this;
        }
        Map<String, String> merged = new LinkedHashMap<>(update.relation() == Relation.RESET ? Map.of() : slots);
        if (update.slots() != null) {
            update.slots().forEach((k, v) -> {
                String value = v == null ? "" : v.strip();
                if (LABELS.containsKey(k) && !value.isEmpty() && !value.equals("null")) {
                    merged.put(k, value.length() > MAX_VALUE ? value.substring(0, MAX_VALUE) : value);
                }
            });
        }
        String newTask = update.task() == null || update.task().isBlank() ? null : cut(update.task().strip(), 30);
        String t = switch (update.relation()) {
            case NEW, RESET -> newTask;
            default -> newTask != null ? newTask : task;
        };
        return new ConversationState(t, skill, merged);
    }

    /** 给模型看的一段话：正在做什么、已知条件；空状态返回 null。 */
    public String describe() {
        if (empty()) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        if (task != null && !task.isBlank()) {
            out.append("正在做：").append(clean(task)).append('\n');
        }
        List<String> known = LABELS.entrySet().stream().filter(e -> slots.containsKey(e.getKey()))
                .map(e -> e.getValue() + " " + clean(slots.get(e.getKey()))).toList();
        if (!known.isEmpty()) {
            out.append("已知条件：").append(String.join("；", known)).append('\n');
        }
        return out.toString().strip();
    }

    /** 放进提示词前去掉换行和括号这类能伪造段落的字符（条件来自用户的话）。 */
    private static String clean(String value) {
        return value.replaceAll("[\\r\\n`〔〕]", " ").strip();
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
