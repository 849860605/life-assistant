package com.lifeassistant.skill.travel.trip;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeassistant.common.auth.UserCtx;
import com.lifeassistant.common.error.BizException;
import com.lifeassistant.common.error.ErrorCode;
import com.lifeassistant.skill.travel.flight.FlightTools;
import com.lifeassistant.skill.travel.train.TrainTools;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * 行程里换大交通（高铁火车、飞机），不经过对话：
 * 查这天同一段路的真实班次（火车查飞猪，机票多平台比价），每班先按 TransportShift 算好"换上之后其他安排怎么动"，
 * 用户挑一班、看预览、确认后存成新版本；被挤掉或新空出来的饭点在后台按新时间补一家。不会帮用户买票。
 */
@Service
@RequiredArgsConstructor
public class TransportSwitch {

    private final TripService tripService;
    private final TripEditor editor;
    private final TripMeals meals;
    private final TrainTools trainTools;
    private final FlightTools flightTools;
    private final ObjectMapper objectMapper;

    /** 交通项名称里的"出发 → 到达" */
    private static final Pattern ARROW = Pattern.compile("\\s*(?:→|->|—>|➝|➔|⇒)\\s*");
    /** 名称前面的车次号、航班号和"高铁""航班"这类词，取出发站时去掉 */
    private static final Pattern FLIGHT_NO = Pattern.compile("[A-Z0-9]{2}\\d{1,4}([/-][A-Z0-9]{2}\\d{1,4})*");
    private static final Pattern TRAIN_NO = Pattern.compile("[GDCZTKYSL]\\d{1,4}([/-][GDCZTKYSL]\\d{1,4})*");
    private static final Pattern HHMM = Pattern.compile("\\d{1,2}:\\d{2}");
    /** 看起来是城际大交通的交通项：带车次号、航班号，或者写了高铁、航班这类词 */
    private static final Pattern INTERCITY = Pattern.compile("高铁|动车|火车|列车|航班|飞机|机场|直飞");

    /**
     * 一个候选班次：tone、summary 是换上之后当天其他安排怎么动（ok 不用动、warn 要挪、bad 有排不下或冲突），
     * moved、dropped、conflicts 是挪了、去掉、冲突的项数（排推荐用）。
     */
    public record Option(String kind, String no, String carrier, String depTime, String arrTime, String depStation,
                         String arrStation, Integer minutes, Integer price, String seat, Integer left, String platform,
                         String url, boolean transfer, String via, boolean nextDay, String tone, String summary,
                         int moved, int dropped, int conflicts, boolean current, boolean recommended) {
    }

    /** 候选列表：第几天、日期、从哪到哪、查的哪种交通、按出发时间排的班次、补充说明 */
    public record Options(int day, String date, String from, String to, String kind, List<Option> options, String note) {
    }

    /** 用户选中的班次（候选列表里的一项，页面原样传回来） */
    public record Pick(String kind, String no, String carrier, String depTime, String arrTime, String depStation,
                       String arrStation, Integer minutes, Integer price, String seat, String platform, String url,
                       Boolean nextDay) {
    }

    /** 换上之后的预览：version 是基于哪个版本算的，保存时带回来；moved、dropped、conflicts 见 TransportShift */
    public record Preview(int day, int version, Itinerary.Item item, String oldName, String oldTime,
                          List<TransportShift.Moved> moved, List<TransportShift.Dropped> dropped,
                          List<TransportShift.Conflict> conflicts, List<String> notes) {
    }

    /** 这段交通是哪种：TRAIN 高铁火车、FLIGHT 飞机，看不出来为空 */
    static TransportShift.Kind kindOf(String name) {
        if (name == null) {
            return null;
        }
        if (TrainTools.TRAIN_IN_NAME.matcher(name).find() || name.matches(".*(高铁|动车|火车|列车).*")) {
            return TransportShift.Kind.TRAIN;
        }
        if (TripEditor.FLIGHT_IN_NAME.matcher(name).find() || name.matches(".*(航班|飞机|机场|直飞).*")) {
            return TransportShift.Kind.FLIGHT;
        }
        return null;
    }

