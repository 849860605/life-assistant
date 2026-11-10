package com.lifeassistant.skill.travel.trip;

import com.lifeassistant.common.auth.UserCtx;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * AI 生成行程后自动补三餐：模型规划时不用逐顿查餐厅（太慢），保存后在后台先补坐标，
 * 再把人在目的地、有空档、还没安排吃饭的早午晚餐，按前后安排就近挑一家补上（见 TripEditor.fillMeals）。
 * 模型自己排的饭（比如一顿特色晚餐）不动；用户之后在行程里删掉的饭不会再补回来（只在 AI 保存时补一次）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TripMeals {

    private final TripEditor editor;
    private final TripFood food;

    /** 后台补坐标和三餐，用户打开行程时多半已经补好。 */
    public void fillLater(UserCtx ctx, long tripId, int version) {
        Thread.ofVirtual().start(() -> {
            try {
                int added = editor.fillMeals(tripId, version, (detail, itinerary, day, meal) ->
                        food.best(ctx, detail, itinerary, day, meal));
                if (added > 0) {
                    log.info("行程 {} v{} 自动补了 {} 顿饭", tripId, version, added);
                }
            } catch (RuntimeException e) {
                log.warn("行程 {} v{} 补坐标和三餐失败：{}", tripId, version, e.getMessage());
            }
        });
    }

    /** 换交通后：只给第 day 天（从 0 数）这几顿按新时间就近补一家，别的饭不动。 */
    public void refillLater(UserCtx ctx, long tripId, int version, int day, java.util.Set<TripEditor.Meal> only) {
        Thread.ofVirtual().start(() -> {
            try {
                editor.fillMeals(tripId, version, (detail, itinerary, d, meal) ->
                        d == day && only.contains(meal) ? food.best(ctx, detail, itinerary, d, meal) : null);
            } catch (RuntimeException e) {
                log.warn("行程 {} v{} 换交通后补饭失败：{}", tripId, version, e.getMessage());
            }
        });
    }
}
