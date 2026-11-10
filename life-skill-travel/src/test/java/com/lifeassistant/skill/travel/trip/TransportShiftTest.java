package com.lifeassistant.skill.travel.trip;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 换交通后当天其他安排怎么跟着动：顺延、往前挪、排不下、保留的不动，以及识别交通从哪到哪。 */
class TransportShiftTest {

    private static Itinerary.Item item(String id, String start, String end, String type, String name) {
        return new Itinerary.Item(id, start, end, type, name, null, null, null, null, null);
    }

    private static Itinerary.Item train(String start, String end) {
        return item("t", start, end, "TRANSPORT", "高铁 G000 深圳北 → 洛阳龙门");
    }

    /** 截图里的第一天：08:00 高铁，15:30 到，16:00 入住，19:00 老城夜逛，18:00 晚饭 */
    private static final List<Itinerary.Item> ARRIVAL = List.of(
            train("08:00", "15:30"),
            item("h", "16:00", "16:30", "HOTEL", "仟那酒店"),
            item("f", "18:00", "19:00", "FOOD", "杏花村水席楼"),
            item("s", "19:30", "21:30", "SPOT", "洛邑古城"));

    private static TransportShift.Result apply(List<Itinerary.Item> day, String start, String end, Set<String> fixed) {
        return TransportShift.apply(day, "t", train(start, end), TransportShift.Kind.TRAIN, false,
                i -> fixed.contains(i.id()));
    }

    private static String startOf(TransportShift.Result r, String id) {
        return r.items().stream().filter(i -> i.id().equals(id)).findFirst().map(Itinerary.Item::start).orElse(null);
    }

    @Test
    void earlierTrainLeavesTheRestAlone() {
        TransportShift.Result r = apply(ARRIVAL, "07:00", "14:10", Set.of());
        assertThat(r.moved()).isEmpty();
        assertThat(r.tone()).isEqualTo("ok");
        assertThat(r.summary()).isEqualTo("其他安排不用动");
    }

    @Test
    void laterTrainPushesFollowingItemsKeepingTheGaps() {
        // 17:40 到：出站 30 分钟后 18:10 入住；原来入住后空了 90 分钟，顺延时只留 30 分钟路上时间，晚饭 19:10、夜逛 20:40
        TransportShift.Result r = apply(ARRIVAL, "10:12", "17:40", Set.of());
        assertThat(startOf(r, "h")).isEqualTo("18:10");
        assertThat(startOf(r, "f")).isEqualTo("19:10");
        assertThat(startOf(r, "s")).isEqualTo("20:40");
        assertThat(r.dropped()).isEmpty();
        assertThat(r.tone()).isEqualTo("warn");
        assertThat(r.summary()).isEqualTo("「仟那酒店」挪到 18:10 等 3 项");
    }

    @Test
    void itemsPushedPastTheEveningAreDropped() {
        // 21:30 到：酒店照样入住（22:00），晚饭推出饭点，夜逛推到 23 点以后
        TransportShift.Result r = apply(ARRIVAL, "14:00", "21:30", Set.of());
        assertThat(startOf(r, "h")).isEqualTo("22:00");
        assertThat(r.dropped()).extracting(TransportShift.Dropped::id).containsExactly("f", "s");
        assertThat(r.tone()).isEqualTo("bad");
        assertThat(r.items()).extracting(Itinerary.Item::id).containsExactly("t", "h");
    }

    @Test
    void knownTravelTimeIsKeptWhenPushing() {
        // 高德算的入住到餐厅要 50 分钟：顺延时留 50 分钟，不是 30
        TransportShift.Result r = TransportShift.apply(ARRIVAL, java.util.Map.of("h>f", 50), "t", train("10:12", "17:40"),
                TransportShift.Kind.TRAIN, false, i -> false);
        assertThat(startOf(r, "f")).isEqualTo("19:30");
    }

    @Test
    void fixedItemsNeverMoveButReportAConflict() {
        TransportShift.Result r = apply(ARRIVAL, "10:12", "17:40", Set.of("f"));
        assertThat(startOf(r, "f")).isEqualTo("18:00");
        assertThat(r.conflicts()).extracting(TransportShift.Conflict::id).containsExactly("f");
        assertThat(r.summary()).startsWith("和「杏花村水席楼」时间冲突");
    }

