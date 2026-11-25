-- 出门提醒和前一晚推明天的设置：没有记录的用户按默认（都开，出门前 10 分钟提醒，21:00 推明天）
CREATE TABLE t_day_reminder_setting (
    user_id              BIGINT      PRIMARY KEY REFERENCES t_user (id) ON DELETE CASCADE,
    leave_enabled        BOOLEAN     NOT NULL DEFAULT TRUE,
    leave_lead           INT         NOT NULL DEFAULT 10,       -- 建议出门时间前多少分钟推
    evening_enabled      BOOLEAN     NOT NULL DEFAULT TRUE,
    evening_time         VARCHAR(5)  NOT NULL DEFAULT '21:00',  -- HH:mm，按用户时区
    evening_last_sent_on DATE,                                  -- 最近一次推明天是哪天推的，一天只推一次
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 推过的出门提醒：同一天同一件事推过就不再推，除非出门时间又变了 10 分钟以上
CREATE TABLE t_leave_notice (
    id         BIGSERIAL   PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES t_user (id) ON DELETE CASCADE,
    day        DATE        NOT NULL,
    entry_key  VARCHAR(80) NOT NULL,   -- EVENT:日程 id
    leave_at   VARCHAR(5)  NOT NULL,   -- 推送时的建议出门时间 HH:mm
    sent_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, day, entry_key)
);
