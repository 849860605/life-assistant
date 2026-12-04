package com.lifeassistant.skill.travel.flight.watch;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lifeassistant.common.error.BizException;
import com.lifeassistant.common.error.ErrorCode;
import com.lifeassistant.core.notify.Notice;
import com.lifeassistant.core.notify.NotificationService;
import com.lifeassistant.core.notify.NotifyChannel;
import com.lifeassistant.core.notify.NotifyChannelMapper;
import com.lifeassistant.core.user.UserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeassistant.skill.travel.flight.FlightTools;
import com.lifeassistant.skill.travel.flight.NearbyAirports;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * 机票盯价：记下用户想买的航线，每小时去各平台查一次最低价，一个用户的所有航线合成一条推送。
 * 深夜（23 点到早上 7 点，按用户时区）不查也不推：人睡了看不到，省平台额度；早上 7 点那轮和前一晚 23 点那轮比涨跌。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlightWatchService {

    /** 一个用户最多同时盯这么多条 */
    static final int MAX_ACTIVE = 10;
    /** 最早能盯几天后的航班：平台查不到太远的日期 */
    static final int MAX_AHEAD_DAYS = 300;
    /** 深夜不查价、不推送的时段（含起点、不含终点） */
    static final LocalTime QUIET_FROM = LocalTime.of(23, 0);
    static final LocalTime QUIET_TO = LocalTime.of(7, 0);
    /** 价格走势最多返回这么多个点（两天） */
    private static final int HISTORY = 48;
    /** 每次存几班航班（直飞在前、再按价格） */
    static final int TOP_FLIGHTS = 10;
    /** 推送里每条航线列几班 */
    static final int PUSH_FLIGHTS = 5;
    /** 同时查价的用户数：每个用户内部顺序查，免得同一分钟打爆平台 */
    private static final int PARALLEL_USERS = 2;
    private static final Set<String> CABINS = Set.of("ECONOMY", "BUSINESS", "FIRST");
    private static final DateTimeFormatter MM_DD = DateTimeFormatter.ofPattern("MM-dd");
    static final String PAGE_URL = "/pages/search/watch";

    private final FlightWatchMapper watchMapper;
    private final FlightWatchPriceMapper priceMapper;
    private final NotifyChannelMapper channelMapper;
    private final FlightTools flightTools;
    private final NotificationService notifications;
    private final UserService userService;
    private final ObjectMapper objectMapper;
    /** 解析推送文案里各出发地价格用的，和 Spring 的无关 */
    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * 新增一条盯价；同一航线同一天同舱位已经在盯就返回那条（目标价、附近机场、只看直飞按新的改）。
     * nearby 为 true 时把出发地附近的机场（深圳的香港、广州）一起盯，每小时取几个出发地里最便宜的。
     */
    public FlightWatch add(long userId, String origin, String destination, LocalDate date, String cabin, Integer targetPrice,
                           boolean nearby, boolean directOnly) {
        origin = clean(origin, "出发城市");
        destination = clean(destination, "到达城市");
        if (origin.equals(destination)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "出发和到达是同一个城市");
        }
        LocalDate today = LocalDate.now(userService.zoneOf(userId));
        if (date == null || date.isBefore(today)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "出发日期已经过去了");
        }
        if (date.isAfter(today.plusDays(MAX_AHEAD_DAYS))) {
            throw new BizException(ErrorCode.BAD_REQUEST, "离出发还有 " + MAX_AHEAD_DAYS + " 天以上，平台还查不到这天的航班");
        }
        String seat = cabin == null || cabin.isBlank() ? "ECONOMY" : cabin.trim().toUpperCase();
        if (!CABINS.contains(seat)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "舱位只能是 ECONOMY、BUSINESS 或 FIRST");
        }
        if (targetPrice != null && targetPrice <= 0) {
            targetPrice = null;
        }
        String extra = nearby ? String.join(",", NearbyAirports.of(origin).stream().map(NearbyAirports.Alt::city).toList()) : "";
        FlightWatch same = watchMapper.selectOne(new LambdaQueryWrapper<FlightWatch>()
                .eq(FlightWatch::getUserId, userId).eq(FlightWatch::getOrigin, origin)
                .eq(FlightWatch::getDestination, destination).eq(FlightWatch::getDepDate, date)
                .eq(FlightWatch::getCabin, seat).ne(FlightWatch::getStatus, "DONE").last("LIMIT 1"));
        if (same != null) {
            if (targetPrice != null && !targetPrice.equals(same.getTargetPrice())) {
                same.setTargetPrice(targetPrice);
            }
            same.setExtraOrigins(extra.isEmpty() ? null : extra);
            same.setDirectOnly(directOnly);
            same.setStatus("ACTIVE");
            watchMapper.updateById(same);
            return same;
        }
        long active = watchMapper.selectCount(new LambdaQueryWrapper<FlightWatch>()
                .eq(FlightWatch::getUserId, userId).eq(FlightWatch::getStatus, "ACTIVE"));
        if (active >= MAX_ACTIVE) {
            throw new BizException(ErrorCode.BAD_REQUEST, "最多同时盯 " + MAX_ACTIVE + " 条航线，先删掉几条不用的");
        }
        FlightWatch w = new FlightWatch();
        w.setUserId(userId);
        w.setOrigin(origin);
        w.setDestination(destination);
        w.setDepDate(date);
        w.setCabin(seat);
        w.setExtraOrigins(extra.isEmpty() ? null : extra);
        w.setDirectOnly(directOnly);
        w.setTargetPrice(targetPrice);
        w.setStatus("ACTIVE");
        w.setCreatedAt(OffsetDateTime.now());
        watchMapper.insert(w);
        return w;
    }

    private static String clean(String city, String what) {
        if (city == null || city.isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, what + "不能为空");
        }
        String c = city.trim().replaceAll("[市]$", "");
        if (c.length() > 40) {
            throw new BizException(ErrorCode.BAD_REQUEST, what + "太长了");
        }
        return c;
    }

    /** 我的盯价：在盯的在前，然后是暂停的，最后是已过期的；同类按出发日期排。 */
    public List<FlightWatch> list(long userId) {
        List<FlightWatch> all = watchMapper.selectList(new LambdaQueryWrapper<FlightWatch>().eq(FlightWatch::getUserId, userId));
        Map<String, Integer> order = Map.of("ACTIVE", 0, "PAUSED", 1, "DONE", 2);
        all.sort(Comparator.comparing((FlightWatch w) -> order.getOrDefault(w.getStatus(), 3))
                .thenComparing(FlightWatch::getDepDate).thenComparing(FlightWatch::getId));
        return all;
    }

    /** 一条盯价的价格走势，新的在前。 */
    public List<FlightWatchPrice> history(long userId, long id) {
        own(userId, id);
        return priceMapper.selectList(new LambdaQueryWrapper<FlightWatchPrice>()
                .eq(FlightWatchPrice::getWatchId, id).orderByDesc(FlightWatchPrice::getCheckedAt).last("LIMIT " + HISTORY));
    }

    /** 暂停或继续；已过期的不能继续。 */
    public FlightWatch setPaused(long userId, long id, boolean paused) {
        FlightWatch w = own(userId, id);
        if ("DONE".equals(w.getStatus())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "出发日期已经过了，这条盯价结束了");
        }
        w.setStatus(paused ? "PAUSED" : "ACTIVE");
        watchMapper.updateById(w);
        return w;
    }

    /** 改目标价；传空就是不设目标价。 */
    public FlightWatch setTarget(long userId, long id, Integer targetPrice) {
        FlightWatch w = own(userId, id);
        w.setTargetPrice(targetPrice == null || targetPrice <= 0 ? null : targetPrice);
        watchMapper.updateById(w);
        return w;
    }

    public void remove(long userId, long id) {
        own(userId, id);
        watchMapper.deleteById(id);
    }

    /** 页面上点"现在查一次"：立刻查价并更新，不推送。 */
    public FlightWatch checkNow(long userId, long id) {
        FlightWatch w = own(userId, id);
        check(w);
        return w;
    }

    private FlightWatch own(long userId, long id) {
        FlightWatch w = watchMapper.selectById(id);
        if (w == null || !w.getUserId().equals(userId)) {
            throw BizException.notFound("盯价");
        }
        return w;
    }

    /**
     * 查一次价并回写：每个出发地各查一遍（只看直飞时去掉中转），取最便宜的那个记成最新价，各出发地的价也存下；
     * 一班都没查到只记原因，价格字段保留上一次的。
     */
    public void check(FlightWatch w) {
        OffsetDateTime now = OffsetDateTime.now();
        w.setLastCheckedAt(now);
        try {
            boolean direct = Boolean.TRUE.equals(w.getDirectOnly());
            Map<String, Integer> byOrigin = new LinkedHashMap<>();
            FlightTools.Flight best = null;
            String bestOrigin = null;
            String note = null;
            List<Pick> picks = new ArrayList<>();
            for (String origin : w.origins()) {
                FlightTools.Now result;
                try {
                    result = flightTools.compareNow(origin, w.getDestination(), w.getDepDate(), w.getCabin());
                } catch (RuntimeException e) {
                    // 一个出发地查挂了只记这一个，别的出发地照常
                    log.warn("盯价 {} 查 {} 出发失败：{}", w.getId(), origin, e.getMessage());
                    byOrigin.put(origin, null);
                    if (note == null) {
                        note = origin + "出发这次没查成";
                    }
                    continue;
                }
                List<FlightTools.Flight> usable = result.flights().stream().filter(f -> f.lowest() != null)
                        .filter(f -> !direct || !f.transfer()).toList();
                usable.forEach(f -> picks.add(Pick.of(origin, f)));
                FlightTools.Flight b = usable.stream().min(Comparator.comparing(FlightTools.Flight::lowest)).orElse(null);
                byOrigin.put(origin, b == null ? null : b.lowest());
                if (b == null) {
                    if (note == null && result.note() != null) {
                        note = result.note();
                    }
                } else if (best == null || b.lowest() < best.lowest()) {
                    best = b;
                    bestOrigin = origin;
                }
            }
            w.setOriginPrices(objectMapper.writeValueAsString(byOrigin));
            // 直飞在前，再按价格；同一航班几个出发地都有时各算各的
            picks.sort(Comparator.comparing(Pick::transfer).thenComparing(Pick::price));
            w.setTopFlights(objectMapper.writeValueAsString(picks.size() > TOP_FLIGHTS ? picks.subList(0, TOP_FLIGHTS) : picks));
            if (best == null) {
                w.setLastError(note != null ? note : direct ? "没有直飞" : "没查到航班");
            } else {
                w.setLastError(null);
                w.setPrevPrice(w.getLastPrice());
                w.setLastPrice(best.lowest());
                w.setLastOrigin(bestOrigin);
                w.setLastPlatform(best.lowestPlatform());
                w.setLastFlightNo(best.flightNo());
                FlightTools.PlatformPrice pp = best.prices().get(best.lowestPlatform());
                w.setLastUrl(pp == null ? null : pp.url());
                if (w.getLowestPrice() == null || best.lowest() < w.getLowestPrice()) {
                    w.setLowestPrice(best.lowest());
                    w.setLowestAt(now);
                }
                FlightWatchPrice p = new FlightWatchPrice();
                p.setWatchId(w.getId());
                p.setPrice(best.lowest());
                p.setOrigin(bestOrigin);
                p.setPlatform(best.lowestPlatform());
                p.setFlightNo(best.flightNo());
                p.setCheckedAt(now);
                priceMapper.insert(p);
            }
        } catch (Exception e) {
            log.warn("盯价 {} 查价失败：{}", w.getId(), e.getMessage());
            w.setLastError("查价出错：" + e.getMessage());
        }
        watchMapper.updateById(w);
    }

    /** 每小时一轮：先把出发日期过了的标成结束，再逐条查价，按用户合成一条推送。 */
    public void hourly() {
        List<FlightWatch> active = watchMapper.selectList(new LambdaQueryWrapper<FlightWatch>()
                .eq(FlightWatch::getStatus, "ACTIVE").orderByAsc(FlightWatch::getUserId, FlightWatch::getDepDate));
        Map<Long, ZoneId> zones = new HashMap<>();
        Map<Long, List<FlightWatch>> byUser = new LinkedHashMap<>();
        for (FlightWatch w : active) {
            ZoneId zone = zones.computeIfAbsent(w.getUserId(), this::zoneOf);
            if (w.getDepDate().isBefore(LocalDate.now(zone))) {
                w.setStatus("DONE");
                watchMapper.updateById(w);
                continue;
            }
            // 这个用户那边是深夜：这一轮不查
            if (quiet(LocalTime.now(zone))) {
                continue;
            }
            byUser.computeIfAbsent(w.getUserId(), k -> new ArrayList<>()).add(w);
        }
        if (byUser.isEmpty()) {
            return;
        }
        Semaphore gate = new Semaphore(PARALLEL_USERS);
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Object>> futures = byUser.entrySet().stream().map(e -> executor.submit(() -> {
                gate.acquire();
                try {
                    e.getValue().forEach(this::check);
                    push(e.getKey(), e.getValue(), zones.get(e.getKey()));
                } catch (RuntimeException ex) {
                    log.warn("给用户 {} 推盯价汇总失败：{}", e.getKey(), ex.getMessage());
                } finally {
                    gate.release();
                }
                return null;
            })).toList();
            for (Future<Object> f : futures) {
                try {
                    f.get(50, TimeUnit.MINUTES);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Exception e) {
                    log.warn("盯价一轮没跑完：{}", e.getMessage());
                }
            }
        }
    }

    private ZoneId zoneOf(long userId) {
        try {
            return userService.zoneOf(userId);
        } catch (RuntimeException e) {
            return ZoneId.of("Asia/Shanghai");
        }
    }

    /** 给一个用户推这一小时的汇总；没设推送渠道的不推（页面上照样能看）。 */
    private void push(long userId, List<FlightWatch> watches, ZoneId zone) {
        LocalTime now = LocalTime.now(zone);
        if (!hasChannel(userId)) {
            return;
        }
        notifications.send(userId, summary(watches, now), null);
    }

    /** 用户有没有设好推送渠道（没有的话盯价只在页面上看得到）。 */
    public boolean hasChannel(long userId) {
        return channelMapper.selectCount(new LambdaQueryWrapper<NotifyChannel>()
                .eq(NotifyChannel::getUserId, userId).eq(NotifyChannel::getEnabled, true)) > 0;
    }

    /** 23:00 到次日 7:00 之间算深夜。 */
    static boolean quiet(LocalTime t) {
        return !t.isBefore(QUIET_FROM) || t.isBefore(QUIET_TO);
    }

    /**
     * 汇总成一条推送：每条航线一行概要，下面列几班航班（直飞在前）；有降价或到目标价时用 timeSensitive 级别，
     * 专注模式下也能弹出。
     */
    static Notice summary(List<FlightWatch> watches, LocalTime at) {
        List<String> lines = new ArrayList<>();
        boolean urgent = false;
        for (FlightWatch w : watches) {
            lines.add(line(w));
            boolean multi = w.origins().size() > 1;
            topFlights(w).stream().limit(PUSH_FLIGHTS).forEach(p -> lines.add("  " + p.line(multi)));
            urgent |= dropped(w) || hitTarget(w);
        }
        String title = "机票盯价 " + at.format(DateTimeFormatter.ofPattern("HH:mm")) + " · " + watches.size() + " 条航线";
        return new Notice(title, String.join("\n", lines), "机票", PAGE_URL, urgent ? "timeSensitive" : "active");
    }

    /**
     * 一条航线一行："深圳→东京 12-20 ¥1627 飞猪 ↓120 · 最低¥1580 ✓到目标价"；
     * 几个出发地一起盯时写成"深圳/广州/香港→巴厘岛 02-03 直飞 ¥2747 广州出发 飞猪 … | 深圳无 香港无"。
     */
    static String line(FlightWatch w) {
        List<String> origins = w.origins();
        StringBuilder sb = new StringBuilder(String.join("/", origins)).append("→").append(w.getDestination())
                .append(" ").append(w.getDepDate().format(MM_DD));
        if (!"ECONOMY".equals(w.getCabin())) {
            sb.append("FIRST".equals(w.getCabin()) ? " 头等" : " 公务");
        }
        if (Boolean.TRUE.equals(w.getDirectOnly())) {
            sb.append(" 直飞");
        }
        if (w.getLastPrice() == null) {
            return sb.append(" ").append(w.getLastError() == null ? "还没查到价格" : w.getLastError()).toString();
        }
        sb.append(" ¥").append(w.getLastPrice());
        if (origins.size() > 1 && w.getLastOrigin() != null) {
            sb.append(" ").append(w.getLastOrigin()).append("出发");
        }
        if (w.getLastPlatform() != null) {
            sb.append(" ").append(w.getLastPlatform());
        }
        if (w.getPrevPrice() != null && !w.getPrevPrice().equals(w.getLastPrice())) {
            int diff = w.getLastPrice() - w.getPrevPrice();
            sb.append(diff < 0 ? " ↓" : " ↑").append(Math.abs(diff));
        } else if (w.getPrevPrice() != null) {
            sb.append(" 持平");
        }
        if (w.getLowestPrice() != null && w.getLowestPrice() < w.getLastPrice()) {
            sb.append(" · 最低¥").append(w.getLowestPrice());
        } else if (dropped(w) && w.getLastPrice().equals(w.getLowestPrice())) {
            sb.append(" · 新低");
        }
        if (hitTarget(w)) {
            sb.append(" ✓到目标价");
        }
        if (w.getLastError() != null) {
            sb.append("（这次没查到，是上次的价）");
        }
        Map<String, Integer> others = originPrices(w);
        if (origins.size() > 1 && !others.isEmpty()) {
            List<String> parts = new ArrayList<>();
            others.forEach((city, price) -> {
                if (!city.equals(w.getLastOrigin())) {
                    parts.add(city + (price == null ? "无" : "¥" + price));
                }
            });
            if (!parts.isEmpty()) {
                sb.append(" | ").append(String.join(" ", parts));
            }
        }
        return sb.toString();
    }

    /**
     * 存下来的一班航班：出发城市、航班号（中转用 / 连）、航司、起降时间、次日到达、全程分钟、是否中转和中转城市、
     * 最低价和平台、预订链接。
     */
    public record Pick(String origin, String flightNo, String airline, String dep, String arr, boolean nextDay,
                       Integer minutes, boolean transfer, String via, Integer price, String platform, String url) {

        static Pick of(String origin, FlightTools.Flight f) {
            FlightTools.PlatformPrice pp = f.prices() == null ? null : f.prices().get(f.lowestPlatform());
            return new Pick(origin, f.flightNo(), f.airline(), f.depTime(), f.arrTime(), f.nextDay(), f.minutes(),
                    f.transfer(), f.via(), f.lowest(), f.lowestPlatform(), pp == null ? null : pp.url());
        }

        /** 推送里的一行："直飞 广州 8B968 翎亚 02:05→07:20 5h15m ¥2747"；showOrigin 为 false 时不写出发城市。 */
        String line(boolean showOrigin) {
            StringBuilder sb = new StringBuilder(transfer ? "经" + (via == null ? "中转" : via) : "直飞");
            if (showOrigin && origin != null) {
                sb.append(" ").append(origin);
            }
            sb.append(" ").append(flightNo);
            if (airline != null && !airline.isBlank()) {
                sb.append(" ").append(airline);
            }
            sb.append(" ").append(dep).append("→").append(arr).append(nextDay ? "+1" : "");
            if (minutes != null && minutes > 0) {
                sb.append(" ").append(minutes / 60).append("h").append(minutes % 60 == 0 ? "" : minutes % 60 + "m");
            }
            return sb.append(" ¥").append(price).toString();
        }
    }

    /** 这次查到的航班列表（直飞在前），存的是 JSON；解析不了当没有。 */
    static List<Pick> topFlights(FlightWatch w) {
        if (w.getTopFlights() == null || w.getTopFlights().isBlank()) {
            return List.of();
        }
        try {
            return JSON.readValue(w.getTopFlights(), JSON.getTypeFactory().constructCollectionType(List.class, Pick.class));
        } catch (Exception e) {
            return List.of();
        }
    }

    /** 各出发地这次的最低价（没查到的为 null），存的是 JSON；解析不了当没有。 */
    static Map<String, Integer> originPrices(FlightWatch w) {
        if (w.getOriginPrices() == null || w.getOriginPrices().isBlank()) {
            return Map.of();
        }
        try {
            return JSON.readValue(w.getOriginPrices(), JSON.getTypeFactory().constructMapType(LinkedHashMap.class, String.class, Integer.class));
        } catch (Exception e) {
            return Map.of();
        }
    }

    static boolean dropped(FlightWatch w) {
        return w.getLastPrice() != null && w.getPrevPrice() != null && w.getLastPrice() < w.getPrevPrice();
    }

    static boolean hitTarget(FlightWatch w) {
        return w.getLastPrice() != null && w.getTargetPrice() != null && w.getLastPrice() <= w.getTargetPrice();
    }
}
