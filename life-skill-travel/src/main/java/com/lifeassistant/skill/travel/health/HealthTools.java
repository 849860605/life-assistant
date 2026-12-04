package com.lifeassistant.skill.travel.health;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 规划和补须知时查目的地的健康档案：饮水、蚊虫、疟疾、疫苗、高反、带什么药，按目的地给，不是一份通用清单。 */
@Component
public class HealthTools {

    @Tool(description = """
            查目的地的健康档案和装备建议：自来水能不能喝、有没有登革热和疟疾、黄热病疫苗要不要、高反、狂犬病、该带哪些药、
            要不要提前去旅行门诊，以及带上会玩得更舒服的东西（gear：水母衣、转换插头、交通卡、好走的鞋这类）。
            规划行程和补出行须知时每个目的地调一次（跨国家的每个国家一次），须知里饮水饮食、蚊虫防疫、带药预防这几条只按返回的内容写，
            返回里没有的风险不要加；"推荐携带"一条按 gear 写，再结合天气加衣物；unknown 为 true 时只写带常备药，不写疫苗和疟疾。""")
    public Map<String, Object> destinationHealth(
            @ToolParam(description = "目的地，城市或国家，例如：巴厘岛、东京、肯尼亚") String destination) {
        DestinationHealth.Info info = DestinationHealth.of(destination);
        Map<String, Object> out = new LinkedHashMap<>();
        if (info == null) {
            out.put("unknown", true);
            out.put("hint", "没有这个目的地的档案：须知里写带常备药（退烧止痛、抗过敏、创可贴、日常用药）和喝瓶装水，不写疫苗、疟疾");
            return out;
        }
        out.put("region", info.region());
        out.put("water", info.water());
        put(out, "mosquito", info.mosquito());
        put(out, "malaria", info.malaria());
        put(out, "yellowFever", info.yellowFever());
        put(out, "altitude", info.altitude());
        put(out, "rabies", info.rabies());
        put(out, "other", info.other());
        out.put("medicines", info.medicines());
        out.put("gear", DestinationHealth.gear(info));
        if (info.clinic()) {
            out.put("clinic", "出发前两周去旅行门诊（国际旅行卫生保健中心）咨询疫苗和预防用药，须知里要写这一句");
        }
        out.put("note", "以上是常识性建议，政策和疫情会变；疫苗和处方药以旅行门诊为准");
        return out;
    }

    private static void put(Map<String, Object> out, String key, String value) {
        if (value != null && !value.isBlank()) {
            out.put(key, value);
        }
    }
}
