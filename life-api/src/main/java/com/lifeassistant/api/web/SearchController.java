package com.lifeassistant.api.web;

import com.lifeassistant.api.config.SearchLimits;
import com.lifeassistant.common.api.ApiResponse;
import com.lifeassistant.core.auth.AuthFacade;
import com.lifeassistant.core.member.CreditService;
import com.lifeassistant.core.food.FoodTools;
import com.lifeassistant.skill.travel.flight.FlightRules;
import com.lifeassistant.skill.travel.flight.FlightTools;
import com.lifeassistant.skill.travel.flight.TuniuFlightSource;
import com.lifeassistant.skill.travel.hotel.HotelPriceTools;
import com.lifeassistant.skill.travel.hotel.HotelQuoteBook;
import com.lifeassistant.skill.travel.hotel.HotelSearch;
import com.lifeassistant.skill.travel.ticket.SpotIntroService;
import com.lifeassistant.skill.travel.ticket.TicketRules;
import com.lifeassistant.skill.travel.ticket.TicketSearch;
import com.lifeassistant.skill.travel.ticket.TuniuTickets;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 比价查询接口：机票、酒店、餐厅页面上直接查，不经过对话。和助手用的是同一套多平台查询，查一次十几秒到一分钟。
 * 机票（每段航线每天）和酒店候选查询扣一次比价的积分；同样的查询 10 分钟内再查（换筛选、刷新）不重复扣。
 * 价格日历、退改规则、单家酒店报价不扣。所有接口按人限流，refresh 和途牛每人每天有次数（见 SearchLimits）。
 */
@RestController
@RequestMapping("/api/v1/search")
@RequiredArgsConstructor
public class SearchController {

    private final FlightTools flightTools;
    private final FlightRules flightRules;
    private final TuniuFlightSource tuniuFlights;
    private final HotelPriceTools hotelPriceTools;
    private final HotelSearch hotelSearch;
    private final TicketSearch ticketSearch;
    private final AuthFacade authFacade;
    private final CreditService credits;
    private final StringRedisTemplate redis;

    /** 同样的查询多久内不重复扣积分 */
    private static final Duration SAME_QUERY = Duration.ofMinutes(10);
    private final TicketRules ticketRules;
    private final SpotIntroService spotIntros;
    private final TuniuTickets tuniuTickets;
    private final com.lifeassistant.core.cache.QueryCache queryCache;
    private final FoodTools foodTools;
    private final SearchLimits limits;

    /** GET /api/v1/search/flights?origin=上海&destination=西安&date=2026-11-20&cabin=ECONOMY：单程机票多平台比价；公务舱、头等舱只查飞猪。 */
    @GetMapping("/flights")
    public ApiResponse<Map<String, Object>> flights(@RequestParam String origin, @RequestParam String destination,
                                                    @RequestParam String date,
                                                    @RequestParam(required = false) String cabin,
                                                    @RequestParam(defaultValue = "false") boolean refresh) {
        String c = cabin == null || !cabin.matches("(?i)ECONOMY|BUSINESS|FIRST") ? null : cabin.toUpperCase();
        return ApiResponse.ok(charged(() -> flightTools.search(origin, destination, date, c, limits.refresh(refresh)),
                r -> !r.containsKey("error") && r.get("flights") instanceof List<?> l && !l.isEmpty(),
                "flight", origin.trim(), destination.trim(), date.trim()));
    }

