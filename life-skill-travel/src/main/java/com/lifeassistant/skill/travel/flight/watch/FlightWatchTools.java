package com.lifeassistant.skill.travel.flight.watch;

import com.lifeassistant.common.error.BizException;
import com.lifeassistant.core.audit.CallRecorder;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 对话里盯机票价格：建盯价（顺手查一次现价）、看在盯的、停掉。 */
@Component
@RequiredArgsConstructor
public class FlightWatchTools {

    private final FlightWatchService watches;

    @Tool(description = """
            盯机票价格：把用户想买的航线和日期记下来，之后每小时查一次飞猪、携程、美团等平台的最低价，
            所有在盯的航线合成一条推送到用户手机（23 点到早上 7 点不查不推）。用户说"帮我盯着""降价了提醒我""监控机票价格"时用。
            建好会马上查一次现价返回。往返要分别建去程和回程。返回 error 时把原话告诉用户。
            用户说"深圳或者附近""广州香港一起"时 nearby 填 true（深圳会连香港、广州一起盯）；说"只要直飞"时 directOnly 填 true。""")
    public Map<String, Object> watchFlight(
            @ToolParam(description = "出发城市，例如：深圳") String origin,
            @ToolParam(description = "到达城市，例如：东京") String destination,
            @ToolParam(description = "出发日期 yyyy-MM-dd") String date,
            @ToolParam(description = "目标价（元）：用户说「低于 1500 告诉我」就填 1500，没说不填", required = false) Integer targetPrice,
            @ToolParam(description = "舱位 ECONOMY / BUSINESS / FIRST，默认经济舱", required = false) String cabin,
            @ToolParam(description = "出发地附近的机场一起盯（深圳连香港、广州），每小时取最便宜的出发地", required = false) Boolean nearby,
            @ToolParam(description = "只看直飞", required = false) Boolean directOnly) {
        Long userId = userId();
        if (userId == null) {
            return Map.of("error", "没有登录信息，盯不了");
        }
        LocalDate day;
        try {
            day = LocalDate.parse(date.trim());
        } catch (RuntimeException e) {
            return Map.of("error", "日期格式不对，要 yyyy-MM-dd");
        }
        FlightWatch w;
        try {
            w = watches.add(userId, origin, destination, day, cabin, targetPrice, Boolean.TRUE.equals(nearby),
                    Boolean.TRUE.equals(directOnly));
        } catch (BizException e) {
            return Map.of("error", e.getMessage());
        }
        watches.checkNow(userId, w.getId());
        Map<String, Object> out = view(w);
        out.put("hint", watches.hasChannel(userId)
                ? "已经开始盯了，每小时推一条汇总（23 点到早上 7 点不查不推）；在「我的 → 机票盯价」里能看走势、暂停或删除"
                : "已经开始盯了，但用户还没设置推送渠道：提醒他在「我的」里填 Bark 设备 key，不然只能在「我的 → 机票盯价」页面上看");
        return out;
    }

    @Tool(description = "列出用户正在盯的机票航线：现价、涨跌、历史最低、目标价。用户问\"我在盯哪些机票\"\"机票降了吗\"时用。")
    public Map<String, Object> listFlightWatches() {
        Long userId = userId();
        if (userId == null) {
            return Map.of("error", "没有登录信息");
        }
        List<Map<String, Object>> list = watches.list(userId).stream().filter(w -> !"DONE".equals(w.getStatus()))
                .map(FlightWatchTools::view).toList();
        if (list.isEmpty()) {
            return Map.of("watches", List.of(), "hint", "一条都没在盯");
        }
        return Map.of("watches", list);
    }

    @Tool(description = "停止盯某条机票（删除）。id 从 listFlightWatches 拿；用户说\"不用盯了\"时用。")
    public Map<String, Object> stopFlightWatch(@ToolParam(description = "盯价 id") long id) {
        Long userId = userId();
        if (userId == null) {
            return Map.of("error", "没有登录信息");
        }
        try {
            watches.remove(userId, id);
            return Map.of("ok", true);
        } catch (BizException e) {
            return Map.of("error", e.getMessage());
        }
    }

    private static Long userId() {
        CallRecorder.Scope scope = CallRecorder.current();
        return scope == null ? null : scope.userId();
    }

    /** 给模型看的一条盯价。 */
    static Map<String, Object> view(FlightWatch w) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", w.getId());
        m.put("route", String.join("/", w.origins()) + " → " + w.getDestination());
        if (Boolean.TRUE.equals(w.getDirectOnly())) {
            m.put("directOnly", true);
        }
        m.put("date", w.getDepDate().toString());
        if (!"ECONOMY".equals(w.getCabin())) {
            m.put("cabin", w.getCabin());
        }
        m.put("status", w.getStatus());
        if (w.getLastPrice() != null) {
            m.put("price", w.getLastPrice());
            if (w.origins().size() > 1) {
                m.put("from", w.getLastOrigin());
                m.put("byOrigin", FlightWatchService.originPrices(w));
            }
            m.put("platform", w.getLastPlatform());
            m.put("flightNo", w.getLastFlightNo());
            if (w.getPrevPrice() != null) {
                m.put("change", w.getLastPrice() - w.getPrevPrice());
            }
            m.put("lowest", w.getLowestPrice());
        } else if (w.getLastError() != null) {
            m.put("note", w.getLastError());
        }
        List<FlightWatchService.Pick> flights = FlightWatchService.topFlights(w);
        if (!flights.isEmpty()) {
            boolean multi = w.origins().size() > 1;
            m.put("flights", flights.stream().limit(FlightWatchService.PUSH_FLIGHTS).map(p -> p.line(multi)).toList());
        }
        if (w.getTargetPrice() != null) {
            m.put("targetPrice", w.getTargetPrice());
            m.put("hitTarget", FlightWatchService.hitTarget(w));
        }
        return m;
    }
}