    /** 查这段交通在这天的候选班次。飞机走多平台比价，扣积分由接口那层管。 */
    public Options options(UserCtx ctx, long tripId, String itemId, String kindName) {
        TripService.TripDetail detail = tripService.get(ctx, tripId, null);
        Itinerary itinerary = editor.itinerary(detail);
        Found found = target(itinerary, itemId);
        TransportShift.Kind kind = kind(kindName);
        Itinerary.Day day = itinerary.days().get(found.day());
        LocalDate date = date(day);
        String[] route = route(detail.trip(), itinerary, found.day(), found.item());
        List<Option> list = new ArrayList<>();
        String note;
        if (kind == TransportShift.Kind.TRAIN) {
            for (TrainTools.Train t : trainTools.trains(route[0], route[1], date)) {
                if (!HHMM.matcher(t.depTime()).matches() || !HHMM.matcher(t.arrTime()).matches()) {
                    continue;
                }
                list.add(option(itinerary, day, found.item(), kind, t.trainNo(), null, t.depTime(), t.arrTime(),
                        t.depStation(), t.arrStation(), t.minutes(), t.price() == null ? null : (int) Math.round(t.price()),
                        t.seat(), t.left(), "飞猪", safeUrl(t.url()), t.transfer(), t.via(),
                        nextDay(t.depTime(), t.arrTime(), t.minutes())));
            }
            note = "车次和票价来自飞猪，余票随时会变，以购票页为准";
        } else {
            Map<String, Object> result = flightTools.search(route[0], route[1], date.toString(), "ECONOMY", false);
            if (result.get("error") != null) {
                throw new BizException(ErrorCode.EXTERNAL_SERVICE, String.valueOf(result.get("error")));
            }
            Object raw = result.get("flights");
            for (Object o : raw instanceof List<?> l ? l : List.of()) {
                FlightTools.Flight f = objectMapper.convertValue(o, FlightTools.Flight.class);
                if (f.depTime() == null || f.arrTime() == null || !HHMM.matcher(f.depTime()).matches()
                        || !HHMM.matcher(f.arrTime()).matches()) {
                    continue;
                }
                FlightTools.PlatformPrice lowest = f.prices() == null || f.lowestPlatform() == null ? null
                        : f.prices().get(f.lowestPlatform());
                list.add(option(itinerary, day, found.item(), kind, f.flightNo(), f.airline(), f.depTime(), f.arrTime(),
                        f.depAirport(), f.arrAirport(), f.minutes(), f.lowest(), null, null, f.lowestPlatform(),
                        safeUrl(lowest == null ? null : lowest.url()), f.transfer(), f.via(),
                        f.nextDay() || nextDay(f.depTime(), f.arrTime(), f.minutes())));
            }
            note = "机票比了多个平台，显示的是最低价，以平台页面为准";
        }
        return new Options(found.day() + 1, day.date(), route[0], route[1], kind.name(), recommend(list), note);
    }

    /** 是不是第二天（或更晚）才到：有全程时长按时长算（慢车可能跑一天多，到达时间反而比出发晚），没有看到达是不是早于出发 */
    static boolean nextDay(String dep, String arr, Integer minutes) {
        LocalTime d = TransportShift.time(dep);
        if (minutes != null && minutes > 0) {
            return d.getHour() * 60 + d.getMinute() + minutes >= 24 * 60;
        }
        return TransportShift.time(arr).isBefore(d);
    }

    /**
     * 按出发时间排，挑一班推荐：先避开和保留、已预约的项冲突的，再要直达，然后去掉的项少、挪的项少，最后看用时、价格；
     * 原来那班、没票的不推荐。只差一顿饭的直达比要中转、半夜才到的更值得推荐。
     */
    static List<Option> recommend(List<Option> list) {
        Comparator<Option> best = Comparator.comparing((Option o) -> o.conflicts() > 0)
                .thenComparing(Option::transfer)
                .thenComparing(Option::nextDay)
                .thenComparingInt(Option::dropped)
                .thenComparingInt(Option::moved)
                .thenComparing(Option::minutes, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Option::price, Comparator.nullsLast(Comparator.naturalOrder()));
        Option top = list.stream().filter(o -> !o.current() && (o.left() == null || o.left() > 0)).min(best).orElse(null);
        return list.stream().sorted(Comparator.comparing(Option::depTime))
                .map(o -> o == top ? new Option(o.kind(), o.no(), o.carrier(), o.depTime(), o.arrTime(), o.depStation(),
                        o.arrStation(), o.minutes(), o.price(), o.seat(), o.left(), o.platform(), o.url(), o.transfer(),
                        o.via(), o.nextDay(), o.tone(), o.summary(), o.moved(), o.dropped(), o.conflicts(), false, true) : o)
                .toList();
    }