    /**
     * GET /api/v1/search/flights/tuniu-cabins?origin=上海&destination=西安&date=2026-11-20&flightNo=MU2335：
     * 途牛上这个航班的各个舱位（价格、税费、购买条件和限制、行李额、餐食），按需查（途牛每天只有 50 次）。
     */
    @GetMapping("/flights/tuniu-cabins")
    public ApiResponse<java.util.List<TuniuFlightSource.Cabin>> tuniuCabins(@RequestParam String origin,
                                                                           @RequestParam String destination,
                                                                           @RequestParam java.time.LocalDate date,
                                                                           @RequestParam String flightNo,
                                                                           @RequestParam(defaultValue = "false") boolean refresh) {
        if (!flightNo.matches("[A-Z0-9]{2}\\d{1,4}")) {
            throw new com.lifeassistant.common.error.BizException(com.lifeassistant.common.error.ErrorCode.BAD_REQUEST, "航班号不对");
        }
        limits.tuniu();
        try {
            return ApiResponse.ok(tuniuFlights.cabins(origin, destination, date, flightNo, limits.refresh(refresh)));
        } catch (IllegalStateException e) {
            throw new com.lifeassistant.common.error.BizException(com.lifeassistant.common.error.ErrorCode.EXTERNAL_SERVICE, e.getMessage());
        }
    }

    /**
     * GET /api/v1/search/flights/calendar?origin=上海&destination=西安&date=2026-11-20：前后 3 天每天的最低价（飞猪），
     * 给价格日历和走势用，约 5 秒。
     */
    @GetMapping("/flights/calendar")
    public ApiResponse<java.util.List<FlightTools.DayPrice>> flightCalendar(@RequestParam String origin,
                                                                           @RequestParam String destination,
                                                                           @RequestParam java.time.LocalDate date,
                                                                           @RequestParam(defaultValue = "false") boolean refresh) {
        return ApiResponse.ok(flightTools.calendar(origin, destination, date, 3, limits.refresh(refresh)));
    }

    /**
     * GET /api/v1/search/flights/rules?flightNo=MU2335&origin=上海&destination=西安&date=2026-11-20：
     * 这个航班的行李额和退改签说明（携程问道，一般规则，以购票页面为准），约十几秒。
     */
    @GetMapping("/flights/rules")
    public ApiResponse<FlightRules.Rules> flightRules(@RequestParam String flightNo, @RequestParam String origin,
                                                     @RequestParam String destination,
                                                     @RequestParam java.time.LocalDate date,
                                                     @RequestParam(defaultValue = "false") boolean refresh) {
        return ApiResponse.ok(flightRules.rules(flightNo, origin, destination, date, limits.refresh(refresh)));
    }

    /**
     * GET /api/v1/search/hotels?city=西安&place=钟楼&checkIn=…&checkOut=…：某地附近的酒店多平台比价；
     * 不填 place 就按整个城市找。
     */
    @GetMapping("/hotels")
    public ApiResponse<Map<String, Object>> hotels(@RequestParam String city,
                                                   @RequestParam(required = false) String place,
                                                   @RequestParam String checkIn, @RequestParam String checkOut,
                                                   @RequestParam(required = false) Double maxPrice) {
        boolean wholeCity = place == null || place.isBlank() || place.equals(city);
        return ApiResponse.ok(charged(() -> hotelPriceTools.findAndCompareHotels(wholeCity ? city : place + " " + city,
                        wholeCity ? "城市" : "景点", city, checkIn, checkOut, maxPrice, null, 5, null),
                r -> !r.containsKey("error") && r.get("results") instanceof List<?> l && !l.isEmpty(),
                "hotel", city.trim(), wholeCity ? "" : place.trim(), checkIn.trim(), checkOut.trim()));
    }

    /**
     * GET /api/v1/search/hotels/candidates?city=西安&near=钟楼&checkIn=…&checkOut=…&type=hotel&stars=4,5&maxPrice=600&radius=3000：
     * 酒店比价页的候选（飞猪，带这几天的价格、评分、档次、坐标），约 5 秒。
     */
    @GetMapping("/hotels/candidates")
    public ApiResponse<HotelSearch.Result> hotelCandidates(@RequestParam String city,
                                                           @RequestParam(required = false) String near,
                                                           @RequestParam java.time.LocalDate checkIn,
                                                           @RequestParam java.time.LocalDate checkOut,
                                                           @RequestParam(required = false) String type,
                                                           @RequestParam(required = false) String stars,
                                                           @RequestParam(required = false) Integer maxPrice,
                                                           @RequestParam(required = false) Integer radius,
                                                           @RequestParam(defaultValue = "false") boolean refresh) {
        return ApiResponse.ok(charged(() -> hotelSearch.search(city, near, checkIn, checkOut, type, stars, maxPrice, radius,
                        limits.refresh(refresh)), r -> r.hotels() != null && !r.hotels().isEmpty(),
                "hotel", city.trim(), near == null ? "" : near.trim(), checkIn.toString(), checkOut.toString()));
    }

