package com.lifeassistant.api.web;

import com.lifeassistant.core.auth.AuthFacade;
import com.lifeassistant.core.member.CreditService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 页面上直接查的比价（机票、酒店、行程里换航班）按次扣积分：同样的查询 10 分钟内不重复扣，查失败或没查到退回。
 */
@Component
@RequiredArgsConstructor
public class CompareCharge {

    private final AuthFacade authFacade;
    private final CreditService credits;
    private final StringRedisTemplate redis;

    /** 同样的查询多久内不重复扣积分 */
    private static final Duration SAME_QUERY = Duration.ofMinutes(10);

    /**
     * 扣一次比价的积分再去查：查的时候出错、或者什么都没查到（found 为 false），把积分退回，
     * 并清掉"10 分钟内同样的查询不重复扣"的标记，下次再查照常扣。
     */
    public <T> T charged(Supplier<T> query, Predicate<T> found, String kind, String... parts) {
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
