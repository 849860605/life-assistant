package com.lifeassistant.skill.travel.trip;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lifeassistant.common.auth.UserCtx;
import com.lifeassistant.common.error.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;

/**
 * 行程分享：生成一个猜不到的令牌链接，没登录的游客打开能看到只读行程。
 * <p>
 * 只分享行程本身（标题、日期、每天的安排、住宿名字）：金额（门票、房价、打车费）、
 * 预约/去过的标记、跳转链接都在返回前删掉；预算和记账本来就不在行程 JSON 里，天然不带。
 * 行程改了链接里看到的跟着变（读的始终是当前版本），关闭分享链接立即失效。
 */
@Service
@RequiredArgsConstructor
public class TripShareService {

    private final TripShareMapper shareMapper;
    private final TripMapper tripMapper;
    private final TripService tripService;
    private final ObjectMapper objectMapper;

    private static final SecureRandom RANDOM = new SecureRandom();

    /** 游客看到的只读行程：只有这些字段，账号、金额、预订信息都出不去 */
    public record ShareView(String title, String tripType, String destination,
                            LocalDate startDate, LocalDate endDate, Integer people,
                            JsonNode itinerary) {
    }

    /** 行程当前生效的分享令牌；没开过分享是 null。 */
    public String currentToken(UserCtx ctx, long tripId) {
        requireOwned(ctx, tripId);
        TripShare share = find(tripId);
        return share == null ? null : share.getToken();
    }

    /** 开启分享：已经有链接就沿用，一个行程同时只有一个生效链接。 */
    public String open(UserCtx ctx, long tripId) {
        requireOwned(ctx, tripId);
        TripShare existing = find(tripId);
        if (existing != null) {
            return existing.getToken();
        }
        TripShare share = new TripShare();
        share.setToken(newToken());
        share.setTripId(tripId);
        share.setPermission("VIEW");
        shareMapper.insert(share);
        return share.getToken();
    }

    /** 关闭分享：删掉链接立即失效；本来就没开也不报错。 */
    public void close(UserCtx ctx, long tripId) {
        requireOwned(ctx, tripId);
        shareMapper.delete(new LambdaQueryWrapper<TripShare>().eq(TripShare::getTripId, tripId));
    }

    /** 游客按令牌打开：校验令牌和过期时间，返回脱敏后的当前版本行程。 */
    public ShareView view(String token) {
        TripShare share = shareMapper.selectById(token);
        if (share == null || (share.getExpireAt() != null && share.getExpireAt().isBefore(OffsetDateTime.now()))) {
            throw BizException.notFound("分享链接");
        }
        Trip trip = tripMapper.selectById(share.getTripId());
        if (trip == null) {
            throw BizException.notFound("行程");
        }
        TripService.TripDetail detail = tripService.getInternal(trip.getId(), trip.getCurrentVer());
        String itinerary = detail == null || detail.version() == null ? null : detail.version().getItinerary();
        if (itinerary == null || itinerary.isBlank()) {
            throw BizException.notFound("行程内容");
        }
        return new ShareView(trip.getTitle(), trip.getTripType(), trip.getDestination(),
                trip.getStartDate(), trip.getEndDate(), trip.getPeople(),
                sanitize(objectMapper, itinerary));
    }

    private TripShare find(long tripId) {
        return shareMapper.selectOne(new LambdaQueryWrapper<TripShare>()
                .eq(TripShare::getTripId, tripId)
                .last("LIMIT 1"));
    }

    /** 行程要存在且属于当前用户，和 TripService 的口径一致。 */
    private void requireOwned(UserCtx ctx, long tripId) {
        Trip trip = tripMapper.selectById(tripId);
        if (trip == null) {
            throw BizException.notFound("行程");
        }
        if (!Long.valueOf(ctx.userId()).equals(trip.getUserId())) {
            throw BizException.forbidden();
        }
    }

    /** 18 字节随机数的 URL 安全 Base64，24 个字符，放得进 VARCHAR(32)，猜中和撞库都不可行。 */
    static String newToken() {
        byte[] bytes = new byte[18];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 脱敏：删掉所有金额、预约/去过标记和跳转链接，留下的就是纯行程。 */
    static JsonNode sanitize(ObjectMapper mapper, String itinerary) {
        JsonNode root;
        try {
            root = mapper.readTree(itinerary);
        } catch (Exception e) {
            throw BizException.notFound("行程内容");
        }
        if (!(root instanceof ObjectNode obj)) {
            throw BizException.notFound("行程内容");
        }
        obj.remove("booked");
        obj.remove("bookingStatus");
        obj.remove("done");
        if (obj.get("days") instanceof ArrayNode days) {
            for (JsonNode day : days) {
                if (day.get("items") instanceof ArrayNode items) {
                    for (JsonNode item : items) {
                        if (item instanceof ObjectNode o) {
                            o.remove("cost");
                            o.remove("url");
                            o.remove("locked");
                        }
                    }
                }
                if (day.get("legs") instanceof ArrayNode legs) {
                    for (JsonNode leg : legs) {
                        if (leg instanceof ObjectNode o) {
                            o.remove("taxi");
                            if (o.get("transit") instanceof ObjectNode transit) {
                                transit.remove("fee");
                            }
                        }
                    }
                }
            }
        }
        if (obj.get("stays") instanceof ArrayNode stays) {
            for (JsonNode stay : stays) {
                if (stay instanceof ObjectNode o) {
                    o.remove("price");
                    o.remove("platform");
                    o.remove("url");
                    o.remove("quotes");
                    o.remove("options");
                    o.remove("queriedAt");
                }
            }
        }
        return obj;
    }
}
