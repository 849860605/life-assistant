package com.lifeassistant.api.web;

import com.lifeassistant.common.api.ApiResponse;
import com.lifeassistant.core.auth.AuthFacade;
import com.lifeassistant.core.notify.Notice;
import com.lifeassistant.skill.travel.today.DayReminders;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 出门提醒和前一晚推明天的设置接口，以及立即推一条明天的安排试试。
 */
@RestController
@RequestMapping("/api/v1/day-reminders")
@RequiredArgsConstructor
public class DayReminderController {

    private final AuthFacade authFacade;
    private final DayReminders dayReminders;

    /** 修改设置的请求体：leaveLead 是出门前几分钟提醒，eveningTime 为 HH:mm。 */
    public record SettingsRequest(boolean leaveEnabled, Integer leaveLead, boolean eveningEnabled, String eveningTime) {
    }

    /** GET /api/v1/day-reminders：当前设置。 */
    @GetMapping
    public ApiResponse<DayReminders.Settings> settings() {
        return ApiResponse.ok(dayReminders.settings(authFacade.current().userId()));
    }

    /** PUT /api/v1/day-reminders：改开关、提前量、推送时间。 */
    @PutMapping
    public ApiResponse<DayReminders.Settings> update(@RequestBody SettingsRequest request) {
        return ApiResponse.ok(dayReminders.update(authFacade.current().userId(), request.leaveEnabled(), request.leaveLead(),
                request.eveningEnabled(), request.eveningTime()));
    }

    /** POST /api/v1/day-reminders/tomorrow：立即推一条明天的安排，没设推送渠道时报错。 */
    @PostMapping("/tomorrow")
    public ApiResponse<Notice> pushTomorrow() {
        return ApiResponse.ok(dayReminders.pushTomorrow(authFacade.current().userId()));
    }
}
