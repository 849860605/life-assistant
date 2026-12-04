package com.lifeassistant.skill.travel.flight.watch;

import com.lifeassistant.core.notify.Notice;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 盯价汇总推送的文案：涨跌箭头、历史最低、到目标价、没查到价；深夜时段的判断。 */
class FlightWatchSummaryTest {

    private static FlightWatch watch(String origin, String dest, Integer last, Integer prev, Integer lowest, Integer target) {
        FlightWatch w = new FlightWatch();
        w.setOrigin(origin);
        w.setDestination(dest);
        w.setDepDate(LocalDate.of(2026, 12, 20));
        w.setCabin("ECONOMY");
        w.setLastPrice(last);
        w.setPrevPrice(prev);
        w.setLowestPrice(lowest);
        w.setTargetPrice(target);
        w.setLastPlatform("飞猪");
        return w;
    }

    @Test
    void lineShowsChangeLowestAndTarget() {
        assertThat(FlightWatchService.line(watch("深圳", "东京", 1627, 1747, 1580, null)))
                .isEqualTo("深圳→东京 12-20 ¥1627 飞猪 ↓120 · 最低¥1580");
        assertThat(FlightWatchService.line(watch("深圳", "东京", 1627, 1500, 1627, 1700)))
                .isEqualTo("深圳→东京 12-20 ¥1627 飞猪 ↑127 ✓到目标价");
        assertThat(FlightWatchService.line(watch("深圳", "曼谷", 698, 750, 698, null)))
                .isEqualTo("深圳→曼谷 12-20 ¥698 飞猪 ↓52 · 新低");
        assertThat(FlightWatchService.line(watch("深圳", "曼谷", 698, 698, 650, null)))
                .isEqualTo("深圳→曼谷 12-20 ¥698 飞猪 持平 · 最低¥650");
        // 第一次查到，没有上次可比
        assertThat(FlightWatchService.line(watch("深圳", "曼谷", 698, null, 698, null)))
                .isEqualTo("深圳→曼谷 12-20 ¥698 飞猪");
        FlightWatch none = watch("深圳", "纽约", null, null, null, null);
        none.setLastError("没查到航班");
        assertThat(FlightWatchService.line(none)).isEqualTo("深圳→纽约 12-20 没查到航班");
    }

    @Test
    void lineWithNearbyOriginsShowsWhereTheCheapestIsFrom() {
        FlightWatch w = watch("深圳", "巴厘岛", 2747, 2900, 2747, null);
        w.setExtraOrigins("香港,广州");
        w.setDirectOnly(true);
        w.setLastOrigin("广州");
        w.setOriginPrices("{\"深圳\":null,\"香港\":null,\"广州\":2747}");
        assertThat(FlightWatchService.line(w)).isEqualTo("深圳/香港/广州→巴厘岛 12-20 直飞 ¥2747 广州出发 飞猪 ↓153 · 新低 | 深圳无 香港无");
        assertThat(w.origins()).containsExactly("深圳", "香港", "广州");
        // 一个出发地都没直飞
        FlightWatch none = watch("深圳", "巴厘岛", null, null, null, null);
        none.setDirectOnly(true);
        none.setLastError("没有直飞");
        assertThat(FlightWatchService.line(none)).isEqualTo("深圳→巴厘岛 12-20 直飞 没有直飞");
    }

    @Test
    void summaryListsFlightsDirectFirst() {
        FlightWatch w = watch("深圳", "巴厘岛", 1622, null, 1622, null);
        w.setExtraOrigins("香港,广州");
        w.setLastOrigin("广州");
        w.setTopFlights("""
                [{"origin":"广州","flightNo":"8B968","airline":"翎亚航空","dep":"02:05","arr":"07:20","nextDay":false,"minutes":315,"transfer":false,"via":null,"price":2747,"platform":"飞猪","url":null},
                 {"origin":"广州","flightNo":"VJ5009/TR537/TR282","airline":"越捷航空","dep":"02:30","arr":"19:00","nextDay":false,"minutes":990,"transfer":true,"via":"胡志明市","price":1622,"platform":"飞猪","url":null},
                 {"origin":"深圳","flightNo":"CZ8055/QZ804","airline":"南航","dep":"19:30","arr":"12:15","nextDay":true,"minutes":1005,"transfer":true,"via":"雅加达","price":2206,"platform":"携程","url":null}]
                """);
        Notice n = FlightWatchService.summary(List.of(w), LocalTime.of(9, 7));
        assertThat(n.body()).isEqualTo("""
                深圳/香港/广州→巴厘岛 12-20 ¥1622 广州出发 飞猪
                  直飞 广州 8B968 翎亚航空 02:05→07:20 5h15m ¥2747
                  经胡志明市 广州 VJ5009/TR537/TR282 越捷航空 02:30→19:00 16h30m ¥1622
                  经雅加达 深圳 CZ8055/QZ804 南航 19:30→12:15+1 16h45m ¥2206""");
        // 单出发地不写城市
        FlightWatchService.Pick p = new FlightWatchService.Pick("深圳", "ZH651", "深航", "12:40", "18:00", false, 320, false, null, 1627, "飞猪", null);
        assertThat(p.line(false)).isEqualTo("直飞 ZH651 深航 12:40→18:00 5h20m ¥1627");
    }

    @Test
    void summaryIsOneNoticeWithOneLinePerRoute() {
        Notice n = FlightWatchService.summary(List.of(watch("深圳", "东京", 1627, 1747, 1580, null),
                watch("深圳", "曼谷", 698, 698, 650, null)), LocalTime.of(14, 7));
        assertThat(n.title()).isEqualTo("机票盯价 14:07 · 2 条航线");
        assertThat(n.body()).isEqualTo("深圳→东京 12-20 ¥1627 飞猪 ↓120 · 最低¥1580\n深圳→曼谷 12-20 ¥698 飞猪 持平 · 最低¥650");
        assertThat(n.level()).isEqualTo("timeSensitive");
        assertThat(n.url()).isEqualTo(FlightWatchService.PAGE_URL);
        Notice flat = FlightWatchService.summary(List.of(watch("深圳", "曼谷", 698, 698, 650, null)), LocalTime.of(9, 0));
        assertThat(flat.level()).isEqualTo("active");
    }

    @Test
    void quietHoursAreLateNight() {
        assertThat(FlightWatchService.quiet(LocalTime.of(23, 0))).isTrue();
        assertThat(FlightWatchService.quiet(LocalTime.of(2, 30))).isTrue();
        assertThat(FlightWatchService.quiet(LocalTime.of(6, 59))).isTrue();
        assertThat(FlightWatchService.quiet(LocalTime.of(7, 0))).isFalse();
        assertThat(FlightWatchService.quiet(LocalTime.of(22, 59))).isFalse();
    }
}
