package com.lifeassistant.skill.travel.today;

import com.lifeassistant.core.notify.Notice;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;

import static com.lifeassistant.skill.travel.today.DayReminders.Push.EARLIER;
import static com.lifeassistant.skill.travel.today.DayReminders.Push.FIRST;
import static com.lifeassistant.skill.travel.today.DayReminders.Push.NONE;
import static org.assertj.core.api.Assertions.assertThat;

/** 出门提醒什么时候推、推几次，以及推送的字怎么写。 */
class DayRemindersTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 25);

    private static LocalTime t(String hhmm) {
        return LocalTime.parse(hhmm);
    }

    @Test
    void pushesOnceWithinTheLeadTime() {
        // 15:20 出门，提前 10 分钟：15:09 不推，15:10 推
        assertThat(DayReminders.decide(t("15:09"), t("15:20"), 10, null)).isEqualTo(NONE);
        assertThat(DayReminders.decide(t("15:10"), t("15:20"), 10, null)).isEqualTo(FIRST);
        // 已经过了出门时间（事情还没开始）也推
        assertThat(DayReminders.decide(t("15:30"), t("15:20"), 10, null)).isEqualTo(FIRST);
        // 推过了、时间没怎么变，不再推
        assertThat(DayReminders.decide(t("15:12"), t("15:15"), 10, t("15:20"))).isEqualTo(NONE);
    }

    @Test
    void pushesAgainWhenLeaveMovesEarlier() {
        // 路上变堵：从 15:20 提前到 15:05，马上再推
        assertThat(DayReminders.decide(t("15:11"), t("15:05"), 10, t("15:20"))).isEqualTo(EARLIER);
    }

    @Test
    void laterLeaveWaitsForTheNewTime() {
        // 前一件改晚了，出门改到 16:00：按新时间到点再推
        assertThat(DayReminders.decide(t("15:12"), t("16:00"), 10, t("15:20"))).isEqualTo(NONE);
        assertThat(DayReminders.decide(t("15:50"), t("16:00"), 10, t("15:20"))).isEqualTo(FIRST);
    }

    @Test
    void noticeSaysWhenWhereAndHowLong() {
        TodayAgenda.Entry e = new TodayAgenda.Entry("EVENT", "7", "16:00", "17:00", "拿报告", "华西医院", null, null,
                104.0, 30.6, 25, 40, "家", "DRIVE", "15:25", false, null, null, false);
        Notice n = DayReminders.leaveNotice(e, DAY, t("15:15"), null);
        assertThat(n.title()).isEqualTo("15:25 出门去华西医院");
        assertThat(n.body()).contains("16:00 拿报告 · 华西医院").contains("从家过去，车程约 25 分钟，打车约 ¥40");
        assertThat(n.level()).isEqualTo("timeSensitive");
        assertThat(n.url()).isEqualTo("/pages/schedule/schedule?date=2026-11-25&event=7");

        assertThat(DayReminders.leaveNotice(e, DAY, t("15:26"), null).title()).isEqualTo("该出门了，去华西医院");
        assertThat(DayReminders.leaveNotice(e, DAY, t("15:10"), "15:40").title()).isEqualTo("出门时间提前到 15:25（原来 15:40）");
    }

    @Test
    void lateNoticeSaysHowLate() {
        TodayAgenda.Entry e = new TodayAgenda.Entry("EVENT", "8", "17:00", null, "接孩子", "实验小学", null, null,
                104.0, 30.6, 45, 60, "公司", "DRIVE", "16:45", false, null, 30, false);
        assertThat(DayReminders.leaveNotice(e, DAY, t("16:35"), null).body()).contains("会晚到约 30 分钟");
    }
}
