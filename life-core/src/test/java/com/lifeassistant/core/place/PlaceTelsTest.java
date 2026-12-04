package com.lifeassistant.core.place;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 高德电话字段拆成号码列表：分号隔开的多个号码、空值、不像号码的文字。 */
class PlaceTelsTest {

    @Test
    void splitsAmapTelField() {
        assertThat(AmapPlaceService.tels("15509065200;18082859552")).containsExactly("15509065200", "18082859552");
        assertThat(AmapPlaceService.tels("0906-6515555")).containsExactly("0906-6515555");
        assertThat(AmapPlaceService.tels("4001110906；4001110906")).containsExactly("4001110906");
        assertThat(AmapPlaceService.tels(null)).isEmpty();
        assertThat(AmapPlaceService.tels("暂无")).isEmpty();
    }
}
