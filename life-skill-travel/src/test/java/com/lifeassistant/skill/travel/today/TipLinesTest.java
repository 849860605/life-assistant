package com.lifeassistant.skill.travel.today;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 出发前一晚推送里带的出行须知：只取"标题：内容"的行，去掉列表符号和加粗，限条数。 */
class TipLinesTest {

    @Test
    void picksTitledLinesOnly() {
        String tips = """
                ## 出行须知
                - **天气穿衣**：巴厘岛 27–31°，雨季带雨披
                - 饮水饮食：自来水不能喝，买瓶装水，冰块选正规店
                * 蚊虫防疫：有登革热，带驱蚊液，傍晚穿长袖
                这一行没有标题不算
                1. 签证入境：免签 30 天，护照有效期 6 个月以上
                2. 插头电压：德标两圆孔 230V，带转换头
                """;
        assertThat(DayReminders.tipLines(tips, 4)).containsExactly(
                "天气穿衣：巴厘岛 27–31°，雨季带雨披",
                "饮水饮食：自来水不能喝，买瓶装水，冰块选正规店",
                "蚊虫防疫：有登革热，带驱蚊液，傍晚穿长袖",
                "签证入境：免签 30 天，护照有效期 6 个月以上");
        assertThat(DayReminders.tipLines(null, 4)).isEmpty();
        assertThat(DayReminders.tipLines("随便写的一段话", 4)).isEmpty();
    }
}