    /**
     * GET /api/v1/search/hotels/quote?name=…&city=…&checkIn=…&checkOut=…：一家酒店在各平台的价格，十几秒。
     * 页面上自动查价都走这里，默认不查途牛（每分钟 5 次、每天 50 次，留给用户主动比价）；tuniu=true 时一起查。
     */
    @GetMapping("/hotels/quote")
    public ApiResponse<HotelQuoteBook.Comparison> hotelQuote(@RequestParam String name, @RequestParam String city,
                                                             @RequestParam java.time.LocalDate checkIn,
                                                             @RequestParam java.time.LocalDate checkOut,
                                                             @RequestParam(defaultValue = "false") boolean tuniu,
                                                             @RequestParam(defaultValue = "false") boolean refresh) {
        if (tuniu) {
            limits.tuniu();
        }
        // 一家酒店的多平台比价缓存 30 分钟，至少一个平台有价才缓存
        return ApiResponse.ok(queryCache.get("hotel-quote", name + "|" + city + "|" + checkIn + "|" + checkOut
                        + (tuniu ? "|tuniu" : ""), java.time.Duration.ofMinutes(30), limits.refresh(refresh), HotelQuoteBook.Comparison.class,
                () -> tuniu ? hotelPriceTools.quote(java.util.List.of(name), city, checkIn, checkOut)
                        : new HotelQuoteBook.Comparison(city, checkIn.toString(), checkOut.toString(),
                        com.lifeassistant.core.card.CardHub.now(), java.util.List.of(new HotelQuoteBook.Entry(name,
                        hotelPriceTools.refine(name, city, checkIn, checkOut, java.util.Set.of("途牛"))))),
                c -> c.hotels().stream().flatMap(h -> h.quotes().stream()).anyMatch(q -> "OK".equals(q.status()))));
    }

    /**
     * GET /api/v1/search/spots?city=西安&keyword=&category=museum：景点（飞猪），带等级、榜单、是否免费、简介、坐标。
     */
    @GetMapping("/spots")
    public ApiResponse<java.util.List<TicketSearch.Spot>> spots(@RequestParam String city,
                                                               @RequestParam(required = false) String keyword,
                                                               @RequestParam(required = false) String category,
                                                               @RequestParam(defaultValue = "false") boolean refresh) {
        return ApiResponse.ok(ticketSearch.spots(city, keyword, category, limits.refresh(refresh)));
    }

    /**
     * GET /api/v1/search/spots/detail?city=长沙&spot=岳麓书院：景点详情（飞猪的几 A、榜单、照片）和两三句简介；
     * 简介第一次打开时根据资料生成并存下来，之后所有人共用。看详情不扣积分。
     */
    @GetMapping("/spots/detail")
    public ApiResponse<SpotIntroService.Detail> spotDetail(@RequestParam(required = false) String city, @RequestParam String spot) {
        return ApiResponse.ok(spotIntros.detail(city, spot, authFacade.current().userId()));
    }

    /** GET /api/v1/search/spots/rules?city=西安&spot=陕西历史博物馆：预约规则、开放时间（携程问道，按需查，十几秒）。 */
    @GetMapping("/spots/rules")
    public ApiResponse<TicketRules.Rules> spotRules(@RequestParam String city, @RequestParam String spot,
                                                   @RequestParam(defaultValue = "false") boolean refresh) {
        return ApiResponse.ok(ticketRules.rules(city, spot, limits.refresh(refresh)));
    }

