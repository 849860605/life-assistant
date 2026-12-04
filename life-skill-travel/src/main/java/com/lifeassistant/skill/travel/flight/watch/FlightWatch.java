package com.lifeassistant.skill.travel.flight.watch;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * t_flight_watch 表实体：用户盯着的一条航线。status 为 ACTIVE / PAUSED / DONE；
 * lastPrice 是最近一次查到的各平台最低价，prevPrice 是上一次的，lowestPrice 是开始盯以来的最低。
 */
@Data
@TableName("t_flight_watch")
public class FlightWatch {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String origin;
    private String destination;
    private LocalDate depDate;
    private String cabin;
    /** 一起盯的附近出发城市，逗号隔开；空就只盯 origin */
    private String extraOrigins;
    private Boolean directOnly;
    private Integer targetPrice;
    private String status;
    private Integer lastPrice;
    /** 最低价从哪个城市出发（多出发地时才有意义） */
    private String lastOrigin;
    private String lastPlatform;
    private String lastFlightNo;
    private String lastUrl;
    private Integer prevPrice;
    private Integer lowestPrice;
    private OffsetDateTime lowestAt;
    private OffsetDateTime lastCheckedAt;
    private String lastError;
    /** 各出发地这次的最低价 JSON */
    private String originPrices;
    /** 这次查到的航班列表 JSON（FlightWatchService.Pick），直飞在前、再按价格 */
    private String topFlights;
    private OffsetDateTime createdAt;

    /** 全部出发城市：主出发地在前，附近的在后。 */
    public java.util.List<String> origins() {
        java.util.List<String> all = new java.util.ArrayList<>();
        all.add(origin);
        if (extraOrigins != null && !extraOrigins.isBlank()) {
            for (String c : extraOrigins.split(",")) {
                if (!c.isBlank() && !all.contains(c.trim())) {
                    all.add(c.trim());
                }
            }
        }
        return all;
    }
}
