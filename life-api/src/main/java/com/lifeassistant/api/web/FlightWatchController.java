package com.lifeassistant.api.web;

import com.lifeassistant.common.api.ApiResponse;
import com.lifeassistant.core.auth.AuthFacade;
import com.lifeassistant.skill.travel.flight.watch.FlightWatch;
import com.lifeassistant.skill.travel.flight.watch.FlightWatchPrice;
import com.lifeassistant.skill.travel.flight.watch.FlightWatchService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 机票盯价（需要登录）：列表、新增、暂停继续、改目标价、删除、现在查一次、价格走势。 */
@RestController
@RequestMapping("/api/v1/flight-watches")
@RequiredArgsConstructor
public class FlightWatchController {

    private final AuthFacade authFacade;
    private final FlightWatchService watches;

    /** 新增的请求体：date 为 yyyy-MM-dd，cabin 可空（经济舱），targetPrice 可空；nearby 为附近机场一起盯，directOnly 只看直飞。 */
    public record AddRequest(String origin, String destination, LocalDate date, String cabin, Integer targetPrice,
                             Boolean nearby, Boolean directOnly) {
    }

    public record TargetRequest(Integer targetPrice) {
    }

    /** GET /api/v1/flight-watches：我的盯价，以及有没有设推送渠道。 */
    @GetMapping
    public ApiResponse<Map<String, Object>> list() {
        long userId = authFacade.current().userId();
        return ApiResponse.ok(Map.of("watches", watches.list(userId), "hasChannel", watches.hasChannel(userId)));
    }

    /** POST /api/v1/flight-watches：新增并马上查一次现价。 */
    @PostMapping
    public ApiResponse<FlightWatch> add(@RequestBody AddRequest request) {
        long userId = authFacade.current().userId();
        FlightWatch w = watches.add(userId, request.origin(), request.destination(), request.date(), request.cabin(),
                request.targetPrice(), Boolean.TRUE.equals(request.nearby()), Boolean.TRUE.equals(request.directOnly()));
        return ApiResponse.ok(watches.checkNow(userId, w.getId()));
    }

    /** PUT /api/v1/flight-watches/{id}/pause、/resume：暂停、继续。 */
    @PutMapping("/{id}/pause")
    public ApiResponse<FlightWatch> pause(@PathVariable long id) {
        return ApiResponse.ok(watches.setPaused(authFacade.current().userId(), id, true));
    }

    @PutMapping("/{id}/resume")
    public ApiResponse<FlightWatch> resume(@PathVariable long id) {
        return ApiResponse.ok(watches.setPaused(authFacade.current().userId(), id, false));
    }

    /** PUT /api/v1/flight-watches/{id}/target：改目标价。 */
    @PutMapping("/{id}/target")
    public ApiResponse<FlightWatch> target(@PathVariable long id, @RequestBody TargetRequest request) {
        return ApiResponse.ok(watches.setTarget(authFacade.current().userId(), id, request.targetPrice()));
    }

    /** POST /api/v1/flight-watches/{id}/check：现在查一次。 */
    @PostMapping("/{id}/check")
    public ApiResponse<FlightWatch> check(@PathVariable long id) {
        return ApiResponse.ok(watches.checkNow(authFacade.current().userId(), id));
    }

    /** GET /api/v1/flight-watches/{id}/prices：价格走势，新的在前。 */
    @GetMapping("/{id}/prices")
    public ApiResponse<List<FlightWatchPrice>> prices(@PathVariable long id) {
        return ApiResponse.ok(watches.history(authFacade.current().userId(), id));
    }

    /** DELETE /api/v1/flight-watches/{id}：删除。 */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> remove(@PathVariable long id) {
        watches.remove(authFacade.current().userId(), id);
        return ApiResponse.ok();
    }
}
