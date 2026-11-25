package com.lifeassistant.skill.travel.trip;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 行程分享链接，对应 t_trip_share；一行是一个生效中的链接，关闭分享就删掉这行。
 */
@Data
@TableName("t_trip_share")
public class TripShare {

    /** 链接里的随机令牌，也是主键；见 TripShareService.newToken */
    @TableId(type = IdType.INPUT)
    private String token;

    private Long tripId;

    /** 预留的权限位，现在只有 VIEW */
    private String permission;

    /** 过期时间；空是永久有效（关闭分享前一直能打开） */
    private OffsetDateTime expireAt;

    private OffsetDateTime createdAt;
}
