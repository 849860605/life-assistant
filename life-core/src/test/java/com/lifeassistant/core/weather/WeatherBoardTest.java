package com.lifeassistant.core.weather;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 出行建议按天气数据的规则生成。 */
class WeatherBoardTest {

    @Test
    void tipsFollowTheForecast() {
        List<WeatherProvider.DailyForecast> daily = List.of(
                new WeatherProvider.DailyForecast("2026-11-20", "晴", "晴", 4, 16, "3", 0, "7", "", ""),
                new WeatherProvider.DailyForecast("2026-11-21", "小雨", "小雨", 6, 12, "3", 3, "2", "", ""));

        List<WeatherBoard.Tip> tips = WeatherBoard.tips(null, null, List.of(), daily);

        assertThat(tips).extracting(WeatherBoard.Tip::kind).contains("穿衣", "防雨", "防晒", "交通");
        assertThat(tips.get(0).text()).contains("厚外套").contains("温差 12°C");
        assertThat(tips).filteredOn(t -> t.kind().equals("防雨")).first().extracting(WeatherBoard.Tip::text)
                .asString().contains("明天小雨");
        assertThat(tips).filteredOn(t -> t.kind().equals("防晒")).first().extracting(WeatherBoard.Tip::text)
                .asString().contains("较强");
    }

    @Test
    void verdictKeepsOnlyTheMostActionableThing() {
        WeatherProvider.DailyForecast mild = day("晴", "晴", 20, 26);
        assertThat(WeatherBoard.verdict(null, mild)).isEqualTo("适合出行");
        assertThat(WeatherBoard.verdict(new WeatherProvider.WeatherNow("晴", 26, null, null, null, null, null), mild))
                .isEqualTo("适合出行");

        assertThat(WeatherBoard.verdict(null, day("小雨", "小雨", 18, 22, 3))).isEqualTo("出门带伞");
        assertThat(WeatherBoard.verdict(null, day("晴", "晴", -3, 5))).isEqualTo("注意保暖");
        assertThat(WeatherBoard.verdict(null, day("晴", "晴", 24, 35))).isEqualTo("注意防暑");
        assertThat(WeatherBoard.verdict(null, day("晴", "晴", 12, 24))).isEqualTo("早晚加衣");
        assertThat(WeatherBoard.verdict(null, day("霾", "霾", 10, 18))).isEqualTo("能见度低");
    }

    private static WeatherProvider.DailyForecast day(String textDay, String textNight, int min, int max) {
        return day(textDay, textNight, min, max, 0);
    }

    private static WeatherProvider.DailyForecast day(String textDay, String textNight, int min, int max, double precipMm) {
        return new WeatherProvider.DailyForecast("2026-11-20", textDay, textNight, min, max, "2", precipMm, "3", "07:00", "18:00");
    }
}
