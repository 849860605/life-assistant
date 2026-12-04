package com.lifeassistant.skill.travel.hotel;

import lombok.extern.slf4j.Slf4j;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeassistant.core.audit.CallRecorder;
import com.lifeassistant.core.card.CardHub;
import com.lifeassistant.core.mcp.McpServerRegistry;
import com.lifeassistant.core.place.AmapPlaceService;
import com.lifeassistant.skill.travel.trip.QuickPriceSettings;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 多平台比价：同时向携程、美团、飞猪等已配置的平台查价。
 * findAndCompareHotels 在一个工具里完成"RollingGo 找候选 + 按网上口碑重排 + 各平台并行查价"，比模型分两轮调用少一次往返。
 */
@Slf4j
@Component
public class HotelPriceTools {

    private static final int MAX_HOTELS = 5;
    private static final int DEFAULT_CANDIDATES = 4;
    /** 向 RollingGo 要这么多家候选再重排（它一次最多给 10 家） */
    private static final int POOL = 10;
    /** 整体最多等这么久，慢的平台超时记为失败 */
    private static final long DEADLINE_SECONDS = 60;

    private final List<HotelPriceSource> sources;
    private final McpServerRegistry mcpServers;
    private final ObjectMapper objectMapper;
    private final CallRecorder recorder;
    private final CardHub cards;
    private final HotelQuoteBook quoteBook;
    private final HotelRanker ranker;
    private final AmapPlaceService places;
    /** 这一轮的状态：规划时不做多平台比价 */
    private final com.lifeassistant.core.conversation.TurnFlags turnFlags;
    /** 快速选酒店的参考价用哪家（后台设置） */
    private final QuickPriceSettings quickPrice;
    /** 对话里完整比价扣积分 */
    private final com.lifeassistant.core.member.TurnBilling billing;

    public HotelPriceTools(List<HotelPriceSource> sources, McpServerRegistry mcpServers, ObjectMapper objectMapper,
                           CallRecorder recorder, CardHub cards, HotelQuoteBook quoteBook, HotelRanker ranker,
                           AmapPlaceService places, QuickPriceSettings quickPrice,
                           com.lifeassistant.core.conversation.TurnFlags turnFlags,
                           com.lifeassistant.core.member.TurnBilling billing) {
        this.billing = billing;
        this.quickPrice = quickPrice;
        this.turnFlags = turnFlags;
        this.sources = sources;
        this.mcpServers = mcpServers;
        this.objectMapper = objectMapper;
        this.recorder = recorder;
        this.cards = cards;
        this.quoteBook = quoteBook;
        this.ranker = ranker;
        this.places = places;
    }

    /**
     * 按地点找候选酒店，按网上口碑（和用户要求）重排后取前几家，再一次完成多平台比价；
     * RollingGo 没配置时提示改用地图找酒店再 compareHotelPrices。
     */
    @Tool(description = """
            按地点找酒店并一次完成多平台比价（RollingGo、飞猪、携程、美团）。用户要"某地附近的酒店比价"时优先用这个，
            一次调用就够，不用先 searchHotels 再 compareHotelPrices。候选已经按网上口碑（美团评分按评价条数加权、高德评分）
            和用户要求排好序，results 的顺序就是推荐顺序，每家带 review（口碑分、出处、住客评价亮点、和要求的匹配情况）。
            返回每家酒店各平台的每晚价格、口径和预订链接。查一次要半分钟到一分钟，页面上会实时显示查到第几家，
            调用前用一句话告诉用户正在比价，不用说要多久。""")
    public Map<String, Object> findAndCompareHotels(
            @ToolParam(description = "地点：酒店名、地铁站、景点、区县等，位置或区县后面空格加城市，如：后海地铁站 深圳") String place,
            @ToolParam(description = "地点类型：城市、机场、景点、火车站、地铁站、酒店、区/县、详细地址") String placeType,
            @ToolParam(description = "城市，例如：深圳") String city,
            @ToolParam(description = "入住日期 yyyy-MM-dd") String checkIn,
            @ToolParam(description = "离店日期 yyyy-MM-dd") String checkOut,
            @ToolParam(description = "每晚预算上限（元），没有就不填", required = false) Double maxPrice,
            @ToolParam(description = "最低星级，如 4；没有要求就不填", required = false) Double minStar,
            @ToolParam(description = "候选酒店数量，默认 4，最多 5", required = false) Integer count,
            @ToolParam(description = "用户对住宿提过的要求，用顿号分开，例如：安静、房间有窗、早餐好、适合带娃；没提过就不填",
                    required = false) String needs) {        if (turnFlags.planningOnly()) {
            return Map.of("skipped", "规划完整行程时不做多平台比价：用 quickHotels 的结果挑一家写进行程，其他平台的价格保存后后台补。");
        }
        String noCredit = billing.compare();
        if (noCredit != null) {
            return Map.of("error", noCredit);
        }

        CardHub.Tracker progress = cards.track("查询酒店并比价");
        Map<String, Object> response = null;
        try {
            response = findAndCompare(place, placeType, city, checkIn, checkOut, maxPrice, minStar, count, needs, progress);
        } finally {
            // 没查到任何酒店（出错或异常）时这一轮的比价积分会退回
            billing.compareFinished(response != null && !response.containsKey("error")
                    && response.get("results") instanceof List<?> l && !l.isEmpty());
        }
        progress.finish(response.containsKey("error") ? "没查成：" + response.get("error")
                : "比价完成，按口碑选出 " + ((List<?>) response.get("results")).size() + " 家");
        return response;
    }

