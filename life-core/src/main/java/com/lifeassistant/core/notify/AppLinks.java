package com.lifeassistant.core.notify;

import java.time.LocalDate;

/**
 * 推送里点开的页面：这里只拼站内路径（以 / 开头），发送时由 NotificationService 补上网站地址；
 * 没配网站地址（本地开发）就不带链接。
 */
public final class AppLinks {

    private AppLinks() {
    }

    /** "今天"页看某一天；eventId 不为空时顺便打开这条日程的详情。 */
    public static String schedule(LocalDate day, Long eventId) {
        StringBuilder path = new StringBuilder("/pages/schedule/schedule");
        String sep = "?";
        if (day != null) {
            path.append(sep).append("date=").append(day);
            sep = "&";
        }
        if (eventId != null) {
            path.append(sep).append("event=").append(eventId);
        }
        return path.toString();
    }
}
