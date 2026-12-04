package com.lifeassistant.skill.travel.flight.watch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每小时跑一轮机票盯价（整点过 7 分，错开其他整点任务）；ShedLock 保证多实例时只有一个在跑。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FlightWatchDispatcher {

    private final FlightWatchService watches;

    @Scheduled(cron = "0 7 * * * *")
    @SchedulerLock(name = "flightWatch", lockAtMostFor = "PT55M")
    public void hourly() {
        try {
            watches.hourly();
        } catch (RuntimeException e) {
            log.warn("机票盯价这一轮出错：{}", e.getMessage());
        }
    }
}
