package com.lifeassistant.skill.travel.trip;

import com.lifeassistant.core.place.AmapPlaceService;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 自动补餐挑哪家、以哪里为参照、早餐几点：别推连锁和外地口味，别隔着飞机找参照，西边早餐晚点吃。 */
class MealPickTest {

    private static AmapPlaceService.Place place(String name) {
        return new AmapPlaceService.Place("p", name, null, null, null, 87.6, 43.8, 4.6, 50, null, List.of(), null, null, List.of());
    }

    private static Itinerary.Item item(String id, String start, String type, String name, Double lng, Double lat) {
        return new Itinerary.Item(id, start, null, type, name, null, null, null, null, null, null, lng, lat, null, null);
    }

    @Test
    void chainsAndOtherPlacesFoodAreGeneric() {
        assertThat(TripFood.generic(place("华莱士·全鸡汉堡(卡子湾店)"), "新疆")).isTrue();
        assertThat(TripFood.generic(place("杭州小笼包(碧桂园一期店)"), "新疆")).isTrue();
        assertThat(TripFood.generic(place("唐味央老潼关肉夹馍"), "新疆")).isTrue();
        assertThat(TripFood.generic(place("东来顺饭庄"), "新疆")).isTrue();
        assertThat(TripFood.generic(place("米热大妈破包子"), "新疆")).isFalse();
        // 就在杭州吃杭帮菜不算外地口味
        assertThat(TripFood.generic(place("杭州酒家"), "杭州")).isFalse();
    }

    @Test
    void genericPlacesRankBelowLocalOnes() {
        TripFood.Candidate chain = new TripFood.Candidate(place("肯德基"), 0.2, null, null, false, null);
        TripFood.Candidate local = new TripFood.Candidate(new AmapPlaceService.Place("q", "马氏牛肉面", null, null, null,
                87.6, 43.8, 4.0, 30, null, List.of(), null, null, List.of()), 0.8, null, null, false, null);
        assertThat(TripFood.score(local, "新疆")).isGreaterThan(TripFood.score(chain, "新疆"));
    }

    @Test
    void lunchAfterAFlightDoesNotUseTheHotelLeftBehind() {
        Itinerary.Day day = new Itinerary.Day("2026-12-03", null, List.of(
                item("d4-1", "08:30", "HOTEL", "乌鲁木齐亚朵酒店", 87.6, 43.8),
                item("d4-2", "11:30", "TRANSPORT", "乌鲁木齐天山机场 → 阿勒泰机场", null, null),
                item("d4-3", "15:30", "HOTEL", "布尔津旅游宾馆", null, null)));
        TripFood.Neighbors n = TripFood.neighbors(day, List.of(), TripEditor.Meal.LUNCH);
        assertThat(n.prev()).isNull();
        assertThat(n.next()).isNull();
    }

    @Test
    void breakfastWaitsForSunriseOutWest() {
        List<Itinerary.Item> urumqi = List.of(item("d2-1", "10:00", "SPOT", "天山天池", 88.1, 43.9));
        List<Itinerary.Item> hangzhou = List.of(item("d2-1", "10:00", "SPOT", "西湖", 120.1, 30.2));
        assertThat(TripEditor.lateSunrise(urumqi, List.of(), "2026-12-01")).isTrue();
        assertThat(TripEditor.lateSunrise(hangzhou, List.of(), "2026-12-01")).isFalse();
        LocalTime[] gap = TripEditor.lateBreakfast(new LocalTime[]{LocalTime.of(6, 30), LocalTime.of(10, 0)});
        assertThat(gap[0]).isEqualTo(LocalTime.of(8, 30));
        assertThat(TripEditor.lateBreakfast(new LocalTime[]{LocalTime.of(6, 30), LocalTime.of(9, 0)})).isNull();
    }
}
