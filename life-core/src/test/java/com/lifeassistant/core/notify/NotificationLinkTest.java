package com.lifeassistant.core.notify;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** 推送链接：站内路径补上网站地址，没配网站地址就不带链接。 */
class NotificationLinkTest {

    @Test
    void siteUrlFallsBackToFirstDomain() {
        assertThat(NotificationService.siteUrl("https://a.cn/", "b.cn")).isEqualTo("https://a.cn");
        assertThat(NotificationService.siteUrl("", "xinglo.cn www.xinglo.cn")).isEqualTo("https://xinglo.cn");
        assertThat(NotificationService.siteUrl("", "")).isNull();
    }

    @Test
    void appPathBecomesHashUrl() {
        String path = AppLinks.schedule(LocalDate.of(2026, 11, 25), 7L);
        assertThat(path).isEqualTo("/pages/schedule/schedule?date=2026-11-25&event=7");
        assertThat(NotificationService.link("https://xinglo.cn", path))
                .isEqualTo("https://xinglo.cn/#/pages/schedule/schedule?date=2026-11-25&event=7");
        assertThat(NotificationService.link(null, path)).isNull();
        assertThat(NotificationService.link(null, "https://x.cn/a")).isEqualTo("https://x.cn/a");
        assertThat(AppLinks.schedule(null, null)).isEqualTo("/pages/schedule/schedule");
    }
}
