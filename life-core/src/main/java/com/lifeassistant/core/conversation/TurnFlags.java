package com.lifeassistant.core.conversation;

import com.lifeassistant.common.error.BizException;
import com.lifeassistant.common.error.ErrorCode;
import com.lifeassistant.core.audit.CallRecorder;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 一个会话"这一轮"的状态：用户每发一条消息清空一次，工具在这一轮里打标记。现在只用来防止规划行程时查太多：
 * 快速查价时标记 PLANNING，同一轮里完整比价、逐段查路线就直接退回，攻略只搜一两次当季玩法，让模型先把方案写出来。
 * 只放内存，重启丢了也没关系（最多这一轮不拦）。
 */
@Component
public class TurnFlags {

    /** 这一轮在规划完整行程（已经快速查过价） */
    public static final String PLANNING = "PLANNING";
    /** 一轮最长算多久，超过就当新的一轮（防止标记一直留着） */
    private static final long TURN_MS = 10 * 60 * 1000;

    private final Map<String, Turn> turns = new ConcurrentHashMap<>();

    /** 一轮里同一个工具最多调几次、所有工具加起来最多几次，防止模型在几个工具之间来回调停不下来 */
    public static final int MAX_SAME_TOOL = 6;
    public static final int MAX_TOOLS = 30;
    /** 被拦下后模型还在调：总数超过 MAX_TOOLS + 这个数就直接结束这一轮（Spring AI 只要模型还在要工具就会一直循环） */
    public static final int HARD_STOP_EXTRA = 5;
    /** 被拦下时给模型的话 */
    public static final String LIMIT_HINT = "工具调用次数已到上限，直接根据已有信息回答用户，不要再调用任何工具";

    private record Turn(String input, String city, Set<String> flags, long startedAt, Map<String, Integer> calls,
                        Map<String, Integer> counters, Map<String, Object> attrs) {
    }

    /** 用户发了一条新消息：开始新的一轮，记下这句话。 */
    public void start(String conversationId, String input) {
        start(conversationId, input, null);
    }

    /** 同上，city 是用户在页面顶部选的当前城市（没选过为空）。 */
    public void start(String conversationId, String input, String city) {
        long now = System.currentTimeMillis();
        turns.values().removeIf(t -> now - t.startedAt() > TURN_MS);
        turns.put(conversationId, new Turn(input == null ? "" : input, city == null || city.isBlank() ? null : city.trim(),
                ConcurrentHashMap.newKeySet(), now, new ConcurrentHashMap<>(), new ConcurrentHashMap<>(), new ConcurrentHashMap<>()));
    }

    /** 这个会话这一轮用户在页面上选的当前城市；没选过或不在这一轮里时返回空。 */
    public String city(String conversationId) {
        Turn t = conversationId == null ? null : turns.get(conversationId);
        return t != null && System.currentTimeMillis() - t.startedAt() <= TURN_MS ? t.city() : null;
    }

    /** 当前工具调用所属会话这一轮选的当前城市；没有时返回空。 */
    public String city() {
        Turn t = current();
        return t == null ? null : t.city();
    }

    /** 在当前工具调用所属会话的这一轮打个标记。 */
    public void mark(String flag) {
        Turn t = current();
        if (t != null) {
            t.flags().add(flag);
        }
    }

    /** 当前工具调用所属会话的这一轮有没有这个标记。 */
    public boolean has(String flag) {
        Turn t = current();
        return t != null && t.flags().contains(flag);
    }

    /**
     * 这一轮在规划、而用户这句话里没说要比价时返回 true：完整比价、逐段查路线、搜攻略这些慢工具该退回。
     * 用户明确说"比价""比好价"时不拦。
     */
    public boolean planningOnly() {
        Turn t = current();
        if (t == null || !t.flags().contains(PLANNING)) {
            return false;
        }
        return !(t.input().contains("比价") || t.input().contains("比好价") || t.input().contains("比一下价"));
    }

    /**
     * 记一次工具调用，返回这次该不该拦下：同一个工具这一轮已经调了 MAX_SAME_TOOL 次，或所有工具加起来到了 MAX_TOOLS 次。
     * 拦下后模型还接着调、总数超过 MAX_TOOLS + HARD_STOP_EXTRA 时抛异常结束这一轮（对话按出错处理，积分会退回）。
     * 不在会话里调用的（没有这一轮的记录）不拦。
     */
    public boolean tooMany(String conversationId, String tool) {
        Turn t = conversationId == null ? null : turns.get(conversationId);
        if (t == null) {
            return false;
        }
        int same = t.calls().merge(tool, 1, Integer::sum);
        int total = t.calls().values().stream().mapToInt(Integer::intValue).sum();
        if (total > MAX_TOOLS + HARD_STOP_EXTRA) {
            throw new BizException(ErrorCode.TOO_MANY_REQUESTS, "这次要查的东西太多，没能整理出回答。把问题拆小一点再试试");
        }
        return same > MAX_SAME_TOOL || total > MAX_TOOLS;
    }

    /** 这一轮里除了 exempt 列出的工具，还调过别的工具没有（工具调用期间用，按当前会话判断）。 */
    public boolean otherToolsCalled(Set<String> exempt) {
        Turn t = current();
        return t != null && t.calls().keySet().stream().anyMatch(name -> !exempt.contains(name));
    }

    /** 这一轮里某件事的次数加一并返回加后的次数（比如这一轮搜了几次）；不在会话里调用时返回 0，表示不限。 */
    public int bump(String key) {
        Turn t = current();
        return t == null ? 0 : t.counters().merge(key, 1, Integer::sum);
    }

    /** 用户这一轮说的原话；不在会话里调用时返回空。 */
    public String userInput() {
        Turn t = current();
        return t == null ? null : t.input();
    }

    /** 这一轮里第一次走到这里返回 true（之后都返回 false），用来"同一件事一轮只扣一次积分"；不在会话里调用时返回 false。 */
    public boolean once(String key) {
        Turn t = current();
        return t != null && t.flags().add("once:" + key);
    }

    /** 这一轮里 once(key) 是不是已经走过。 */
    public boolean done(String key) {
        Turn t = current();
        return t != null && t.flags().contains("once:" + key);
    }

    /** 这一轮里挂的一个对象（比如这一轮比价的扣费状态），没有就用 create 建一个；不在会话里调用时返回 null。 */
    @SuppressWarnings("unchecked")
    public <T> T attr(String key, java.util.function.Supplier<T> create) {
        Turn t = current();
        return t == null ? null : (T) t.attrs().computeIfAbsent(key, k -> create.get());
    }

    /** 现在是不是在某个会话的一轮对话里（工具调用期间）。 */
    public boolean inTurn() {
        return current() != null;
    }

    /** 用户这一轮说的话里有没有其中某个词。 */
    public boolean userSaid(String... words) {
        Turn t = current();
        if (t == null) {
            return false;
        }
        for (String w : words) {
            if (t.input().contains(w)) {
                return true;
            }
        }
        return false;
    }

    private Turn current() {
        CallRecorder.Scope scope = CallRecorder.current();
        if (scope == null || scope.conversationId() == null) {
            return null;
        }
        Turn t = turns.get(scope.conversationId());
        return t != null && System.currentTimeMillis() - t.startedAt() <= TURN_MS ? t : null;
    }
}
