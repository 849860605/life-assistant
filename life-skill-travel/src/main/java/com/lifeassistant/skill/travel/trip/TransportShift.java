package com.lifeassistant.skill.travel.trip;

import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * 换交通后当天其他安排怎么跟着动（自动顺延，不走模型）：
 * 交通后面的安排：到站后高铁留 30 分钟、飞机留 1 小时出站，赶不上就整体往后推，两项之间只留路上的时间
 * （有高德路程按路程、至少 15 分钟，没有最多留 30 分钟；原来就挨得更紧的照原来）；
 * 早到了不往前拉（多出来的时间留给用户）。推到 23:00 以后的、午饭晚饭推出饭点的，算排不下，去掉。
 * 交通前面的安排：发车前 1 小时、起飞前 2 小时要结束，来不及就往前挪，最多提前 1 小时（景点多半还没开门），
 * 要提前更多或挪到 7:00 以前的去掉。
 * 用户保留或已预约的项一律不动，对不上就报冲突。次日才到的，当天后面的安排都排不下。
 */
public final class TransportShift {

    private TransportShift() {
    }

    /** 交通方式：高铁火车、飞机 */
    enum Kind {
        TRAIN(30, 60), FLIGHT(60, 120);

        /** 到站后出站要留多久 */
        final int arriveBuffer;
        /** 出发前要提前多久结束别的安排 */
        final int leaveBuffer;

        Kind(int arriveBuffer, int leaveBuffer) {
            this.arriveBuffer = arriveBuffer;
            this.leaveBuffer = leaveBuffer;
        }
    }

    /** 当天最晚、最早能排到几点 */
    static final LocalTime LATEST = LocalTime.of(23, 0);
    static final LocalTime EARLIEST = LocalTime.of(7, 0);
    /** 出发前的安排最多往前挪多少分钟 */
    static final int MAX_EARLIER = 60;
    /** 当天第一件事就是出发时，早于这个时间出门要提醒 */
    static final LocalTime EARLY_DOOR = LocalTime.of(6, 30);
    private static final Pattern HHMM = Pattern.compile("\\d{1,2}:\\d{2}");

    /** 挪了时间的一项：原来几点开始、现在几点开始 */
    public record Moved(String id, String name, String from, String to) {
    }

    /** 排不下去掉的一项和原因 */
    public record Dropped(String id, String name, String reason) {
    }

    /** 保留或已预约、不能动但时间对不上的一项 */
    public record Conflict(String id, String name, String problem) {
    }

    /** 顺延的结果：items 是这天新的安排（按时间排好）；notes 是要用户留意的地方（比如几点就得出门） */
    record Result(List<Itinerary.Item> items, List<Moved> moved, List<Dropped> dropped, List<Conflict> conflicts,
                  List<String> notes) {

        /** 给候选列表用的一句话和语气：ok 不用动，warn 要挪，bad 有排不下或冲突 */
        String tone() {
            return !dropped.isEmpty() || !conflicts.isEmpty() ? "bad" : moved.isEmpty() ? "ok" : "warn";
        }

        String summary() {
            if (!conflicts.isEmpty()) {
                return "和「" + conflicts.get(0).name() + "」时间冲突" + more(conflicts.size());
            }
            if (!dropped.isEmpty()) {
                return "「" + dropped.get(0).name() + "」排不下" + more(dropped.size());
            }
            if (!moved.isEmpty()) {
                Moved m = moved.get(0);
                return "「" + m.name() + "」挪到 " + m.to() + more(moved.size());
            }
            return "其他安排不用动";
        }

        private static String more(int n) {
            return n > 1 ? " 等 " + n + " 项" : "";
        }
    }

    /**
     * 把 targetId 那项换成 fresh（时间是新的发车、到达时间），按上面的规则顺延当天其他安排。
     * nextDay 表示次日才到；fixed 判断一项是不是用户保留或已预约的。
     */
    static Result apply(List<Itinerary.Item> dayItems, String targetId, Itinerary.Item fresh, Kind kind, boolean nextDay,
                        Predicate<Itinerary.Item> fixed) {
        return apply(dayItems, java.util.Map.of(), targetId, fresh, kind, nextDay, fixed);
    }

