package com.lifeassistant.api.web;

import com.lifeassistant.common.api.ApiResponse;
import com.lifeassistant.skill.travel.trip.TripShareService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分享链接的公开只读接口：游客不登录就能看（SaTokenConfig 里放行），
 * 返回的内容在 TripShareService 里脱敏过，只有行程本身。
 */
@RestController
@RequestMapping("/api/v1/share")
@RequiredArgsConstructor
public class ShareController {

    private final TripShareService tripShareService;

    /** GET /api/v1/share/{token}：按令牌打开只读行程；令牌不对或已关闭返回"分享链接不存在"。 */
    @GetMapping("/{token}")
    public ApiResponse<TripShareService.ShareView> view(@PathVariable String token) {
        return ApiResponse.ok(tripShareService.view(token));
    }
}
