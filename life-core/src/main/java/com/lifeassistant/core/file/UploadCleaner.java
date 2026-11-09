package com.lifeassistant.core.file;

import com.lifeassistant.core.storage.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 每天删掉没人用的上传文件：上传超过 1 天、没有任何对话消息（附件块里带着文件 id）和行程预订凭证还在引用的。
 * 用户删了对话或行程，里面的文件第二天就清掉；注销时没删成的文件（见 AccountDeletion）也在这里重试。
 * 先删文件再删记录，文件删失败时记录留着，第二天再试。查询出错（比如没有行程预订表）时这次整个跳过，不误删。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UploadCleaner {

    private static final String UNUSED = """
            SELECT u.id, u.storage_key FROM t_upload u
            WHERE u.created_at < now() - interval '1 day'
              AND NOT EXISTS (SELECT 1 FROM t_chat_message m JOIN t_conversation c ON c.id = m.conversation_id
                              WHERE c.user_id = u.user_id AND m.content LIKE '%%｜' || u.id || '〕%%')
              AND NOT EXISTS (SELECT 1 FROM t_trip_booking b
                              WHERE b.file_ids IS NOT NULL AND ',' || b.file_ids || ',' LIKE '%%,' || u.id || ',%%')
            LIMIT 500""".replace("%%", "%");

    private final JdbcTemplate jdbc;
    private final StorageService storage;

    @Scheduled(cron = "0 40 4 * * *", zone = "Asia/Shanghai")
    @SchedulerLock(name = "uploadCleaner", lockAtMostFor = "PT30M")
    public void clean() {
        List<Map<String, Object>> rows;
        try {
            rows = jdbc.queryForList(UNUSED);
        } catch (DataAccessException e) {
            log.warn("查没人用的上传文件失败，这次跳过：{}", e.getMessage());
            return;
        }
        int deleted = 0;
        for (Map<String, Object> row : rows) {
            try {
                storage.delete((String) row.get("storage_key"));
                jdbc.update("DELETE FROM t_upload WHERE id = ?", row.get("id"));
                deleted++;
            } catch (RuntimeException e) {
                log.warn("删除上传文件 {} 失败，明天再试：{}", row.get("id"), e.getMessage());
            }
        }
        if (deleted > 0) {
            log.info("删掉 {} 个没人用的上传文件", deleted);
        }
    }
}
