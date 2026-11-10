package com.lifeassistant.api.web;

import com.lifeassistant.common.api.ApiResponse;
import com.lifeassistant.core.weather.WeatherBoard;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 天气接口：首页顶栏显示某个城市今天的天气；天气页的完整数据；行程每天的天气和下雨天的对调建议。
 * 三个接口都走 {@link WeatherBoard} 的 30 分钟缓存，不直接打外部数据源。
 */
@RestController
@RequestMapping("/api/v1/weather")
@RequiredArgsConstructor
public class WeatherController {

    private final WeatherBoard weatherBoard;
    private final com.lifeassistant.skill.travel.trip.TripWeather tripWeather;
    private final com.lifeassistant.core.auth.AuthFacade authFacade;
    private final com.lifeassistant.api.config.SearchLimits limits;

    /** GET /api/v1/weather/today?city=西安&refresh=false：首页顶栏的一行天气；没配置天气数据源时报错。 */
    @GetMapping("/today")
    public ApiResponse<WeatherBoard.Today> today(@RequestParam String city,
                                                 @RequestParam(defaultValue = "false") boolean refresh) {
        return ApiResponse.ok(weatherBoard.today(city, limits.refresh(refresh)));
    }

    /**
     * GET /api/v1/weather/board?city=西安&refresh=false：天气页数据（实况、空气质量、逐小时、逐日、预警、周边城市、
     * 出行建议），数据源不支持的部分留空并在 missing 里说明；缓存 30 分钟。
     */
    @GetMapping("/board")
    public ApiResponse<WeatherBoard.Board> board(@RequestParam String city,
                                                @RequestParam(defaultValue = "false") boolean refresh) {
        return ApiResponse.ok(weatherBoard.board(city, limits.refresh(refresh)));
    }

    /** GET /api/v1/weather/trip/{id}：行程每天的天气（在预报范围内的）和下雨天的对调建议。 */
    @GetMapping("/trip/{id}")
    public ApiResponse<com.lifeassistant.skill.travel.trip.TripWeather.TripForecast> trip(
            @org.springframework.web.bind.annotation.PathVariable long id,
            @RequestParam(defaultValue = "false") boolean refresh) {
        return ApiResponse.ok(tripWeather.forecast(authFacade.current(), id, limits.refresh(refresh)));
    }
}