    @Test
    void earlierDepartureOnTheWayHomeMovesTheMorningForward() {
        List<Itinerary.Item> day = List.of(
                item("a", "09:00", "11:00", "SPOT", "龙门石窟"),
                item("b", "11:30", "12:30", "FOOD", "真不同饭店"),
                item("t", "15:00", "21:30", "TRANSPORT", "高铁 G000 洛阳龙门 → 深圳北"));
        // 改坐 13:00 的车：12:00 前要吃完饭，午饭挪到 11:00，石窟提前到 08:30
        TransportShift.Result r = apply(day, "13:00", "19:30", Set.of());
        assertThat(startOf(r, "b")).isEqualTo("11:00");
        assertThat(startOf(r, "a")).isEqualTo("08:30");
        assertThat(r.dropped()).isEmpty();
        // 改坐 11:30 的车：午饭要提前 2 小时、出了饭点，去掉；石窟只要提前半小时（08:30–10:30），保留
        TransportShift.Result noon = apply(day, "11:30", "18:00", Set.of());
        assertThat(noon.dropped()).extracting(TransportShift.Dropped::id).containsExactly("b");
        assertThat(startOf(noon, "a")).isEqualTo("08:30");
        // 改坐 09:00 的车：两项都来不及
        TransportShift.Result early = apply(day, "09:00", "16:00", Set.of());
        assertThat(early.dropped()).extracting(TransportShift.Dropped::id).containsExactlyInAnyOrder("a", "b");
    }

    @Test
    void veryEarlyFirstDepartureIsFlagged() {
        TransportShift.Result r = apply(ARRIVAL, "06:58", "14:10", Set.of());
        assertThat(r.notes()).anyMatch(n -> n.contains("05:58"));
    }

    @Test
    void overnightArrivalDropsTheRestOfTheDay() {
        TransportShift.Result r = TransportShift.apply(ARRIVAL, "t", train("20:00", "23:59"), TransportShift.Kind.TRAIN,
                true, i -> false);
        assertThat(r.dropped()).hasSize(3);
        assertThat(r.notes()).anyMatch(n -> n.contains("过了今天才到"));
    }

    private static TransportSwitch.Option option(String no, boolean transfer, boolean nextDay, int dropped, int price) {
        return new TransportSwitch.Option("FLIGHT", no, null, "12:00", "15:00", null, null, 180, price, null, null, null,
                null, transfer, null, nextDay, dropped > 0 ? "bad" : "ok", "", 0, dropped, 0, false, false);
    }

    @Test
    void recommendsADirectFlightOverARedEyeTransferThatKeepsLunch() {
        List<TransportSwitch.Option> list = TransportSwitch.recommend(List.of(
                option("EU2441", false, false, 1, 1520),
                option("UQ2524-UQ2615", true, true, 0, 3110)));
        assertThat(list).filteredOn(TransportSwitch.Option::recommended).extracting(TransportSwitch.Option::no)
                .containsExactly("EU2441");
    }

    @Test
    void longTrainsArriveTheNextDay() {
        // 10:15 出发跑 28 小时 54 分，到达时间 15:09 看着比出发晚，其实是第二天
        assertThat(TransportSwitch.nextDay("10:15", "15:09", 1734)).isTrue();
        assertThat(TransportSwitch.nextDay("09:20", "17:46", 506)).isFalse();
        assertThat(TransportSwitch.nextDay("19:00", "00:50", null)).isTrue();
    }

    @Test
    void routeUsesTripCitiesNamedInTheStations() {
        Trip trip = new Trip();
        trip.setOrigin("深圳");
        trip.setDestination("洛阳·老城");
        Itinerary itinerary = new Itinerary(List.of(new Itinerary.Day("2026-11-18", "抵达", ARRIVAL)), null);
        assertThat(TransportSwitch.route(trip, itinerary, 0, ARRIVAL.get(0))).containsExactly("深圳", "洛阳");
        // 站名里认不出城市时，第一天第一段按出发城市 → 目的地
        Itinerary.Item vague = item("t", "08:00", "15:30", "TRANSPORT", "高铁 车次待定");
        Itinerary other = new Itinerary(List.of(new Itinerary.Day("2026-11-18", "抵达", List.of(vague))), null);
        assertThat(TransportSwitch.route(trip, other, 0, vague)).containsExactly("深圳", "洛阳");
        assertThat(TransportSwitch.ends("南方航空 CZ3363 广州白云国际机场T2 → 洛阳北郊机场（次日 01:10 到）"))
                .containsExactly("广州白云国际机场T2", "洛阳北郊机场");
    }
}