    /** findAndCompareHotels 的实际步骤，每一步往 progress 里报进度。 */
    private Map<String, Object> findAndCompare(String place, String placeType, String city, String checkIn,
                                               String checkOut, Double maxPrice, Double minStar, Integer count,
                                               String needs, CardHub.Tracker progress) {
        LocalDate in = date(checkIn);
        LocalDate out = date(checkOut);
        Optional<ToolCallback> search = mcpServers.tool("rollinggo", "searchHotels");
        if (search.isEmpty()) {
            return Map.of("error", "RollingGo 没有配置，改用地图工具找酒店，再用 compareHotelPrices 比价");
        }
        int size = Math.min(count == null ? DEFAULT_CANDIDATES : count, MAX_HOTELS);
        Map<String, HotelPriceSource.Quote> rollingGo = new LinkedHashMap<>();
        List<HotelRanker.Candidate> candidates = new ArrayList<>();
        progress.update("搜索 " + place + " 附近的酒店");
        try {
            String args = searchArgs(place, placeType, in, out, maxPrice, minStar, POOL);
            JsonNode list = unwrap(recorder.platform("RollingGo", args, () -> search.get().call(args)))
                    .path("hotelInformationList");
            for (JsonNode hotel : list) {
                String name = hotel.path("name").asText();
                if (name.isBlank() || rollingGo.containsKey(name)) {
                    continue;
                }
                JsonNode price = hotel.path("price");
                rollingGo.put(name, HotelPriceSource.Quote.ok("RollingGo",
                        price.path("hasPrice").asBoolean() ? (int) Math.round(price.path("lowestPrice").asDouble()) : null,
                        "实时可订价", hotel.path("bookingUrl").asText(null), name, List.of(),
                        "星级 " + hotel.path("starRating").asText("?") + "，距离 " + hotel.path("distanceInMeters").asText("?") + " 米"));
                List<String> tags = new ArrayList<>();
                hotel.path("tags").forEach(t -> tags.add(t.asText()));
                candidates.add(new HotelRanker.Candidate(name,
                        hotel.path("distanceInMeters").isNumber() ? hotel.path("distanceInMeters").asInt() : null,
                        tags, hotel.path("starRating").asText(null)));
            }
        } catch (RuntimeException e) {
            return Map.of("error", "RollingGo 搜索失败：" + e.getMessage());
        }
        if (candidates.isEmpty()) {
            return Map.of("error", "这个地点附近没搜到符合条件的酒店，放宽预算或星级再试");
        }
        List<HotelRanker.Ranked> top = ranker.rank(candidates, city, needs, progress).stream().limit(size).toList();
        List<String> names = top.stream().map(r -> r.hotel().name()).toList();
        Map<String, Map<String, Object>> extras = new LinkedHashMap<>();
        top.forEach(r -> extras.put(r.hotel().name(), Map.of("review", reviewView(r))));
        Map<String, Object> response = quoteAll(names, city, in, out, names.stream().map(rollingGo::get).toList(), extras,
                progress);
        response.put("ranking", "从 RollingGo 的 " + candidates.size() + " 家候选里按网上口碑"
                + (needs == null || needs.isBlank() ? "" : "和用户要求（" + needs + "）") + "排序后取前 " + names.size()
                + " 家；价格不参与排序。推荐时按这个顺序，说依据要引用 review 里的出处和亮点，不要自己编评分。");
        return response;
    }

