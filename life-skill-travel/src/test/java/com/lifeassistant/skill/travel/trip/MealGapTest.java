package com.lifeassistant.skill.travel.trip;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static com.lifeassistant.skill.travel.trip.TripEditor.Meal.BREAKFAST;
import static com.lifeassistant.skill.travel.trip.TripEditor.Meal.DINNER;
import static com.lifeassistant.skill.travel.trip.TripEditor.Meal.LUNCH;
import static org.assertj.core.api.Assertions.assertThat;

/** 自动补三餐：哪一天补哪几顿、补在哪个空档。 */
class MealGapTest {

    private static Itinerary.Item item(String start, String end, String type, String name) {
        return new Itinerary.Item(start, start, end, type, name, null, null, null, null, null);
    }

    @Test
    void arrivalDaySkipsBreakfastAndStartsAfterLanding() {
        List<Itinerary.Item> day = List.of(
                item("10:00", "12:30", "TRANSPORT", "东航 MU5402 双流T2 → 萧山T3"),
                item("15:00", "17:30", "SPOT", "西湖"));
        assertThat(TripEditor.mealGap(day, BREAKFAST, false)).isNull();
        // 12:30 落地，13:00 以后才吃午饭
        assertThat(TripEditor.mealGap(day, LUNCH, false)[0]).isEqualTo(LocalTime.of(13, 0));
        assertThat(TripEditor.mealGap(day, DINNER, false)[0]).isEqualTo(LocalTime.of(17, 30));
    }

    @Test
    void departureDayStopsTwoHoursBeforeTheFlight() {
        List<Itinerary.Item> day = List.of(
                item("09:00", "11:00", "SPOT", "灵隐寺"),
                item("15:00", "17:00", "TRANSPORT", "东航 MU5403 萧山T3 → 双流T2"));
        assertThat(TripEditor.mealGap(day, BREAKFAST, true)).isNotNull();
        LocalTime[] lunch = TripEditor.mealGap(day, LUNCH, true);
        assertThat(lunch[0]).isEqualTo(LocalTime.of(11, 0));
        assertThat(lunch[1]).isEqualTo(LocalTime.of(13, 0));
        assertThat(TripEditor.mealGap(day, DINNER, true)).isNull();
    }

    @Test
    void keepsExistingMealsAndSkipsWhenTheWholeWindowIsBusy() {
        List<Itinerary.Item> day = List.of(
                item("08:00", "16:30", "SPOT", "黄山风景区"),
                item("18:30", "19:30", "FOOD", "老街臭鳜鱼"));
        assertThat(TripEditor.mealGap(day, LUNCH, true)).isNull();
        assertThat(TripEditor.mealGap(day, DINNER, true)).isNull();
    }

    @Test
    void lunchLandsNearNoonInsideTheGap() {
        LocalTime[] time = TripEditor.mealTime(new LocalTime[]{LocalTime.of(11, 0), LocalTime.of(14, 30)}, LUNCH);
        assertThat(time).containsExactly(LocalTime.of(12, 0), LocalTime.of(13, 0));
    }
}
