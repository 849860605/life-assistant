package com.lifeassistant.skill.travel.today;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 上一件事结束再走会不会晚到：赶得上为空，赶不上给出晚几分钟，跨午夜和不知道结束时间的不算；
 * 以及一件事算不算已经结束、正在进行。
 */
class TodayAgendaLateTest {

    @Test
    void onTimeWhenThereIsEnoughGap() {
        // 11:00 散会，打车 25 分钟，11:30 的拜访赶得上
        assertThat(TodayAgenda.lateBy(LocalTime.of(11, 0), 25, LocalTime.of(11, 30))).isNull();
        // 刚好到也算赶得上
        assertThat(TodayAgenda.lateBy(LocalTime.of(11, 5), 25, LocalTime.of(11, 30))).isNull();
    }

    @Test
    void lateByTheMissingMinutes() {
        // 16:45 开完 1 对 1，晚高峰 45 分钟，17:00 接孩子晚 30 分钟
        assertThat(TodayAgenda.lateBy(LocalTime.of(16, 45), 45, LocalTime.of(17, 0))).isEqualTo(30);
    }

    @Test
    void unknownOrWrappedTimesAreIgnored() {
        assertThat(TodayAgenda.lateBy(null, 30, LocalTime.of(9, 0))).isNull();
        // 23:50 结束、路上 30 分钟绕到 00:20，和第二天早上的事不比
        assertThat(TodayAgenda.lateBy(LocalTime.of(23, 50), 30, LocalTime.of(8, 0))).isNull();
    }

    @Test
    void finishedMeansTheEndTimeHasPassed() {
        LocalTime flightStart = LocalTime.of(17, 10);
        LocalTime flightEnd = LocalTime.of(19, 25);
        // 17:30 还在飞机上：开始了、没结束
        assertThat(TodayAgenda.started(flightStart, LocalTime.of(17, 30))).isTrue();
        assertThat(TodayAgenda.ended(flightStart, flightEnd, LocalTime.of(17, 30))).isFalse();
        // 19:25 落地算结束
        assertThat(TodayAgenda.ended(flightStart, flightEnd, LocalTime.of(19, 25))).isTrue();
        // 没写结束时间的，开始了就算过去
        assertThat(TodayAgenda.ended(LocalTime.of(9, 0), null, LocalTime.of(9, 1))).isTrue();
        assertThat(TodayAgenda.started(LocalTime.of(9, 0), LocalTime.of(8, 59))).isFalse();
    }

    @Test
    void overnightItemsDoNotFinishToday() {
        // 23:20 起飞、次日 01:10 到：当天 23:50 还没结束
        assertThat(TodayAgenda.ended(LocalTime.of(23, 20), LocalTime.of(1, 10), LocalTime.of(23, 50))).isFalse();
    }
}