    private Option option(Itinerary itinerary, Itinerary.Day day, Itinerary.Item old, TransportShift.Kind kind, String no,
                          String carrier, String dep, String arr, String depStation, String arrStation, Integer minutes,
                          Integer price, String seat, Integer left, String platform, String url, boolean transfer,
                          String via, boolean nextDay) {
        Itinerary.Item fresh = new Itinerary.Item(old.id(), pad(dep), nextDay ? "23:59" : pad(arr), "TRANSPORT", no,
                null, null, null, null, null);
        TransportShift.Result r = TransportShift.apply(day.items(), legs(day), old.id(), fresh, kind, nextDay, fixed(itinerary));
        boolean current = old.name() != null && no != null && old.name().contains(no.split("[/-]")[0]);
        return new Option(kind.name(), no, carrier, pad(dep), pad(arr), depStation, arrStation, minutes, price, seat, left,
                platform, url, transfer, via, nextDay, r.tone(), r.summary(), r.moved().size(), r.dropped().size(),
                r.conflicts().size(), current, false);
    }

    /** 预览换上这一班：当天其他安排怎么挪、哪些排不下、饭点怎么办。不保存。 */
    public Preview preview(UserCtx ctx, long tripId, String itemId, Pick pick) {
        TripService.TripDetail detail = tripService.get(ctx, tripId, null);
        return plan(detail, editor.itinerary(detail), itemId, clean(pick)).preview();
    }

    /** 确认换上：基于预览时的版本重算一遍再存成新版本（版本变了报冲突），然后后台按新时间补饭。 */
    public TripService.TripDetail save(UserCtx ctx, long tripId, String itemId, Pick pick, int version) {
        Pick p = clean(pick);
        TripService.TripDetail first = tripService.get(ctx, tripId, null);
        Plan draft = plan(first, editor.itinerary(first), itemId, p);
        int dayIndex = draft.preview().day() - 1;
        Preview pv = draft.preview();
        String note = "第 " + pv.day() + " 天交通从「" + pv.oldName() + "」换成「" + pv.item().name() + "」"
                + (pv.moved().isEmpty() ? "" : "，" + pv.moved().size() + " 项跟着挪了时间")
                + (pv.dropped().isEmpty() ? "" : "，去掉了排不下的" + pv.dropped().stream()
                .map(d -> "「" + d.name() + "」").collect(java.util.stream.Collectors.joining()));
        Plan[] made = new Plan[1];
        TripService.TripDetail saved = editor.saveDay(ctx, tripId, version, dayIndex, itinerary -> {
            made[0] = plan(first, itinerary, itemId, p);
            return made[0].items();
        }, note);
        Plan plan = made[0];
        if (!plan.refill().isEmpty()) {
            meals.refillLater(ctx, tripId, saved.version().getVersion(), dayIndex, plan.refill());
        }
        return saved;
    }

    private record Plan(Preview preview, List<Itinerary.Item> items, Set<TripEditor.Meal> refill) {
    }

    private Plan plan(TripService.TripDetail detail, Itinerary itinerary, String itemId, Pick p) {
        Found found = target(itinerary, itemId);
        Itinerary.Day day = itinerary.days().get(found.day());
        date(day);
        TransportShift.Kind kind = kind(p.kind());
        boolean nextDay = Boolean.TRUE.equals(p.nextDay());
        Itinerary.Item old = found.item();
        Itinerary.Item fresh = new Itinerary.Item(old.id(), p.depTime(), nextDay ? "23:59" : p.arrTime(), "TRANSPORT",
                name(kind, p, nextDay), null, note(p), p.price(), p.url(), null);
        TransportShift.Result r = TransportShift.apply(day.items(), legs(day), old.id(), fresh, kind, nextDay, fixed(itinerary));
        // 被挤掉的饭、原来没空现在空出来的饭，保存后按新时间补一家；用户自己删掉的饭（原来就有空档）不补
        boolean sleptHere = itinerary.stays() != null && itinerary.stays().stream()
                .anyMatch(st -> st.covers(day.date()) && !day.date().equals(st.checkIn()));
        List<String> notes = new ArrayList<>(r.notes());
        Set<TripEditor.Meal> refill = EnumSet.noneOf(TripEditor.Meal.class);
        for (TripEditor.Meal meal : TripEditor.Meal.values()) {
            boolean had = day.items().stream().anyMatch(meal::holds);
            boolean has = r.items().stream().anyMatch(meal::holds);
            boolean room = TripEditor.mealGap(r.items(), meal, sleptHere) != null;
            boolean roomBefore = TripEditor.mealGap(day.items(), meal, sleptHere) != null;
            if (had && !has) {
                notes.add(room ? meal.label + "推出了饭点，保存后按新时间就近补一家" : "这天没空吃" + meal.label + "了，路上记得备点吃的");
            } else if (!had && room && !roomBefore) {
                notes.add("空出了" + meal.label + "的时间，保存后就近补一家");
            }
            if (room && (had && !has || !had && !roomBefore)) {
                refill.add(meal);
            }
        }
        notes.add("这一步只改行程，不会帮你买票；买好后回来点\"标记已预约\"");
        Preview preview = new Preview(found.day() + 1, detail.version().getVersion(), fresh, old.name(),
                old.start() + (old.end() == null ? "" : "–" + old.end()), r.moved(), r.dropped(), r.conflicts(), notes);
        return new Plan(preview, r.items(), refill);
    }

