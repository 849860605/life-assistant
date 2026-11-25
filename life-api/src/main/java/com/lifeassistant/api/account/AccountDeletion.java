package com.lifeassistant.api.account;

import cn.dev33.satoken.stp.StpUtil;
import com.lifeassistant.core.orchestrator.GraphCheckpoints;
import com.lifeassistant.core.storage.StorageService;
import com.lifeassistant.core.user.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 用户自己注销账号：删掉这个人的全部内容（对话、对话断点、记忆、行程、日程和提醒、收藏、上传的文件、常用地址、
 * 推送和订阅设置、工具调用记录），账号行里的个人信息清空（见 UserService.anonymize），所有设备下线。
 * 上传的文件先删；删失败的那几条上传记录先留着（清掉文件名和识别出的文字），每天的 UploadCleaner 会再删，
 * 对话断点当时没删成的由 GraphCheckpoints 每天清理。
 * 付款订单、积分流水、会员记录按电子商务法要保留 3 年，只剩订单号、金额和时间，关联的账号已经没有个人信息。
 * 模型用量记录只有模型和 token 数，保留用来算成本。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountDeletion {

    /** 按顺序删：先删引用别人的（提醒引用日程、对话消息随会话级联、行程的版本预订账单分享随行程级联） */
    private static final List<String> DELETES = List.of(
            "DELETE FROM t_reminder WHERE user_id = ?",
            "DELETE FROM t_notification WHERE user_id = ?",
            "DELETE FROM t_notify_channel WHERE user_id = ?",
            "DELETE FROM t_schedule_event WHERE user_id = ?",
            "DELETE FROM t_memory WHERE user_id = ?",
            "DELETE FROM t_tool_call_log WHERE user_id = ?",
            "DELETE FROM t_conversation WHERE user_id = ?",
            "DELETE FROM t_api_key WHERE user_id = ?",
            "DELETE FROM t_brief_setting WHERE user_id = ?",
            "DELETE FROM t_feature_trial WHERE user_id = ?",
            "DELETE FROM t_favorite WHERE user_id = ?",
            "DELETE FROM t_trip WHERE user_id = ?",
            "DELETE FROM t_user_address WHERE user_id = ?",
            "DELETE FROM t_day_reminder_setting WHERE user_id = ?",
            "DELETE FROM t_leave_notice WHERE user_id = ?",
            "DELETE FROM t_space_member WHERE user_id = ?");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final UserService userService;
    private final GraphCheckpoints checkpoints;
    private final StorageService storage;

    /** 注销：先删文件，再在一个事务里删数据库里的内容、清空账号信息，最后删对话断点、让所有设备下线。 */
    public void delete(long userId) {
        List<String> conversations = jdbc.queryForList("SELECT id FROM t_conversation WHERE user_id = ?", String.class, userId);
        List<Map<String, Object>> files = jdbc.queryForList("SELECT id, storage_key FROM t_upload WHERE user_id = ?", userId);
        List<Object> failed = new ArrayList<>();
        for (Map<String, Object> f : files) {
            try {
                storage.delete((String) f.get("storage_key"));
            } catch (RuntimeException e) {
                failed.add(f.get("id"));
                log.warn("注销账号 {} 时删除文件 {} 失败，留给每天的清理再删：{}", userId, f.get("id"), e.getMessage());
            }
        }
        tx.executeWithoutResult(status -> {
            DELETES.forEach(sql -> jdbc.update(sql, userId));
            // 文件没删成的记录先留着（存储路径要用来重试），文件名和识别出的文字清掉
            jdbc.update("UPDATE t_upload SET name = '已删除', text = NULL, error = NULL WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM t_upload WHERE user_id = ? AND NOT (id = ANY (?))", userId,
                    failed.stream().map(String::valueOf).toArray(String[]::new));
            userService.anonymize(userId);
        });
        checkpoints.forget(conversations);
        StpUtil.logout(userId);
        log.info("账号 {} 已注销：删除 {} 个会话、{} 个文件（{} 个文件留给清理任务重试）", userId, conversations.size(),
                files.size() - failed.size(), failed.size());
    }
}