    /** 同上，legs 是这天相邻两项之间的路上分钟数，键是"起点 id>终点 id"（见 Itinerary.Leg）。 */
    static Result apply(List<Itinerary.Item> dayItems, java.util.Map<String, Integer> legs, String targetId,
                        Itinerary.Item fresh, Kind kind, boolean nextDay, Predicate<Itinerary.Item> fixed) {
        List<Itinerary.Item> timed = dayItems.stream().filter(i -> timed(i.start()))
                .sorted(Comparator.comparing(i -> time(i.start()))).toList();
        List<Itinerary.Item> untimed = dayItems.stream().filter(i -> !timed(i.start())).toList();
        int at = -1;
        for (int k = 0; k < timed.size(); k++) {
            if (timed.get(k).id().equals(targetId)) {
                at = k;
            }
        }
        if (at < 0) {
            throw new IllegalArgumentException("这一天没有这项交通");
        }
        Itinerary.Item old = timed.get(at);
        LocalTime dep = time(fresh.start());
        LocalTime arr = nextDay ? LocalTime.of(23, 59) : time(fresh.end());
        List<Moved> moved = new ArrayList<>();
        List<Dropped> dropped = new ArrayList<>();
        List<Conflict> conflicts = new ArrayList<>();
        List<String> notes = new ArrayList<>();

        // 前面的安排：从后往前，每项要在下一项开始前（保持原来的间隔）、发车前留够时间结束
        List<Itinerary.Item> before = new ArrayList<>();
        LocalTime nextNew = dep;
        LocalTime nextOld = time(old.start());
        String nextId = old.id();
        LocalTime limit = minus(dep, kind.leaveBuffer);
        for (int k = at - 1; k >= 0; k--) {
            Itinerary.Item i = timed.get(k);
            LocalTime s = time(i.start());
            LocalTime e = endOf(i);
            long gap = travel(legs, i.id(), nextId, minutes(e, nextOld));
            LocalTime bound = earlier(minus(nextNew, gap), limit);
            nextOld = s;
            if (!e.isAfter(bound)) {
                before.add(0, i);
                nextNew = s;
                nextId = i.id();
                continue;
            }
            if (fixed.test(i)) {
                conflicts.add(new Conflict(i.id(), i.name(), "要在 " + bound + " 前结束才赶得上，可它到 " + e + " 才结束"));
                before.add(0, i);
                nextNew = s;
                nextId = i.id();
                continue;
            }
            long length = Math.max(0, minutes(s, e));
            LocalTime newStart = minus(bound, length);
            String reason = newStart.isBefore(EARLIEST) || newStart.isAfter(bound)
                    || minutes(newStart, s) > MAX_EARLIER ? "出发前来不及"
                    : outOfMeal(i, newStart) ? "挪出了饭点" : null;
            if (reason != null) {
                dropped.add(new Dropped(i.id(), i.name(), reason));
                continue;
            }
            before.add(0, retimed(i, newStart, i.end() == null ? null : bound));
            moved.add(new Moved(i.id(), i.name(), i.start(), newStart.toString()));
            nextNew = newStart;
            nextId = i.id();
        }

        // 后面的安排：从前往后，每项不早于"到站 + 出站时间"、也不早于上一项结束 + 原来的间隔
        List<Itinerary.Item> after = new ArrayList<>();
        LocalTime ready = nextDay ? null : plus(arr, kind.arriveBuffer);
        LocalTime prevNew = arr;
        LocalTime prevOld = endOf(old);
        String prevId = old.id();
        for (int k = at + 1; k < timed.size(); k++) {
            Itinerary.Item i = timed.get(k);
            LocalTime s = time(i.start());
            LocalTime e = endOf(i);
            if (nextDay) {
                if (fixed.test(i)) {
                    conflicts.add(new Conflict(i.id(), i.name(), "次日才到，当天赶不上"));
                    after.add(i);
                } else {
                    dropped.add(new Dropped(i.id(), i.name(), "次日才到"));
                }
                continue;
            }
            long gap = travel(legs, prevId, i.id(), minutes(prevOld, s));
            LocalTime need = later(plus(prevNew, gap), ready);
            prevOld = e;
            if (!s.isBefore(need)) {
                after.add(i);
                prevNew = e;
                prevId = i.id();
                continue;
            }
            if (fixed.test(i)) {
                conflicts.add(new Conflict(i.id(), i.name(), "最早 " + need + " 才能到，赶不上 " + i.start() + " 开始"));
                after.add(i);
                prevNew = later(prevNew, e);
                prevId = i.id();
                continue;
            }
            long length = Math.max(0, minutes(s, e));
            LocalTime newEnd = plus(need, length);
            boolean wraps = newEnd.isBefore(need) || need.isBefore(arr);
            boolean hotel = "HOTEL".equals(i.type());
            String reason = wraps || !hotel && newEnd.isAfter(LATEST) ? "推到太晚了"
                    : outOfMeal(i, need) ? "推出了饭点" : null;
            if (reason != null) {
                dropped.add(new Dropped(i.id(), i.name(), reason));
                continue;
            }
            after.add(retimed(i, need, i.end() == null ? null : newEnd));
            moved.add(new Moved(i.id(), i.name(), i.start(), need.toString()));
            prevNew = newEnd;
            prevId = i.id();
        }

        if (before.isEmpty() && at == 0) {
            LocalTime door = minus(dep, kind.leaveBuffer);
            if (door.isBefore(EARLY_DOOR) && !door.isAfter(dep)) {
                notes.add("要 " + door + " 左右出门，算上去" + (kind == Kind.FLIGHT ? "机场" : "车站") + "的路");
            }
        }
        if (nextDay) {
            notes.add("要过了今天才到，之后几天的安排没有跟着改，记得检查");
        }

        List<Itinerary.Item> items = new ArrayList<>(before);
        items.add(fresh);
        items.addAll(after);
        items.sort(Comparator.comparing(i -> time(i.start())));
        items.addAll(untimed);
        return new Result(items, moved, dropped, conflicts, notes);
    }

