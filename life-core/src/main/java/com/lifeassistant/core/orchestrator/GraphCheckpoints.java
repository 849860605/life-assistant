package com.lifeassistant.core.orchestrator;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Collection;

/**
 * 对话流程的断点（PostgresSaver 存在 graphthread / graphcheckpoint 表里，按会话 id 当线程名）里有对话内容，
 * 删会话、注销账号时要一起删掉；当时没删成的，每天再把会话已经不在的断点清一遍。断点存内存（没用 Postgres）时没有这两张表，删的时候忽略。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GraphCheckpoints {

    private final JdbcTemplate jdbc;

    /** 删掉这些会话的断点（graphcheckpoint 随 graphthread 级联删除）。 */
    public void forget(Collection<String> conversationIds) {
        if (conversationIds.isEmpty()) {
            return;
        }
        try {
            jdbc.update("DELETE FROM graphthread WHERE thread_name IN ("
                    + String.join(",", conversationIds.stream().map(id -> "?").toList()) + ")", conversationIds.toArray());
        } catch (DataAccessException e) {
            log.debug("删除对话断点跳过：{}", e.getMessage());
        }
    }

    /** 每天清掉会话已经删了的断点（删会话、注销时没删成的）。 */
    @Scheduled(cron = "0 50 4 * * *", zone = "Asia/Shanghai")
    @SchedulerLock(name = "graphCheckpointSweep", lockAtMostFor = "PT30M")
    public void sweep() {
        try {
            int n = jdbc.update("DELETE FROM graphthread g WHERE NOT EXISTS (SELECT 1 FROM t_conversation c WHERE c.id = g.thread_name)");
            if (n > 0) {
                log.info("清掉 {} 个已删会话留下的对话断点", n);
            }
        } catch (DataAccessException e) {
            log.debug("清理对话断点跳过：{}", e.getMessage());
        }
    }
}