    /** 快速选酒店给模型的家数 */
    private static final int QUICK_HOTELS = 3;
    /** 快速选酒店时查高德评分最多等这么久 */
    private static final long QUICK_RATING_SECONDS = 5;

    /**
     * 规划行程时的快速选酒店：RollingGo 找候选（自带实时价），并行查高德评分，按评分、要求匹配和价格挑前三家；
     * 后台把参考价设成别的平台时，再用那一家给这三家并行报价（报不出来的保留 RollingGo 的价）。
     * 不查美团口碑、不跨平台比价、不发卡片。选中的写进行程后，后台再补其他平台的价格。
     */
    @Tool(description = """
            规划完整行程时选住宿用这个：几秒出结果，不出比价卡片。按城市或片区找酒店，返回前三家（名称、每晚价格、高德评分、
            星级、距离），从里面挑一家写进 saveTripPlan 的 stays（酒店名原样用），价格和链接后端会自动带上，
            其他平台的价格行程生成后后台补。多个城市各调一次，可以和机票、天气一起并行调用。
            用户单独问某地酒店价格、要换酒店、要更便宜的、或者说要全部比好价时，用 findAndCompareHotels。""")
    public Map<String, Object> quickHotels(
            @ToolParam(description = "片区或地标，后面空格加城市，如：乌布皇宫 巴厘岛、西湖 杭州") String place,
            @ToolParam(description = "地点类型：城市、景点、地铁站、区/县、详细地址") String placeType,
            @ToolParam(description = "城市，例如：杭州") String city,
            @ToolParam(description = "入住日期 yyyy-MM-dd") String checkIn,
            @ToolParam(description = "离店日期 yyyy-MM-dd") String checkOut,
            @ToolParam(description = "每晚预算上限（元），没有就不填", required = false) Double maxPrice,
            @ToolParam(description = "用户对住宿提过的要求，用顿号分开，例如：安静、早餐好；没提过就不填", required = false)
            String needs) {
        turnFlags.mark(com.lifeassistant.core.conversation.TurnFlags.PLANNING);
        LocalDate in = date(checkIn);
        LocalDate out = date(checkOut);
        Optional<ToolCallback> search = mcpServers.tool("rollinggo", "searchHotels");
        if (search.isEmpty()) {
            return Map.of("error", "RollingGo 没有配置，改用 findAndCompareHotels");
        }
        List<QuickHotel> found = new ArrayList<>();
        try {
            String args = searchArgs(place, placeType, in, out, maxPrice, null, POOL);
            JsonNode list = unwrap(recorder.platform("RollingGo", args, () -> search.get().call(args)))
                    .path("hotelInformationList");
            for (JsonNode hotel : list) {
                String name = hotel.path("name").asText();
                if (name.isBlank() || found.stream().anyMatch(h -> h.name().equals(name))) {
                    continue;
                }
                JsonNode price = hotel.path("price");
                List<String> tags = new ArrayList<>();
                hotel.path("tags").forEach(t -> tags.add(t.asText()));
                found.add(new QuickHotel(name,
                        price.path("hasPrice").asBoolean() ? (int) Math.round(price.path("lowestPrice").asDouble()) : null,
                        hotel.path("bookingUrl").asText(null), hotel.path("starRating").asText(null),
                        hotel.path("distanceInMeters").isNumber() ? hotel.path("distanceInMeters").asInt() : null, tags,
                        null));
            }
        } catch (RuntimeException e) {
            return Map.of("error", "RollingGo 搜索失败：" + e.getMessage() + "，改用 findAndCompareHotels");
        }
        if (found.isEmpty()) {
            return Map.of("error", "这个片区没搜到符合条件的酒店，换个片区或放宽预算再试");
        }
        List<QuickHotel> top = rankQuick(withRatings(found, city), needs, maxPrice).stream().limit(QUICK_HOTELS).toList();
        // 参考价：默认 RollingGo 自带的；后台设成别的平台时用那一家报价
        String refPlatform = quickPrice.hotelPlatform();
        HotelPriceSource ref = QuickPriceSettings.ROLLINGGO.equals(refPlatform) ? null
                : sources.stream().filter(s -> s.platform().equals(refPlatform) && s.available()).findFirst().orElse(null);
        Map<String, HotelPriceSource.Quote> refQuotes = ref == null ? Map.of() : quoteEach(ref, top, city, in, out);
        List<HotelQuoteBook.Entry> entries = new ArrayList<>();
        List<Map<String, Object>> hotels = new ArrayList<>();
        for (QuickHotel h : top) {
            HotelPriceSource.Quote q = refQuotes.get(h.name());
            boolean useRef = q != null && q.price() != null;
            HotelPriceSource.Quote quote = useRef ? q
                    : HotelPriceSource.Quote.ok("RollingGo", h.price(), "实时可订价", h.url(), h.name(), List.of(), null);
            entries.add(new HotelQuoteBook.Entry(h.name(), List.of(quote)));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", h.name());
            m.put("pricePerNight", quote.price() == null ? "暂无价格" : quote.price());
            m.put("priceFrom", quote.platform());
            m.put("amapRating", h.rating() == null ? "暂无" : h.rating());
            m.put("star", h.star());
            m.put("distanceMeters", h.distance());
            if (!h.tags().isEmpty()) {
                m.put("tags", h.tags().stream().limit(4).toList());
            }
            hotels.add(m);
        }
        CallRecorder.Scope scope = CallRecorder.current();
        quoteBook.record(scope == null ? null : scope.conversationId(), new HotelQuoteBook.Comparison(city,
                String.valueOf(in), String.valueOf(out), CardHub.now(), entries));
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("hotels", hotels);
        response.put("note", "价格只来自一家平台（见 priceFrom），是参考价；写进行程后后台会补其他平台的价格，用户可以在行程里换");
        return response;
    }

