package com.lifeassistant.skill.travel.today;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** t_day_reminder_setting 表实体：一个用户的出门提醒和前一晚推明天的设置。 */
@Data
@TableName("t_day_reminder_setting")
public class DayReminderSetting {
    @TableId(type = IdType.INPUT)
    private Long userId;
    private Boolean leaveEnabled;
    private Integer leaveLead;
    private Boolean eveningEnabled;
    private String eveningTime;
    private LocalDate eveningLastSentOn;
    private OffsetDateTime updatedAt;
}
