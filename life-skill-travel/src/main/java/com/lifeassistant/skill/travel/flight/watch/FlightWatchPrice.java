package com.lifeassistant.skill.travel.flight.watch;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** t_flight_watch_price 表实体：盯价每小时查到的一个价格点。 */
@Data
@TableName("t_flight_watch_price")
public class FlightWatchPrice {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long watchId;
    private Integer price;
    private String origin;
    private String platform;
    private String flightNo;
    private OffsetDateTime checkedAt;
}