    /** GET /api/v1/search/spots/tuniu-tickets?spot=大雁塔&date=2026-12-31：途牛上这个景点的票种和起价（耗途牛额度，点了才查）。 */
    @GetMapping("/spots/tuniu-tickets")
    public ApiResponse<java.util.List<TuniuTickets.Ticket>> spotTuniuTickets(@RequestParam String spot,
                                                                           @RequestParam(required = false) java.time.LocalDate date,
                                                                           @RequestParam(defaultValue = "false") boolean refresh) {
        limits.tuniu();
        return ApiResponse.ok(tuniuTickets.tickets(spot, date, limits.refresh(refresh)));
    }

    /** GET /api/v1/search/spots/tickets?city=西安&spot=兵马俑：这个景点的门票商品（飞猪），成人价、儿童价按票种挑。 */
    @GetMapping("/spots/tickets")
    public ApiResponse<java.util.List<TicketSearch.Product>> spotTickets(@RequestParam String city,
                                                                        @RequestParam String spot,
                                                                        @RequestParam(defaultValue = "false") boolean refresh) {
        return ApiResponse.ok(ticketSearch.tickets(city, spot, limits.refresh(refresh)));
    }

    /** GET /api/v1/search/restaurants?city=西安&near=钟楼&cuisine=陕菜：大众点评和携程的餐厅合并结果。 */
    @GetMapping("/restaurants")
    public ApiResponse<Map<String, Object>> restaurants(@RequestParam String city,
                                                        @RequestParam(required = false) String near,
                                                        @RequestParam(required = false) String cuisine,
                                                        @RequestParam(required = false) Integer maxPrice) {
        return ApiResponse.ok(foodTools.findRestaurants(city, near, cuisine, maxPrice, null));
    }

    /**
     * 扣一次比价的积分再去查：查的时候出错、或者什么都没查到（found 为 false），把积分退回，
     * 并清掉"10 分钟内同样的查询不重复扣"的标记，下次再查照常扣。
     */
    private <T> T charged(Supplier<T> query, Predicate<T> found, String kind, String... parts) {
        Paid paid = charge(kind, parts);
        T result;
        try {
            result = query.get();
        } catch (RuntimeException e) {
            undo(paid);
            throw e;
        }
        if (!found.test(result)) {
            undo(paid);
        }
        return result;
    }

    /** 扣过的一次比价：charge 是扣费记录，key 是防重复扣的标记。 */
    private record Paid(CreditService.Charge charge, String key) {
    }

    /** 退回一次比价的积分。 */
    private void undo(Paid paid) {
        if (paid == null) {
            return;
        }
        credits.refund(paid.charge());
        try {
            redis.delete(paid.key());
        } catch (Exception ignored) {
            // 删不掉最多 10 分钟内这条查询不扣
        }
    }

    /** 扣一次比价的积分：同一个人同样的查询 10 分钟内只扣一次（这时返回 null）；积分不够报 402（不去查）。 */
    private Paid charge(String kind, String... parts) {
        long userId = authFacade.current().userId();
        String key = "credit:search:" + userId + ":" + kind + ":" + Integer.toHexString(String.join("|", parts).hashCode());
        Boolean first;
        try {
            first = redis.opsForValue().setIfAbsent(key, "1", SAME_QUERY);
        } catch (Exception e) {
            first = true;
        }
        if (!Boolean.TRUE.equals(first)) {
            return null;
        }
        try {
            return new Paid(credits.spend(userId, CreditService.COMPARE, kind + ":" + String.join(" ", parts), false), key);
        } catch (RuntimeException e) {
            try {
                redis.delete(key);
            } catch (Exception ignored) {
                // 删不掉最多 10 分钟内这条查询不扣
            }
            throw e;
        }
    }
}
