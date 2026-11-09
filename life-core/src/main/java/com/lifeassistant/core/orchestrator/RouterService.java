package com.lifeassistant.core.orchestrator;

import com.lifeassistant.core.audit.UsageRecorder;
import com.lifeassistant.core.config.LifeProperties;
import com.lifeassistant.core.conversation.ConversationState;
import com.lifeassistant.core.llm.ChatModelRegistry;
import com.lifeassistant.core.llm.ModelSpec;
import com.lifeassistant.core.skill.GeneralSkill;
import com.lifeassistant.core.skill.LifeSkill;
import com.lifeassistant.core.skill.SkillRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 顶层路由：用便宜的小模型判断这句话交给哪个技能。
 */
@Slf4j
@Service
public class RouterService {

    /** 确认用的词：整句话只能由这些词（可带"吧""啊"和标点）组成，"可以讲讲边际成本吗""好的，帮我写封邮件"这种带了新内容的不算 */
    private static final String CONFIRM_WORD = "(?:可以|好的?|好嘞|行|嗯+|ok|okay|确认|确定|没问题|没错|同意|对的?|是的|就这样|就按这个来?|按这个来?"
            + "|就这个|就它|就这家|就订这家|这一?版|保存|存一?下?|都存|全存|全都存|都保存|只存(?:行程|日程|这个|这一?版)"
            + "|记录一?下?|记一?下|记下来?|帮我记一?下?|帮我存一?下?)";
    private static final Pattern CONFIRM_ONLY = Pattern.compile(
            "^(?:" + CONFIRM_WORD + "(?:吧|啊|呀|的|了|啦|哈)?[，,。.!！~～、\\s]*)+$", Pattern.CASE_INSENSITIVE);

    private final ChatModelRegistry chatModels;
    private final SkillRegistry skillRegistry;
    private final LifeProperties properties;
    private final UsageRecorder usageRecorder;

    public RouterService(ChatModelRegistry chatModels, SkillRegistry skillRegistry,
                         LifeProperties properties, UsageRecorder usageRecorder) {
        this.chatModels = chatModels;
        this.skillRegistry = skillRegistry;
        this.properties = properties;
        this.usageRecorder = usageRecorder;
    }