    /** 快速选酒店的一家候选：rating 是高德评分（查不到为空）。 */
    record QuickHotel(String name, Integer price, String url, String star, Integer distance, List<String> tags,
                      Double rating) {
    }

    /** 用一家平台给几家酒店并行报价，最多等几秒；报不出来的不在结果里。 */
    private Map<String, HotelPriceSource.Quote> quoteEach(HotelPriceSource source, List<QuickHotel> hotels, String city,
                                                          LocalDate in, LocalDate out) {
        Map<String, HotelPriceSource.Quote> result = new java.util.concurrent.ConcurrentHashMap<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = hotels.stream().map(h -> executor.submit(() -> {
                HotelPriceSource.Quote q = source.quote(h.name(), city, in, out);
                if (q != null && q.price() != null) {
                    result.put(h.name(), q);
                }
            })).collect(java.util.stream.Collectors.toList());
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(QUICK_RATING_SECONDS + 3);
            for (Future<?> f : futures) {
                try {
                    f.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                } catch (Exception e) {
                    f.cancel(true);
                }
            }
        }
        return result;
    }

    /** 并行查高德评分，最多等几秒，查不到的评分留空。 */
    private List<QuickHotel> withRatings(List<QuickHotel> hotels, String city) {
        List<QuickHotel> out = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Double>> futures = hotels.stream().map(h -> executor.submit(() -> places.find(h.name(), city)
                    .map(AmapPlaceService.Place::rating).filter(r -> r > 0).orElse(null))).toList();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(QUICK_RATING_SECONDS);
            for (int i = 0; i < hotels.size(); i++) {
                QuickHotel h = hotels.get(i);
                Double rating = null;
                try {
                    rating = futures.get(i).get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (Exception e) {
                    futures.get(i).cancel(true);
                }
                out.add(new QuickHotel(h.name(), h.price(), h.url(), h.star(), h.distance(), h.tags(), rating));
            }
            executor.shutdownNow();
        }
        return out;
    }

    /**
     * 快速选酒店的排序：有价格且不超预算的在前，再按高德评分（没有按 4.0 算）加上标签里命中要求的个数（每个 0.1），
     * 同分便宜的在前。
     */
    static List<QuickHotel> rankQuick(List<QuickHotel> hotels, String needs, Double maxPrice) {
        List<String> wants = needs == null ? List.of() : java.util.Arrays.stream(needs.split("[、,，\\s]+"))
                .map(String::trim).filter(w -> w.length() >= 2).toList();
        java.util.function.ToDoubleFunction<QuickHotel> score = h -> (h.rating() == null ? 4.0 : h.rating())
                + 0.1 * wants.stream().filter(w -> h.tags().stream().anyMatch(t -> t.contains(w))).count();
        java.util.function.ToIntFunction<QuickHotel> usable = h -> h.price() != null
                && (maxPrice == null || h.price() <= maxPrice) ? 0 : 1;
        return hotels.stream().sorted(Comparator.comparingInt(usable)
                .thenComparing(Comparator.comparingDouble(score).reversed())
                .thenComparing(QuickHotel::price, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }

    /** 给模型和卡片看的口碑：口碑分、出处、住客评价亮点、和要求的匹配分和依据，没有的不放。 */
    private static Map<String, Object> reviewView(HotelRanker.Ranked r) {
        Map<String, Object> view = new LinkedHashMap<>();
        HotelReviews.Review review = r.review();
        view.put("score", review.score() == null ? "没查到网上评分" : review.score());
        if (review.sources() != null) {
            view.put("sources", review.sources());
        }
        if (review.highlight() != null) {
            view.put("highlight", review.highlight());
        }
        if (r.match() != null) {
            view.put("match", r.match() + "/10" + (r.matchReason() == null ? "" : "，" + r.matchReason()));
        }
        return view;
    }

    /** 已经有酒店名单时，同时查各平台价格。 */
    @Tool(description = """
            同时查指定几家酒店在携程、美团、飞猪上的价格（最多 5 家）。用户点名了具体酒店时用这个；
            按地点找酒店并比价用 findAndCompareHotels。查一次要十几秒，调用前先告诉用户正在比价。""")
    public Map<String, Object> compareHotelPrices(
            @ToolParam(description = "酒店完整名称列表") List<String> hotels,
            @ToolParam(description = "城市，例如：深圳") String city,
            @ToolParam(description = "入住日期 yyyy-MM-dd") String checkIn,
            @ToolParam(description = "离店日期 yyyy-MM-dd") String checkOut) {
        List<String> picked = hotels.stream().filter(h -> h != null && !h.isBlank()).limit(MAX_HOTELS).toList();
        CardHub.Tracker progress = cards.track("酒店比价");
        Map<String, Object> response = quoteAll(picked, city, date(checkIn), date(checkOut), List.of(), Map.of(), progress);
        progress.finish("比价完成，" + picked.size() + " 家酒店");
        return response;
    }

    /**
     * 每家酒店 × 每个平台并行查（虚拟线程），按酒店分组返回；known 是已经拿到的报价（如 RollingGo），
     * 按酒店顺序放在各自结果的最前面；extras 是按酒店名附加到结果里的字段（如口碑）；每查完一个报价报一次进度。
     */
    private Map<String, Object> quoteAll(List<String> hotels, String city, LocalDate in, LocalDate out,
                                         List<HotelPriceSource.Quote> known, Map<String, Map<String, Object>> extras,
                                         CardHub.Tracker progress) {
        List<HotelPriceSource> active = sources.stream().filter(HotelPriceSource::available).toList();
        List<Map<String, Object>> results = new ArrayList<>();
        Map<String, List<String>> tels = new LinkedHashMap<>();
        AtomicInteger done = new AtomicInteger();
        String prefix = hotels.size() + " 家酒店在 " + active.size() + " 个平台比价 ";
        String total = "/" + hotels.size() * active.size();
        progress.update(prefix + 0 + total);
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Map<String, List<Future<HotelPriceSource.Quote>>> futures = new LinkedHashMap<>();
            for (String hotel : hotels) {
                List<Future<HotelPriceSource.Quote>> list = new ArrayList<>();
                for (HotelPriceSource source : active) {
                    list.add(executor.submit(() -> {
                        try {
                            return source.quote(hotel, city, in, out);
                        } finally {
                            progress.update(prefix + done.incrementAndGet() + total);
                        }
                    }));
                }
                futures.put(hotel, list);
            }
            // 电话只放卡片上（高德按名字找，和比价同时查），不给模型，免得回答里念一串号码
            Map<String, Future<List<String>>> telFutures = new LinkedHashMap<>();
            for (String hotel : hotels) {
                telFutures.put(hotel, executor.submit(() -> telsOf(hotel, city)));
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DEADLINE_SECONDS);
            int index = 0;
            for (Map.Entry<String, List<Future<HotelPriceSource.Quote>>> entry : futures.entrySet()) {
                List<HotelPriceSource.Quote> quotes = new ArrayList<>();
                if (index < known.size() && known.get(index) != null) {
                    quotes.add(known.get(index));
                }
                List<Future<HotelPriceSource.Quote>> list = entry.getValue();
                for (int i = 0; i < list.size(); i++) {
                    quotes.add(await(list.get(i), active.get(i).platform(), deadline));
                }
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("hotel", entry.getKey());
                result.put("quotes", quotes);
                result.putAll(extras.getOrDefault(entry.getKey(), Map.of()));
                results.add(result);
                index++;
            }
            telFutures.forEach((hotel, future) -> {
                try {
                    tels.put(hotel, future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
                } catch (Exception e) {
                    log.debug("{} 的电话没查到：{}", hotel, e.getMessage());
                }
            });
            executor.shutdownNow();
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("checkIn", String.valueOf(in));
        response.put("checkOut", String.valueOf(out));
        response.put("notConfigured", sources.stream().filter(s -> !s.available()).map(HotelPriceSource::platform).toList());
        response.put("results", results);
        String queriedAt = CardHub.now();
        CallRecorder.Scope scope = CallRecorder.current();
        quoteBook.record(scope == null ? null : scope.conversationId(), new HotelQuoteBook.Comparison(city,
                String.valueOf(in), String.valueOf(out), queriedAt, entries(results)));
        if (!results.isEmpty()) {
            Map<String, Object> card = new LinkedHashMap<>(response);
            card.put("results", results.stream().map(r -> {
                Map<String, Object> row = new LinkedHashMap<>(r);
                List<String> t = tels.get(String.valueOf(r.get("hotel")));
                if (t != null && !t.isEmpty()) {
                    row.put("tels", t);
                }
                return row;
            }).toList());
            card.put("city", city);
            card.put("queriedAt", queriedAt);
            if (cards.emit("hotels", card, summary(results))) {
                response.put("card", CardHub.SHOWN_HINT);
            }
        }
        return response;
    }

    /** 按名字在高德找这家酒店的电话，名字对不上或没配高德时为空。 */
    private List<String> telsOf(String hotel, String city) {
        if (!places.available()) {
            return List.of();
        }
        return places.find(hotel, city).map(p -> AmapPlaceService.tels(p.tel())).orElse(List.of());
    }

    /** 比价结果转成报价簿的条目。 */
    @SuppressWarnings("unchecked")
    private static List<HotelQuoteBook.Entry> entries(List<Map<String, Object>> results) {
        return results.stream().map(r -> new HotelQuoteBook.Entry((String) r.get("hotel"),
                (List<HotelPriceSource.Quote>) r.get("quotes"))).toList();
    }

    /**
     * 不经过对话直接比价（行程页上"重新比价"用），返回每家酒店的各平台报价。
     * 在页面请求里调用时没有会话，所以不会发卡片、也不会记进报价簿。
     */
    public HotelQuoteBook.Comparison quote(List<String> hotels, String city, LocalDate checkIn, LocalDate checkOut) {
        Map<String, Object> response = quoteAll(hotels.stream().limit(MAX_HOTELS).toList(), city, checkIn, checkOut,
                List.of(), Map.of(), CardHub.Tracker.none());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> results = (List<Map<String, Object>>) response.get("results");
        return new HotelQuoteBook.Comparison(city, String.valueOf(checkIn), String.valueOf(checkOut), CardHub.now(),
                entries(results));
    }

    /**
     * 后台补比价：只查这一家在其他平台的价格（skip 里的平台不查，比如额度紧的途牛），不发卡片、不记报价簿。
     */
    public List<HotelPriceSource.Quote> refine(String hotel, String city, LocalDate checkIn, LocalDate checkOut,
                                               java.util.Set<String> skip) {
        List<HotelPriceSource> active = sources.stream()
                .filter(s -> s.available() && !skip.contains(s.platform())).toList();
        List<HotelPriceSource.Quote> out = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<HotelPriceSource.Quote>> futures = active.stream()
                    .map(s -> executor.submit(() -> s.quote(hotel, city, checkIn, checkOut))).toList();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DEADLINE_SECONDS);
            for (int i = 0; i < futures.size(); i++) {
                out.add(await(futures.get(i), active.get(i).platform(), deadline));
            }
            executor.shutdownNow();
        }
        return out;
    }

    /** 卡片的文字版：序号、酒店名、各平台里的最低价。 */
    @SuppressWarnings("unchecked")
    private static String summary(List<Map<String, Object>> results) {
        StringBuilder out = new StringBuilder("酒店比价：");
        for (int i = 0; i < results.size(); i++) {
            Map<String, Object> r = results.get(i);
            HotelPriceSource.Quote best = ((List<HotelPriceSource.Quote>) r.get("quotes")).stream()
                    .filter(q -> q.price() != null)
                    .min(Comparator.comparing(HotelPriceSource.Quote::price)).orElse(null);
            out.append(i == 0 ? "" : "；").append(i + 1).append(". ").append(r.get("hotel"))
                    .append(best == null ? " 无价格" : " 最低" + best.price() + "元/晚(" + best.platform() + ")");
        }
        return out.toString();
    }

    /** 拼 searchHotels 的参数，字段按 RollingGo 的工具定义。 */
    private String searchArgs(String place, String placeType, LocalDate in, LocalDate out, Double maxPrice,
                              Double minStar, int size) {
        Map<String, Object> checkInParam = new LinkedHashMap<>();
        if (in != null) {
            checkInParam.put("checkInDate", in.toString());
            checkInParam.put("stayNights", out != null && out.isAfter(in) ? (int) ChronoUnit.DAYS.between(in, out) : 1);
        }
        checkInParam.put("adultCount", 2);
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("originQuery", place + " 附近的酒店");
        args.put("place", place);
        args.put("placeType", placeType);
        args.put("checkInParam", checkInParam);
        args.put("size", size);
        if (minStar != null) {
            args.put("filterOptions", Map.of("starRatings", List.of(minStar, 5.0)));
        }
        if (maxPrice != null) {
            args.put("hotelTags", Map.of("maxPricePerNight", maxPrice));
        }
        try {
            return objectMapper.writeValueAsString(args);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** MCP 工具结果可能是内容数组 [{"type":"text","text":"{...}"}]，也可能直接是 JSON，统一取出里面的 JSON 对象。 */
    JsonNode unwrap(String result) {
        try {
            JsonNode node = objectMapper.readTree(result);
            if (node.isTextual()) {
                node = objectMapper.readTree(node.asText());
            }
            if (node.isArray() && !node.isEmpty() && node.get(0).has("text")) {
                node = objectMapper.readTree(node.get(0).path("text").asText());
            }
            return node;
        } catch (Exception e) {
            throw new IllegalStateException("RollingGo 返回格式看不懂：" + e.getMessage());
        }
    }

    /** 在总截止时间前取结果，超时或出错记为失败。 */
    private static HotelPriceSource.Quote await(Future<HotelPriceSource.Quote> future, String platform, long deadline) {
        try {
            long left = Math.max(0, deadline - System.nanoTime());
            return future.get(left, TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return HotelPriceSource.Quote.failed(platform, "查询被中断");
        } catch (Exception e) {
            future.cancel(true);
            return HotelPriceSource.Quote.failed(platform, "查询超时");
        }
    }

    /** yyyy-MM-dd，空或格式不对返回 null。 */
    private static LocalDate date(String text) {
        try {
            return text == null || text.isBlank() ? null : LocalDate.parse(text.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
