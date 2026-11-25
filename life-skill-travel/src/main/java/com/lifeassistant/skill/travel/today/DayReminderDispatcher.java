package com.lifeassistant.skill.travel.today;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lifeassistant.core.notify.NotifyChannel;
import com.lifeassistant.core.notify.NotifyChannelMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.LongConsumer;

/** 定时检查设了推送渠道的用户：每两分钟看要不要推出门提醒，每分钟看要不要推明天的安排。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DayReminderDispatcher {

    private final NotifyChannelMapper channelMapper;
    private final DayReminders reminders;

    @Scheduled(cron = "30 */2 * * * *")
    @SchedulerLock(name = "leaveReminder", lockAtMostFor = "PT5M")
    public void leave() {
        forEachUser("出门提醒", reminders::checkLeave);
    }

    @Scheduled(cron = "15 * * * * *")
    @SchedulerLock(name = "eveningReminder", lockAtMostFor = "PT5M")
    public void evening() {
        forEachUser("推明天安排", reminders::checkEvening);
    }

    /** 一个用户出错只记日志，不影响其他用户。 */
    private void forEachUser(String what, LongConsumer check) {
        List<Long> users = channelMapper.selectList(new LambdaQueryWrapper<NotifyChannel>().eq(NotifyChannel::getEnabled, true))
                .stream().map(NotifyChannel::getUserId).distinct().toList();
        for (long userId : users) {
            try {
                check.accept(userId);
            } catch (RuntimeException e) {
                log.warn("给用户 {} {}失败：{}", userId, what, e.getMessage());
            }
        }
    }
}
