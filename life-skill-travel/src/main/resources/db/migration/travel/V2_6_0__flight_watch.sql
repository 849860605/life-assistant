-- 机票盯价：用户想买的航线和日期，每小时去各平台查一次最低价，一个用户的所有航线汇总成一条推送
CREATE TABLE t_flight_watch (
    id              BIGSERIAL    PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES t_user (id) ON DELETE CASCADE,
    origin          VARCHAR(40)  NOT NULL,
    destination     VARCHAR(40)  NOT NULL,
    dep_date        DATE         NOT NULL,
    cabin           VARCHAR(10)  NOT NULL DEFAULT 'ECONOMY',
    extra_origins   VARCHAR(120),                             -- 一起盯的附近出发城市，逗号隔开（深圳的是"香港,广州"）
    direct_only     BOOLEAN      NOT NULL DEFAULT FALSE,      -- 只看直飞
    target_price    INT,                                      -- 目标价（元），到了在推送里标出来
    status          VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE',   -- ACTIVE / PAUSED / DONE（出发日期过了）
    last_price      INT,                                      -- 最近一次查到的最低价（几个出发地里最便宜的）
    last_origin     VARCHAR(40),                              -- 最低价是从哪个城市出发的
    last_platform   VARCHAR(20),
    last_flight_no  VARCHAR(40),
    last_url        VARCHAR(800),                             -- 最低价那家平台的预订链接
    prev_price      INT,                                      -- 上一次查到的价格，算涨跌
    lowest_price    INT,                                      -- 开始盯以来的最低价
    lowest_at       TIMESTAMPTZ,
    last_checked_at TIMESTAMPTZ,
    last_error      VARCHAR(200),
    origin_prices   TEXT,                                     -- 各出发地这次的最低价 JSON，如 {"深圳":2206,"广州":1622}
    top_flights     TEXT,                                     -- 这次查到的航班列表 JSON（直飞在前、再按价格），推送和页面都列这个
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_flight_watch_user ON t_flight_watch (user_id, created_at DESC);
CREATE INDEX idx_flight_watch_status ON t_flight_watch (status, dep_date);

-- 每次查到的价格，给价格走势用
CREATE TABLE t_flight_watch_price (
    id         BIGSERIAL   PRIMARY KEY,
    watch_id   BIGINT      NOT NULL REFERENCES t_flight_watch (id) ON DELETE CASCADE,
    price      INT         NOT NULL,
    origin     VARCHAR(40),            -- 从哪个城市出发
    platform   VARCHAR(20),
    flight_no  VARCHAR(40),
    checked_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_flight_watch_price ON t_flight_watch_price (watch_id, checked_at DESC);