    /** 交通项的名称："高铁 G818 深圳北 → 洛阳龙门"、"南方航空 CZ3363 广州白云 → 洛阳北郊" */
    private static String name(TransportShift.Kind kind, Pick p, boolean nextDay) {
        String head = kind == TransportShift.Kind.TRAIN
                ? (p.no().matches("[GC].*") ? "高铁" : p.no().startsWith("D") ? "动车" : "火车")
                : p.carrier() == null ? "航班" : p.carrier();
        String name = head + " " + p.no() + " " + Objects.toString(p.depStation(), "").replaceAll("\\s+", "") + " → "
                + Objects.toString(p.arrStation(), "").replaceAll("\\s+", "")
                + (nextDay ? "（" + arrivalDay(p) + " " + p.arrTime() + " 到）" : "");
        return cut(name.trim(), 100);
    }

    /** 跨天到的是"次日"还是"第 3 天"（慢车可能跑一天多） */
    private static String arrivalDay(Pick p) {
        LocalTime d = TransportShift.time(p.depTime());
        int days = p.minutes() == null ? 1 : Math.max(1, (d.getHour() * 60 + d.getMinute() + p.minutes()) / (24 * 60));
        return days == 1 ? "次日" : "第 " + (days + 1) + " 天";
    }

    private static String note(Pick p) {
        String price = p.price() == null ? "" : Objects.toString(p.platform(), "") + " ¥" + p.price()
                + (p.seat() == null ? "" : "（" + p.seat() + "）") + "，";
        return price + LocalDate.now() + " 查询，价格以平台为准；买好后回来标记已预约";
    }