    /**
     * 路由结果，模型按这个结构输出 JSON。scenes 是分了场景的技能这一轮要用的场景（可多个）；
     * 为 null 表示沿用上一轮的场景，为空表示拿不准、全部带上。
     * relation、task、slots 是这一轮对话状态的变化（见 ConversationState）：和当前状态的关系、新的事、这句话新说出的条件。
     */
    public record RouteDecision(String skillId, String reason, List<String> scenes, String relation, String task,
                                java.util.Map<String, String> slots) {

        public RouteDecision(String skillId, String reason) {
            this(skillId, reason, null, ConversationState.Relation.CONTINUE.name(), null, null);
        }

        public RouteDecision(String skillId, String reason, List<String> scenes) {
            this(skillId, reason, scenes, ConversationState.Relation.CONTINUE.name(), null, null);
        }

        /** 这一轮对话状态的变化；relation 不认识时按接着说处理。 */
        public ConversationState.Update update() {
            ConversationState.Relation r;
            try {
                r = relation == null ? ConversationState.Relation.CONTINUE
                        : ConversationState.Relation.valueOf(relation.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                r = ConversationState.Relation.CONTINUE;
            }
            return new ConversationState.Update(r, task, slots);
        }
    }

    /**
     * 用路由模型（temperature=0）做结构化输出并记录用量；结果无效或调用失败时走 fallback，不抛异常。
     *
     * @param lastSkillId 上一轮的技能，用户追问时（"那周日呢"）通常沿用
     */
    public RouteDecision route(String input, String lastSkillId, Long userId, String conversationId) {
        return route(input, lastSkillId, ConversationState.EMPTY, userId, conversationId);
    }

    /** 同上，带着当前对话状态判断：接着当前的事说就用状态里的技能，新说出的条件一起提取出来。 */
    public RouteDecision route(String input, String lastSkillId, ConversationState state, Long userId, String conversationId) {
        if (isFollowUpConfirmation(input) && lastSkillId != null && skillRegistry.contains(lastSkillId)) {
            return new RouteDecision(lastSkillId, "确认上一轮的方案，沿用上一轮技能");
        }
        try {
            ModelSpec model = chatModels.resolve(chatModels.models().getRouter());
            ResponseEntity<ChatResponse, RouteDecision> response = chatModels.quickClient(model).prompt()
                    .system(systemPrompt(lastSkillId, state))
                    .user(input)
                    .options(ChatModelRegistry.options(model, 0.0))
                    .call()
                    .responseEntity(RouteDecision.class);
            ChatResponse chatResponse = response.response();
            if (chatResponse != null) {
                usageRecorder.record(userId, conversationId, "ROUTER", model.id(), chatResponse.getMetadata().getUsage());
            }
            RouteDecision decision = response.entity();
            if (decision == null || !skillRegistry.contains(decision.skillId())) {
                return fallback(lastSkillId, "路由结果无效");
            }
            // 只留这个技能真有的场景；分场景的技能没给出有效场景时按全部带上
            java.util.Map<String, String> known = skillRegistry.get(decision.skillId()).scenes();
            List<String> scenes = decision.scenes() == null ? List.of()
                    : decision.scenes().stream().filter(known::containsKey).distinct().toList();
            return new RouteDecision(decision.skillId(), decision.reason(), scenes, decision.relation(), decision.task(),
                    decision.slots());
        } catch (RuntimeException e) {
            log.warn("路由失败，使用兜底技能：{}", e.getMessage());
            return fallback(lastSkillId, "路由失败");
        }
    }

    /**
     * 是不是对上一轮方案的纯确认（可以、好的、记录一下、可以，都存……）。这类回复离开上下文看不出领域，
     * 交给模型容易被分到通用技能，结果只记成记忆、没保存行程，所以直接按规则沿用上一轮技能。
     * 只认整句都是确认语的；带了别的内容（"可以讲讲边际成本吗"）交给模型重新判断，模型提示词里也有上一轮技能。
     */
    static boolean isFollowUpConfirmation(String input) {
        if (input == null) {
            return false;
        }
        String text = input.trim();
        return text.length() <= 20 && CONFIRM_ONLY.matcher(text).matches();
    }

    /** 兜底：上一轮技能仍存在就沿用，否则交给通用技能。 */
    private RouteDecision fallback(String lastSkillId, String reason) {
        String id = lastSkillId != null && skillRegistry.contains(lastSkillId) ? lastSkillId : GeneralSkill.ID;
        return new RouteDecision(id, reason);
    }

    /** 拼路由提示词：列出所有技能的说明和示例问法，并带上上一轮技能以便追问时沿用。 */
    private String systemPrompt(String lastSkillId, ConversationState state) {
        String skills = skillRegistry.all().stream()
                .map(LifeSkill.class::cast)
                .map(s -> "- %s：%s。例如：%s".formatted(s.id(), s.description(), String.join("；", s.routingExamples()))
                        + (s.scenes().isEmpty() ? "" : "\n  场景（scenes 填 id，可多选）：" + s.scenes().entrySet().stream()
                        .map(e -> e.getKey() + " " + e.getValue()).collect(Collectors.joining("；"))))
                .collect(Collectors.joining("\n"));
        return """
                你是个人生活助手的路由器。根据用户这句话，判断应该交给哪个技能处理。
                可选技能：
                %s

                上一轮使用的技能：%s。
                当前对话状态（前面的对话正在做的事和已经定下的条件）：
                %s
                判断规则（按顺序）：
                0. 这句话只是追问、补充或确认当前状态里的那件事（没开始新的事），用状态里的技能；
                   开始了新的事（比如从问美食变成问"玩几天怎么安排"），按下面的规则选技能，地点等条件沿用状态。
                1. 追问或补充上一轮的内容（"那周日呢""换个便宜点的""回程呢""第二家有含早的吗"），沿用上一轮的技能。
                2. 认可、保存或记录上一轮的方案（"可以""记录一下""都存"），沿用上一轮的技能。
                3. 话题换了就按新话题判断，不要因为上一轮是某个技能就沿用。
                4. 让助手"在某个时间提醒我做某事"、新建或查询日程，归日程；但规划行程时顺带建提醒归出游，
                   选定上一轮推荐的餐厅并约时间（"就这家，周六晚上去"）归美食。
                5. 告诉助手关于自己的长期信息并要求记住或忘掉（忌口、伤病、家人），归通用。
                6. 只问天气、不涉及出行安排，归通用；为出行、爬山问天气或问适不适合去，归出游。
                7. 订机票、酒店，问交通路线、景点和攻略，问"玩几天推荐什么""几天怎么安排"，都归出游。
                8. 找餐厅、吃什么、问某家店怎么样，归美食；规划行程时顺带安排吃饭归出游，
                   上一轮在出游里追问"附近有什么好吃的"按规则 1 沿用出游。
                选的技能有场景时，scenes 填这句话要用到的场景 id：一件事一个场景，几件相关的事可以多选
                （比如规划爬山行程选 plan 和 hiking，规划时顺便比价选 plan 和 query）；拿不准就留空数组，会全部带上。
                追问、确认上一轮时，scenes 填上一轮那件事的场景。
                另外输出这句话和当前对话状态的关系 relation（四选一）：
                - CONTINUE：接着当前的事说，包括追问、补充或改条件（"那杭州呢""换成周日"）、换个问法、确认；
                - NEW：开始一件新的事（比如从找餐厅变成规划行程、从出游变成建提醒）；这句话没说的地点、日期等条件默认沿用当前状态；
                - ASIDE：临时插问一件和当前的事无关的小事（问汇率、写段文字、问个常识），答完还会回到当前的事；
                - RESET：用户明确说换个话题、不说这个了、重新开始。
                没有当前状态时用 NEW。
                task：relation 是 NEW 或 RESET 时，用 15 个字以内写这件事，带上地点（如"规划信阳4天行程""找信阳的餐厅"）；
                CONTINUE 时事情有变化（比如换了地点）写新的，没变化留空；ASIDE 留空。
                slots：只填这句话里新说出或改掉的条件，没说的不要填，不要从状态里抄，也不要从用户资料里猜：
                place 目的地或所在地点，origin 出发地，dates 日期，days 天数，people 人数，budget 预算，prefs 偏好或忌口。
                只输出 JSON，skillId 必须是上面列出的 id 之一，reason 用一句中文说明理由。"""
                .formatted(skills, lastSkillId == null ? "无" : lastSkillId,
                        state == null || state.describe() == null ? "无" : state.describe()
                                + (state.skill() == null ? "" : "\n（用的技能：" + state.skill() + "）"));
    }
}
