package com.lifeassistant.skill.travel.health;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 目的地健康档案按地名匹配：海岛、高原、发达国家各不一样，没有档案的返回空。 */
class DestinationHealthTest {

    @Test
    void matchesByDestinationName() {
        DestinationHealth.Info bali = DestinationHealth.of("巴厘岛");
        assertThat(bali.region()).contains("印尼");
        assertThat(bali.mosquito()).contains("登革热");
        assertThat(bali.medicines()).contains("驱蚊液", "口服补液盐");
        assertThat(bali.clinic()).isFalse();

        DestinationHealth.Info tokyo = DestinationHealth.of("东京 箱根 5 天");
        assertThat(tokyo.region()).isEqualTo("日本");
        assertThat(tokyo.mosquito()).isNull();
        assertThat(tokyo.medicines()).doesNotContain("驱蚊液");

        assertThat(DestinationHealth.of("拉萨 林芝").altitude()).contains("高反");
        assertThat(DestinationHealth.of("肯尼亚").clinic()).isTrue();
        assertThat(DestinationHealth.of("肯尼亚").yellowFever()).contains("黄热病");
        assertThat(DestinationHealth.of("开普敦").region()).contains("南部非洲");
        assertThat(DestinationHealth.gear(bali)).anyMatch(g -> g.contains("水母衣")).anyMatch(g -> g.contains("纱笼"));
        assertThat(DestinationHealth.gear(tokyo)).anyMatch(g -> g.contains("鞋"));
        assertThat(DestinationHealth.gear(null)).isEmpty();
        assertThat(DestinationHealth.of("火星")).isNull();
        assertThat(DestinationHealth.of(null)).isNull();
    }
}