    /** 检查页面传来的班次：车次号、航班号、时间格式，文字截短，链接只收 http(s) */
    private static Pick clean(Pick p) {
        if (p == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "没选班次");
        }
        TransportShift.Kind kind = kind(p.kind());
        String no = p.no() == null ? "" : p.no().trim().toUpperCase();
        if (!(kind == TransportShift.Kind.TRAIN ? TRAIN_NO : FLIGHT_NO).matcher(no).matches()) {
            throw new BizException(ErrorCode.BAD_REQUEST, kind == TransportShift.Kind.TRAIN ? "车次号不对" : "航班号不对");
        }
        if (p.depTime() == null || p.arrTime() == null || !HHMM.matcher(p.depTime()).matches()
                || !HHMM.matcher(p.arrTime()).matches()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "出发到达时间不对");
        }
        Integer price = p.price() == null || p.price() < 0 || p.price() > 100000 ? null : p.price();
        Integer minutes = p.minutes() == null || p.minutes() <= 0 || p.minutes() > 7 * 24 * 60 ? null : p.minutes();
        return new Pick(kind.name(), no, cut(p.carrier(), 20), pad(p.depTime()), pad(p.arrTime()), cut(p.depStation(), 30),
                cut(p.arrStation(), 30), minutes, price, cut(p.seat(), 10), cut(p.platform(), 10), safeUrl(p.url()), p.nextDay());
    }

    private static TransportShift.Kind kind(String name) {
        try {
            return TransportShift.Kind.valueOf(name == null ? "" : name.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "交通方式只能是 TRAIN 或 FLIGHT");
        }
    }

    private record Found(int day, Itinerary.Item item) {
    }

    /** 找到要换的交通项：必须是城际交通，保留或已预约的先取消才能换 */
    private static Found target(Itinerary itinerary, String itemId) {
        for (int d = 0; d < itinerary.days().size(); d++) {
            for (Itinerary.Item i : itinerary.days().get(d).items()) {
                if (!i.id().equals(itemId)) {
                    continue;
                }
                if (!"TRANSPORT".equals(i.type()) || i.name() == null || !TransportShift.timed(i.start())
                        || kindOf(i.name()) == null && !INTERCITY.matcher(i.name()).find()) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "只有高铁、火车、飞机这类大交通能这样换");
                }
                if (Boolean.TRUE.equals(i.locked()) || itinerary.isBooked(i.id())) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "「" + i.name() + "」"
                            + (itinerary.isBooked(i.id()) ? "已预约" : "你设了保留") + "，先取消再换");
                }
                return new Found(d, i);
            }
        }
        throw BizException.notFound("这项安排");
    }

    private static LocalDate date(Itinerary.Day day) {
        LocalDate date;
        try {
            date = LocalDate.parse(day.date());
        } catch (RuntimeException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "这一天还没定日期，先在行程里定好出发日期");
        }
        if (date.isBefore(LocalDate.now())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "这一天已经过去了");
        }
        return date;
    }

    /** 这天相邻两项之间的路上分钟数，键是"起点 id>终点 id" */
    private static Map<String, Integer> legs(Itinerary.Day day) {
        Map<String, Integer> out = new java.util.HashMap<>();
        for (Itinerary.Leg leg : day.legs() == null ? List.<Itinerary.Leg>of() : day.legs()) {
            out.putIfAbsent(leg.from() + ">" + leg.to(), leg.minutes());
        }
        return out;
    }

    private static Predicate<Itinerary.Item> fixed(Itinerary itinerary) {
        return i -> Boolean.TRUE.equals(i.locked()) || itinerary.isBooked(i.id());
    }

    /**
     * 这段交通从哪个城市到哪个城市：名称里"出发 → 到达"两头，哪头写了行程的出发城市或目的地就用那个城市；
     * 认不出来时，第一天第一段交通按"出发城市 → 目的地"，最后一天最后一段按"目的地 → 出发城市"；
     * 还不行就用名称里的站名（去掉"站""机场"这类后缀）。
     */
    static String[] route(Trip trip, Itinerary itinerary, int dayIndex, Itinerary.Item item) {
        String home = city(trip.getOrigin());
        String away = city(trip.getDestination());
        String[] ends = ends(item.name());
        String from = ends == null ? null : match(ends[0], home, away);
        String to = ends == null ? null : match(ends[1], home, away);
        List<Itinerary.Item> transports = itinerary.days().get(dayIndex).items().stream()
                .filter(i -> "TRANSPORT".equals(i.type()) && kindOf(i.name()) != null).toList();
        boolean firstLeg = dayIndex == 0 && !transports.isEmpty() && transports.get(0).id().equals(item.id());
        boolean lastLeg = dayIndex == itinerary.days().size() - 1 && !transports.isEmpty()
                && transports.get(transports.size() - 1).id().equals(item.id());
        if (from == null) {
            from = firstLeg && home != null ? home : lastLeg && away != null ? away : ends == null ? null : station(ends[0]);
        }
        if (to == null) {
            to = firstLeg && away != null ? away : lastLeg && home != null ? home : ends == null ? null : station(ends[1]);
        }
        if (from == null || to == null || from.isBlank() || to.isBlank() || from.equals(to)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "没认出这段交通从哪到哪，可以在对话里让星络换");
        }
        return new String[]{from, to};
    }

    /** 名称里箭头两边的站名（去掉前面的车次号、航班号和"高铁"这类词，后面的括号说明） */
    static String[] ends(String name) {
        if (name == null) {
            return null;
        }
        String[] parts = ARROW.split(name.replaceAll("[（(].*?[）)]", " ").trim(), 2);
        if (parts.length < 2) {
            return null;
        }
        String[] left = parts[0].trim().split("\\s+");
        String[] right = parts[1].trim().split("\\s+");
        String a = left[left.length - 1];
        String b = right[0];
        return a.isBlank() || b.isBlank() ? null : new String[]{a, b};
    }

    /** 站名里写了出发城市或目的地就返回那个城市 */
    private static String match(String end, String home, String away) {
        if (home != null && end.contains(home)) {
            return home;
        }
        if (away != null && end.contains(away)) {
            return away;
        }
        return null;
    }

    /** "深圳北站" → "深圳北"，"广州白云国际机场T2" → "广州白云" */
    private static String station(String end) {
        return end.replaceAll("(国际)?机场.*$", "").replaceAll("T\\d$", "").replaceAll("站$", "").trim();
    }

    /** 行程上写的城市："深圳·梧桐山" → "深圳"，"洛阳市" → "洛阳" */
    private static String city(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        String c = s.replaceAll("[(（].*?[)）]", "").trim().split("[·・,，、/\\s]")[0].replaceAll("市$", "");
        return c.isBlank() ? null : c;
    }

    private static String safeUrl(String url) {
        return url == null || !url.matches("https?://\\S{1,500}") ? null : url;
    }

    private static String pad(String hhmm) {
        return hhmm != null && hhmm.length() == 4 ? "0" + hhmm : hhmm;
    }

    private static String cut(String s, int max) {
        return s == null ? null : s.length() > max ? s.substring(0, max) : s;
    }
}
