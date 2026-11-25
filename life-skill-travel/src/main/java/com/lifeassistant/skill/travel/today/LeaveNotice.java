package com.lifeassistant.skill.travel.today;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** t_leave_notice 表实体：某天某件事推过的出门提醒，记着当时说的出门时间。 */
@Data
@TableName("t_leave_notice")
public class LeaveNotice {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private LocalDate day;
    private String entryKey;
    private String leaveAt;
    private OffsetDateTime sentAt;
}
