package com.lifeassistant.skill.travel.trip;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 分享脱敏的单元测试：金额、预约标记、跳转链接都要删掉，行程本身要留下。
 */
class TripShareSanitizeTest {

    private static final String ITINERARY = """
            {"days":[{"date":"2026-11-12","theme":"老城","items":[
                {"id":"a1","type":"SPOT","name":"钟楼","start":"09:00","cost":30,"url":"https://book","locked":true,
                 "photo":"p.jpg","lng":108.9,"lat":34.2,"rating":4.7}],
              "legs":[{"from":"a1","to":"a2","mode":"TRANSIT","minutes":20,"km":5,"taxi":18,
                "transit":{"minutes":20,"fee":2,"lines":["地铁2号线"],"walkKm":0.4}}]}],
             "stays":[{"id":"s1","name":"西安宾馆","checkIn":"2026-11-12","checkOut":"2026-11-13",
                "price":350,"platform":"ctrip","url":"https://hotel",
                "quotes":[{"platform":"ctrip","price":350}],"options":[{"name":"隔壁酒店","price":300}],
                "queriedAt":"2026-11-10T08:00:00+08:00","photo":"h.jpg","rating":4.6}],
             "booked":["a1"],"bookingStatus":{"s1":"OPENED"},"done":["a1"],"tips":"带好身份证","geo":true}
            """;

    @Test
    void 删掉金额预约标记和链接() throws Exception {
        JsonNode out = TripShareService.sanitize(new ObjectMapper(), ITINERARY);

        JsonNode item = out.at("/days/0/items/0");
        assertEquals("钟楼", item.get("name").asText());
        assertEquals("09:00", item.get("start").asText());
        assertEquals("p.jpg", item.get("photo").asText());
        assertTrue(item.hasNonNull("lng"));
        assertFalse(item.has("cost"));
        assertFalse(item.has("url"));
        assertFalse(item.has("locked"));

        JsonNode leg = out.at("/days/0/legs/0");
        assertEquals(20, leg.get("minutes").asInt());
        assertEquals("地铁2号线", leg.at("/transit/lines/0").asText());
        assertFalse(leg.has("taxi"));
        assertFalse(leg.at("/transit").has("fee"));

        JsonNode stay = out.at("/stays/0");
        assertEquals("西安宾馆", stay.get("name").asText());
        assertEquals("2026-11-12", stay.get("checkIn").asText());
        assertEquals("h.jpg", stay.get("photo").asText());
        assertFalse(stay.has("price"));
        assertFalse(stay.has("platform"));
        assertFalse(stay.has("url"));
        assertFalse(stay.has("quotes"));
        assertFalse(stay.has("options"));
        assertFalse(stay.has("queriedAt"));

        assertFalse(out.has("booked"));
        assertFalse(out.has("bookingStatus"));
        assertFalse(out.has("done"));
        assertEquals("带好身份证", out.get("tips").asText());
    }

    @Test
    void 令牌是24位url安全字符() {
        for (int i = 0; i < 50; i++) {
            String token = TripShareService.newToken();
            assertEquals(24, token.length(), token);
            assertTrue(token.matches("[A-Za-z0-9_-]+"), token);
        }
    }
}
