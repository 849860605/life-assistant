package com.lifeassistant.skill.travel.today;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lifeassistant.common.auth.UserCtx;
import com.lifeassistant.common.error.BizException;
import com.lifeassistant.common.error.ErrorCode;
import com.lifeassistant.core.brief.BriefService;
import com.lifeassistant.core.notify.AppLinks;
import com.lifeassistant.core.notify.Notice;
import com.lifeassistant.core.notify.NotificationService;
import com.lifeassistant.core.schedule.ScheduleService;
import com.lifeassistant.core.user.UserService;
import com.lifeassistant.core.weather.WeatherBoard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 围绕一天的两种推送：快出门时推"几点出门去哪、路上多久"（出门时间又变了再推一次），前一晚推明天的安排。
 * 出门时间、路上多久都来自 TodayAgenda，和"今天"页看到的一致。
 * 出门提醒只管日程；旅行里各站的时间是规划时估的（有的段把游玩时间也算进路上），按它推容易在玩的时候催人走，先不推。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DayReminders {

    static final int DEFAULT_LEAD = 10;
    static final String DEFAULT_EVENING = "21:00";
    /** 出门提醒能选提前几分钟 */
    static final Set<Integer> LEADS = Set.of(0, 5, 10, 15, 20, 30);
    /** 推过之后，出门时间提前了这么多分钟以上才再推一次 */
    static final int CHANGE_MINUTES = 10;
    /** 接下来这么多分钟内有带地点的日程，才去算路程（省高德调用） */
    private static final int LOOK_AHEAD_MINUTES = 180;
    /** 前一晚推明天最多列几件 */
    private static final int MAX_EVENING_ITEMS = 6;
    private static final Pattern HHMM = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    private static final String[] WEEK = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    private final DayReminderSettingMapper settingMapper;
    private final LeaveNoticeMapper noticeMapper;
    private final TodayAgenda agenda;
    private final ScheduleService scheduleService;
    private final BriefService briefService;
    private final NotificationService notificationService;
    private final UserService userService;
    private final WeatherBoard weather;
    private final com.lifeassistant.skill.travel.trip.TripService tripService;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    /** 出发前一晚的推送里最多带几条出行须知 */
    static final int MAX_TIP_LINES = 4;

    /** 给页面看的设置；hasChannel 表示填没填推送渠道。 */
    public record Settings(boolean leaveEnabled, int leaveLead, boolean eveningEnabled, String eveningTime,
                           boolean hasChannel) {
    }

    public Settings settings(long userId) {
        DayReminderSetting s = setting(userId);
        return new Settings(s.getLeaveEnabled(), s.getLeaveLead(), s.getEveningEnabled(), s.getEveningTime(),
                notificationService.hasChannel(userId));
    }

    /** 改设置：提前量只能是 LEADS 里的，推送时间要是 HH:mm。 */
    public Settings update(long userId, boolean leaveEnabled, Integer leaveLead, boolean eveningEnabled, String eveningTime) {
        int lead = leaveLead == null ? DEFAULT_LEAD : leaveLead;
        if (!LEADS.contains(lead)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "出门提醒只能提前 0、5、10、15、20 或 30 分钟");
        }
        String time = StringUtils.hasText(eveningTime) ? eveningTime.trim() : DEFAULT_EVENING;
        if (!HHMM.matcher(time).matches()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "推送时间要写成 21:00 这样");
        }
        DayReminderSetting row = settingMapper.selectById(userId);
        boolean exists = row != null;
        if (!exists) {
            row = new DayReminderSetting();
            row.setUserId(userId);
        }
        row.setLeaveEnabled(leaveEnabled);
        row.setLeaveLead(lead);
        row.setEveningEnabled(eveningEnabled);
        row.setEveningTime(time);
        row.setUpdatedAt(OffsetDateTime.now());
        if (exists) {
            settingMapper.updateById(row);
        } else {
            settingMapper.insert(row);
        }
        return settings(userId);
    }

    // ---------- 出门提醒 ----------

    /** 这次该怎么推：不推、第一次推、出门时间提前了再推。 */
    enum Push { NONE, FIRST, EARLIER }

    /**
     * 到 now 该不该推：没推过（或出门时间往后推了 CHANGE_MINUTES 以上，按新时间重新算）的，离出门不到 lead 分钟就推；
     * 推过的，出门时间提前了 CHANGE_MINUTES 以上马上再推。sent 是上次推送时说的出门时间，没推过为空。
     */
    static Push decide(LocalTime now, LocalTime leave, int lead, LocalTime sent) {
        if (sent != null) {
            long moved = ChronoUnit.MINUTES.between(sent, leave);
            if (moved <= -CHANGE_MINUTES) {
                return Push.EARLIER;
            }
            if (moved < CHANGE_MINUTES) {
                return Push.NONE;
            }
        }
        return ChronoUnit.MINUTES.between(now, leave) <= lead ? Push.FIRST : Push.NONE;
    }

    /** 看一个用户今天接下来的日程，到点推出门提醒；没开、接下来几小时没有带地点的日程就什么都不查。 */
    public void checkLeave(long userId) {
        DayReminderSetting setting = setting(userId);
        if (!Boolean.TRUE.equals(setting.getLeaveEnabled())) {
            return;
        }
        UserCtx ctx = UserCtx.of(userId);
        ZoneId zone = userService.zoneOf(userId);
        ZonedDateTime now = ZonedDateTime.now(zone);
        if (!somethingAhead(ctx, now)) {
            return;
        }
        LocalDate today = now.toLocalDate();
        TodayAgenda.Agenda day = agenda.day(ctx, city(userId), null);
        for (TodayAgenda.Entry e : day.entries()) {
            if (!"EVENT".equals(e.kind()) || e.past() || e.ongoing() || e.leaveAt() == null || "全天".equals(e.time())) {
                continue;
            }
            String key = "EVENT:" + e.id();
            LeaveNotice sent = noticeMapper.selectOne(new LambdaQueryWrapper<LeaveNotice>()
                    .eq(LeaveNotice::getUserId, userId).eq(LeaveNotice::getDay, today).eq(LeaveNotice::getEntryKey, key));
            LocalTime leave = LocalTime.parse(e.leaveAt());
            Push push = decide(now.toLocalTime(), leave, setting.getLeaveLead(),
                    sent == null ? null : LocalTime.parse(sent.getLeaveAt()));
            if (push == Push.NONE) {
                continue;
            }
            // 先记下再推：推送失败也不每两分钟重试刷屏
            if (sent == null) {
                sent = new LeaveNotice();
                sent.setUserId(userId);
                sent.setDay(today);
                sent.setEntryKey(key);
            }
            String before = sent.getLeaveAt();
            sent.setLeaveAt(e.leaveAt());
            sent.setSentAt(OffsetDateTime.now());
            if (sent.getId() == null) {
                noticeMapper.insert(sent);
            } else {
                noticeMapper.updateById(sent);
            }
            notificationService.send(userId, leaveNotice(e, today, now.toLocalTime(), push == Push.EARLIER ? before : null), null);
        }
    }

    /** 出门提醒的内容，点开是那天的这条日程；earlierThan 不为空表示出门时间提前了，标题说清从几点提前到几点。 */
    static Notice leaveNotice(TodayAgenda.Entry e, LocalDate day, LocalTime now, String earlierThan) {
        String dest = StringUtils.hasText(e.place()) ? e.place() : e.title();
        String title;
        if (earlierThan != null) {
            title = "出门时间提前到 " + e.leaveAt() + "（原来 " + earlierThan + "）";
        } else if (now.isBefore(LocalTime.parse(e.leaveAt()))) {
            title = e.leaveAt() + " 出门去" + dest;
        } else {
            title = "该出门了，去" + dest;
        }
        List<String> lines = new ArrayList<>();
        lines.add(e.time() + " " + e.title() + (StringUtils.hasText(e.place()) && !e.place().equals(e.title()) ? " · " + e.place() : ""));
        String how = "WALK".equals(e.mode()) ? "步行" : "TRANSIT".equals(e.mode()) ? "公交地铁" : "车程";
        lines.add((e.from() == null ? "" : "从" + e.from() + "过去，") + how + "约 " + e.minutes() + " 分钟"
                + (e.taxi() == null ? "" : "，打车约 ¥" + e.taxi()));
        if (e.late() != null) {
            lines.add("上一件事结束马上走也会晚到约 " + e.late() + " 分钟，可以跟星络说一声帮你调");
        }
        return new Notice(title, String.join("\n", lines), "出门提醒", AppLinks.schedule(day, Long.valueOf(e.id())), "timeSensitive");
    }

    /** 接下来几小时里有没有带地点的日程。只查数据库，不调高德。 */
    private boolean somethingAhead(UserCtx ctx, ZonedDateTime now) {
        return scheduleService.list(ctx, now.toOffsetDateTime(), now.plusMinutes(LOOK_AHEAD_MINUTES).toOffsetDateTime())
                .stream().anyMatch(e -> !Boolean.TRUE.equals(e.getAllDay()) && StringUtils.hasText(e.getLocation()));
    }

    // ---------- 前一晚推明天 ----------

    /** 到了设定时间、今天还没推过就推明天的安排；停机错过的两小时内补推。明天没安排不推。 */
    public void checkEvening(long userId) {
        DayReminderSetting setting = setting(userId);
        if (!Boolean.TRUE.equals(setting.getEveningEnabled())) {
            return;
        }
        ZonedDateTime now = ZonedDateTime.now(userService.zoneOf(userId));
        LocalDate today = now.toLocalDate();
        long late = ChronoUnit.MINUTES.between(LocalTime.parse(setting.getEveningTime()), now.toLocalTime());
        if (today.equals(setting.getEveningLastSentOn()) || late < 0 || late > 120) {
            return;
        }
        markEveningSent(userId, today);
        Notice notice = tomorrow(userId);
        if (notice != null) {
            notificationService.send(userId, notice, null);
        }
    }

    /** 立即推一条明天的安排试试；明天没安排也推一句。 */
    public Notice pushTomorrow(long userId) {
        Notice notice = tomorrow(userId);
        if (notice == null) {
            ZonedDateTime now = ZonedDateTime.now(userService.zoneOf(userId));
            LocalDate date = now.toLocalDate().plusDays(1);
            notice = new Notice(dayTitle(date) + " · 没有安排", "明天没有日程，好好休息",
                    "明天", AppLinks.schedule(date, null), "active");
        }
        notificationService.send(userId, notice, null);
        return notice;
    }

    /** 明天的安排写成一条推送：几点出门、有哪些事、哪里来不及、要不要带伞；明天没安排返回空。 */
    Notice tomorrow(long userId) {
        ZoneId zone = userService.zoneOf(userId);
        LocalDate date = LocalDate.now(zone).plusDays(1);
        String city = city(userId);
        TodayAgenda.Agenda day = agenda.day(UserCtx.of(userId), city, date);
        if (day.entries().isEmpty()) {
            return null;
        }
        List<String> lines = new ArrayList<>();
        // 第一件有时间的事算得出几点出门才说；第一件算不出（比如旅行当天的第一站）就不说，免得说的出门时间比第一件还晚
        day.entries().stream().filter(e -> !"全天".equals(e.time())).findFirst().filter(e -> e.leaveAt() != null).ifPresent(e ->
                lines.add(e.leaveAt() + " 出门" + (e.from() == null ? "" : "（从" + e.from() + "出发，路上约 " + e.minutes() + " 分钟）")
                        + "，赶 " + e.time() + " 的" + e.title()));
        day.entries().stream().limit(MAX_EVENING_ITEMS).forEach(e -> lines.add(e.time() + " " + e.title()
                + (StringUtils.hasText(e.place()) && !e.place().equals(e.title()) ? " · " + e.place() : "")));
        if (day.entries().size() > MAX_EVENING_ITEMS) {
            lines.add("还有 " + (day.entries().size() - MAX_EVENING_ITEMS) + " 件，去「今天」页看");
        }
        day.entries().stream().filter(e -> e.late() != null).forEach(e ->
                lines.add("来不及：" + e.time() + " 的" + e.title() + "，上一件结束再走会晚到约 " + e.late() + " 分钟"));
        if (day.trip() == null && city != null) {
            rain(city, date).ifPresent(lines::add);
        }
        // 明天是某个行程的第一天：把出行须知的前几条带上（饮水、蚊虫、签证这些出发前要准备的）
        if (day.trip() != null && day.trip().dayNo() == 1) {
            List<String> tips = tipLines(tripTips(userId, day.trip().id()), MAX_TIP_LINES);
            if (!tips.isEmpty()) {
                lines.add("出发前看一眼：");
                lines.addAll(tips);
            }
        }
        return new Notice(dayTitle(date) + " · " + day.entries().size() + " 件事", String.join("\n", lines), "明天",
                AppLinks.schedule(date, null), "active");
    }

    /** 行程当前版本的出行须知，没有或读不出返回 null。 */
    private String tripTips(long userId, long tripId) {
        try {
            String json = tripService.get(UserCtx.of(userId), tripId, null).version().getItinerary();
            return json == null ? null : objectMapper.readTree(json).path("tips").asText(null);
        } catch (Exception e) {
            log.warn("推明天安排时读行程 {} 的须知失败：{}", tripId, e.getMessage());
            return null;
        }
    }

    /** 出行须知里"标题：内容"的行，去掉列表符号和加粗，最多取 max 条；没有这种格式的行就不带。 */
    static List<String> tipLines(String tips, int max) {
        if (tips == null || tips.isBlank()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String raw : tips.split("\n+")) {
            String line = raw.replaceFirst("^\\s*(?:[-*•]|\\d+[.、])\\s*", "").replace("**", "").trim();
            if (line.matches("^[^：:]{2,12}[：:].+$")) {
                out.add(line);
                if (out.size() >= max) {
                    break;
                }
            }
        }
        return out;
    }

    /** 明天要下雨就提醒带伞；查不到天气不提。 */
    private Optional<String> rain(String city, LocalDate date) {
        try {
            return weather.daily(city, false).stream().filter(d -> date.toString().equals(d.date())).findFirst()
                    .filter(d -> WeatherBoard.wet(d.textDay()) || WeatherBoard.wet(d.textNight()))
                    .map(d -> "明天" + city + d.textDay() + " " + d.tempMin() + "–" + d.tempMax() + "°，出门带伞");
        } catch (RuntimeException e) {
            log.warn("推明天安排时查 {} 天气失败：{}", city, e.getMessage());
            return Optional.empty();
        }
    }

    private static String dayTitle(LocalDate d) {
        return "明天 " + d.getMonthValue() + "月" + d.getDayOfMonth() + "日 " + WEEK[d.getDayOfWeek().getValue() - 1];
    }

    // ---------- 设置读写 ----------

    /** 找日程地点用的城市：每日简报里设的城市，没设用记忆里的常住城市。 */
    private String city(long userId) {
        BriefService.Settings brief = briefService.settings(userId);
        return brief.city() != null ? brief.city() : brief.suggestedCity();
    }

    /** 读设置，没有记录时用默认值（都开、提前 10 分钟、21:00）。 */
    DayReminderSetting setting(long userId) {
        DayReminderSetting row = settingMapper.selectById(userId);
        if (row == null) {
            row = new DayReminderSetting();
            row.setUserId(userId);
            row.setLeaveEnabled(true);
            row.setLeaveLead(DEFAULT_LEAD);
            row.setEveningEnabled(true);
            row.setEveningTime(DEFAULT_EVENING);
        }
        return row;
    }

    private void markEveningSent(long userId, LocalDate day) {
        DayReminderSetting row = settingMapper.selectById(userId);
        if (row == null) {
            row = setting(userId);
            row.setEveningLastSentOn(day);
            settingMapper.insert(row);
        } else {
            row.setEveningLastSentOn(day);
            settingMapper.updateById(row);
        }
    }
}
