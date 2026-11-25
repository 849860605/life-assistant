package com.lifeassistant.core.schedule;

import com.lifeassistant.common.auth.UserCtx;
import com.lifeassistant.core.auth.ToolContexts;
import com.lifeassistant.core.card.CardHub;
import com.lifeassistant.core.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 日程工具，日程技能和出游技能（行程写进日程）共用。 */
@Component
@RequiredArgsConstructor
public class ScheduleTools {

    private static final DateTimeFormatter INPUT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private final ScheduleService scheduleService;
    private final UserService userService;
    private final ObjectProvider<TripOwnership> tripOwnership;
    private final CardHub cards;

    /**
     * 时间按用户时区解析；end 为空或空白视为未知。带 tripId 的记为出游日程并关联行程，删行程时一起删。
     * tripId 不是当前用户的行程（或没装出游模块）时当没填，按普通日程建。
     * 建好后发一张卡片给用户核对（时间、地点、路上多久、和别的事撞没撞），卡片上能撤销；撞了的事也告诉模型。
     */
    @Tool(description = "新建一条日程，可以顺便设置提前多少分钟推送提醒到用户手机。行程相关的提醒要带上 tripId。")
    public Map<String, Object> createEvent(
            @ToolParam(description = "标题，例如：爬泰山、和老王吃饭") String title,
            @ToolParam(description = "开始时间，格式 yyyy-MM-dd HH:mm，用户所在时区") String start,
            @ToolParam(description = "结束时间，格式 yyyy-MM-dd HH:mm，不知道就不填", required = false) String end,
            @ToolParam(description = "地点", required = false) String location,
            @ToolParam(description = "提前多少分钟提醒；不需要提醒就不填", required = false) Integer remindMinutesBefore,
            @ToolParam(description = "关联的行程 id（saveTripPlan 返回的 tripId）；和行程无关就不填", required = false) Long tripId,
            ToolContext toolContext) {
        UserCtx ctx = ToolContexts.user(toolContext);
        ZoneId zone = userService.zoneOf(ctx.userId());
        if (tripId != null) {
            TripOwnership owner = tripOwnership.getIfAvailable();
            if (owner == null || !owner.owns(ctx, tripId)) {
                tripId = null;
            }
        }
        ScheduleEvent event = scheduleService.createEvent(ctx, new ScheduleService.NewEvent(
                title, parse(start, zone), end == null || end.isBlank() ? null : parse(end, zone),
                location, null, tripId == null ? "AI" : "TRAVEL", tripId == null ? null : tripId.toString(),
                remindMinutesBefore));
        String remind = remindMinutesBefore == null || remindMinutesBefore < 0 ? "不提醒" : "提前 " + remindMinutesBefore + " 分钟";
        List<Map<String, Object>> clashes = clashes(ctx, event, zone);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("eventId", event.getId());
        out.put("title", event.getTitle());
        out.put("start", start);
        out.put("remind", remind);
        if (!clashes.isEmpty()) {
            out.put("clashes", clashes);
        }
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("eventId", event.getId());
        card.put("title", event.getTitle());
        card.put("date", event.getStartAt().atZoneSameInstant(zone).toLocalDate().toString());
        card.put("start", event.getStartAt().atZoneSameInstant(zone).format(HM));
        card.put("end", event.getEndAt() == null ? null : event.getEndAt().atZoneSameInstant(zone).format(HM));
        card.put("location", event.getLocation());
        card.put("remind", remind);
        card.put("clashes", clashes);
        if (cards.emit("event_added", card, "已新建日程：" + start + " " + event.getTitle())) {
            out.put("card", "已经用卡片给用户看了时间、地点、路上多久，卡片上能撤销。回答里一句话复述就好；"
                    + (clashes.isEmpty() ? "" : "和 clashes 里的事时间撞了，要提醒用户、问要不要调整；"));
        }
        return out;
    }

    /** 同一天里和这件事时间重叠的其他日程（没写结束时间的按一小时算），全天的不算。 */
    private List<Map<String, Object>> clashes(UserCtx ctx, ScheduleEvent event, ZoneId zone) {
        LocalDate day = event.getStartAt().atZoneSameInstant(zone).toLocalDate();
        OffsetDateTime start = event.getStartAt();
        OffsetDateTime end = event.getEndAt() == null ? start.plusHours(1) : event.getEndAt();
        List<Map<String, Object>> out = new ArrayList<>();
        for (ScheduleEvent e : scheduleService.list(ctx, day.atStartOfDay(zone).toOffsetDateTime(),
                day.plusDays(1).atStartOfDay(zone).toOffsetDateTime())) {
            if (e.getId().equals(event.getId()) || Boolean.TRUE.equals(e.getAllDay())) {
                continue;
            }
            OffsetDateTime otherEnd = e.getEndAt() == null ? e.getStartAt().plusHours(1) : e.getEndAt();
            if (e.getStartAt().isBefore(end) && start.isBefore(otherEnd)) {
                out.add(Map.of("title", e.getTitle(), "time", e.getStartAt().atZoneSameInstant(zone).format(HM)
                        + (e.getEndAt() == null ? "" : "–" + e.getEndAt().atZoneSameInstant(zone).format(HM))));
            }
        }
        return out;
    }

    /** 两端日期都包含，按用户时区换算成 [fromDate 0 点, toDate 次日 0 点)。 */
    @Tool(description = "查询某个日期范围内的日程。")
    public List<Map<String, Object>> listEvents(
            @ToolParam(description = "开始日期 yyyy-MM-dd（包含）") String fromDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd（包含）") String toDate,
            ToolContext toolContext) {
        UserCtx ctx = ToolContexts.user(toolContext);
        ZoneId zone = userService.zoneOf(ctx.userId());
        OffsetDateTime from = LocalDate.parse(fromDate).atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime to = LocalDate.parse(toDate).plusDays(1).atStartOfDay(zone).toOffsetDateTime();
        return scheduleService.list(ctx, from, to).stream()
                .map(e -> Map.<String, Object>of(
                        "eventId", e.getId(),
                        "title", e.getTitle(),
                        "start", e.getStartAt().atZoneSameInstant(zone).format(INPUT),
                        "location", e.getLocation() == null ? "" : e.getLocation()))
                .toList();
    }

    /** 只能删当前用户的日程；"先确认"只靠工具说明约束模型，代码层面没有拦截。 */
    @Tool(description = "删除一条日程。删除前先向用户确认是哪一条。")
    public String deleteEvent(@ToolParam(description = "日程 id") long eventId, ToolContext toolContext) {
        scheduleService.delete(ToolContexts.user(toolContext), eventId);
        return "已删除";
    }

    /** 把 yyyy-MM-dd HH:mm 按给定时区解析成带偏移的时间。 */
    private static OffsetDateTime parse(String text, ZoneId zone) {
        return LocalDateTime.parse(text.trim(), INPUT).atZone(zone).toOffsetDateTime();
    }
}