    /** 挪动时两项之间留多久：有路程按路程（至少 15 分钟），没有最多 30 分钟；原来挨得更紧的照原来 */
    private static long travel(java.util.Map<String, Integer> legs, String from, String to, long original) {
        Integer leg = legs.get(from + ">" + to);
        long allowed = leg != null ? Math.max(leg, 15) : 30;
        return Math.max(0, Math.min(original, allowed));
    }

    /** 吃饭的项挪到 at 开始后，还在不在原来那顿的饭点里 */
    private static boolean outOfMeal(Itinerary.Item i, LocalTime at) {
        for (TripEditor.Meal meal : TripEditor.Meal.values()) {
            if (meal.holds(i)) {
                return at.isBefore(meal.from) || !at.isBefore(meal.to);
            }
        }
        return false;
    }

    private static Itinerary.Item retimed(Itinerary.Item i, LocalTime start, LocalTime end) {
        return new Itinerary.Item(i.id(), start.toString(), end == null ? null : end.toString(), i.type(), i.name(),
                i.address(), i.note(), i.cost(), i.url(), i.locked(), i.poiId(), i.lng(), i.lat(), i.photo(), i.rating());
    }

    /** 一项的结束时间，没写结束按开始算 */
    private static LocalTime endOf(Itinerary.Item i) {
        return timed(i.end()) && !time(i.end()).isBefore(time(i.start())) ? time(i.end()) : time(i.start());
    }

    static boolean timed(String hhmm) {
        return hhmm != null && HHMM.matcher(hhmm).matches();
    }

    static LocalTime time(String hhmm) {
        return LocalTime.parse(hhmm.length() == 4 ? "0" + hhmm : hhmm);
    }

    private static long minutes(LocalTime a, LocalTime b) {
        return Duration.between(a, b).toMinutes();
    }

    /** 加分钟，过了午夜就停在 23:59（不绕回凌晨） */
    private static LocalTime plus(LocalTime t, long minutes) {
        LocalTime r = t.plusMinutes(minutes);
        return r.isBefore(t) ? LocalTime.of(23, 59) : r;
    }

    /** 减分钟，早于 0 点就停在 00:00 */
    private static LocalTime minus(LocalTime t, long minutes) {
        LocalTime r = t.minusMinutes(minutes);
        return r.isAfter(t) ? LocalTime.MIDNIGHT : r;
    }

    private static LocalTime later(LocalTime a, LocalTime b) {
        return b == null || a.isAfter(b) ? a : b;
    }

    private static LocalTime earlier(LocalTime a, LocalTime b) {
        return a.isBefore(b) ? a : b;
    }
}
