<template>
  <view class="page">
    <view v-if="loading" class="state">
      <text class="muted">正在打开行程…</text>
    </view>

    <view v-else-if="error" class="state">
      <text class="state-title">链接打不开</text>
      <text class="muted small">{{ error }}</text>
      <view class="btn small state-btn" @click="toStart">去星络看看</view>
    </view>

    <template v-else-if="shared">
      <view class="card hero">
        <text class="title">{{ shared.title }}</text>
        <text v-if="metaLine" class="muted small">{{ metaLine }}</text>
      </view>

      <view v-for="(d, i) in shared.itinerary.days" :key="d.date || i" class="card day">
        <view class="day-head">
          <text class="day-no">第{{ i + 1 }}天</text>
          <text class="muted small">{{ cnDate(d.date) }}{{ d.theme ? ` · ${d.theme}` : "" }}</text>
        </view>
        <template v-for="(it, j) in d.items" :key="it.id">
          <view class="item">
            <text class="item-time muted small">{{ it.start || "" }}</text>
            <view class="item-body">
              <view class="item-line">
                <text v-if="typeLabel(it.type)" class="tag">{{ typeLabel(it.type) }}</text>
                <text class="item-name">{{ it.name }}</text>
              </view>
              <text v-if="it.address" class="muted small">{{ it.address }}</text>
            </view>
          </view>
          <view v-if="legAfter(d, j)" class="leg muted small">{{ legAfter(d, j) }}</view>
        </template>
      </view>

      <view v-if="stays.length" class="card day">
        <view class="day-head"><text class="day-no">住宿</text></view>
        <view v-for="s in stays" :key="s.id" class="item">
          <view class="item-body">
            <text class="item-name">{{ s.name }}</text>
            <text class="muted small">{{ cnDate(s.checkIn) }} 入住 · {{ cnDate(s.checkOut) }} 离店</text>
          </view>
        </view>
      </view>

      <view v-if="shared.itinerary.tips" class="card day">
        <view class="day-head"><text class="day-no">小贴士</text></view>
        <text class="small tips">{{ shared.itinerary.tips }}</text>
      </view>

      <view class="footer">
        <text class="muted small">行程有更新时，这里会同步变化</text>
        <view class="btn small" @click="toStart">我也要做一份行程</view>
      </view>
    </template>
    <IcpFooter />
  </view>
</template>

<script setup lang="ts">
import IcpFooter from "../../components/IcpFooter.vue";
import { computed, ref } from "vue";
import { onLoad } from "@dcloudio/uni-app";
import { api } from "../../api";
import { getToken } from "../../api/http";
import type { ItineraryDay, SharedTrip } from "../../api/types";

/** 游客打开分享链接看到的只读行程页：不用登录，数据由后端脱敏（没有金额、预约标记和账号信息） */
const shared = ref<SharedTrip | null>(null);
const loading = ref(true);
const error = ref("");

onLoad((query) => {
  const token = query?.token;
  if (!token) {
    error.value = "链接不完整";
    loading.value = false;
    return;
  }
  api.sharedTrip(token)
    .then((v) => (shared.value = v))
    .catch((e) => (error.value = e instanceof Error && e.message ? e.message : "链接不存在或已关闭"))
    .finally(() => (loading.value = false));
});

const stays = computed(() => shared.value?.itinerary.stays || []);

const metaLine = computed(() => {
  const s = shared.value;
  if (!s) return "";
  const parts: string[] = [];
  if (s.startDate && s.endDate) parts.push(`${cnDate(s.startDate)} – ${cnDate(s.endDate)}`);
  if (s.destination) parts.push(s.destination);
  if (s.people) parts.push(`${s.people} 人`);
  return parts.join(" · ");
});

function cnDate(d?: string | null) {
  if (!d) return "";
  const [, m, day] = d.split("-");
  return `${Number(m)}月${Number(day)}日`;
}

const TYPE_LABEL: Record<string, string> = { SPOT: "景点", FOOD: "吃饭", HOTEL: "住宿", TRANSPORT: "交通", FREE: "自由活动" };
function typeLabel(t: string) {
  return TYPE_LABEL[t] || "";
}

const MODE_LABEL: Record<string, string> = { WALK: "步行", TRANSIT: "地铁公交", DRIVE: "打车" };

/** 相邻两项之间那段路的一句话概括 */
function legAfter(d: ItineraryDay, index: number) {
  const from = d.items[index]?.id;
  const to = d.items[index + 1]?.id;
  if (!from || !to) return "";
  const leg = (d.legs || []).find((l) => l.from === from && l.to === to);
  if (!leg || !leg.minutes) return "";
  return `↓ ${MODE_LABEL[leg.mode] || "路上"}约 ${leg.minutes} 分钟`;
}

function toStart() {
  uni.reLaunch({ url: getToken() ? "/pages/home/home" : "/pages/login/login" });
}
</script>

<style scoped>
.page { padding: 12px; display: flex; flex-direction: column; gap: 10px; min-height: 100vh; box-sizing: border-box; background: var(--bg); }
.small { font-size: 12px; }

.state { display: flex; flex-direction: column; align-items: center; gap: 10px; padding: 110px 24px; }
.state-title { font-size: 17px; font-weight: 600; }
.state-btn { margin-top: 8px; }

.hero { display: flex; flex-direction: column; gap: 6px; }
.title { font-size: 18px; font-weight: 600; line-height: 1.4; }

.day { display: flex; flex-direction: column; }
.day-head { display: flex; align-items: baseline; gap: 8px; margin-bottom: 4px; }
.day-no { font-size: 15px; font-weight: 600; }

.item { display: flex; gap: 10px; padding: 7px 0; }
.item + .item, .leg + .item { border-top: 1px solid var(--line); }
.item-time { width: 40px; flex: none; padding-top: 2px; }
.item-body { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.item-line { display: flex; align-items: center; gap: 6px; }
.tag { flex: none; font-size: 11px; color: var(--muted); border: 1px solid var(--line); border-radius: 4px; padding: 0 4px; line-height: 16px; }
.item-name { font-size: 14px; font-weight: 500; }
.leg { padding: 2px 0 2px 50px; }
.tips { line-height: 1.6; white-space: pre-wrap; }

.footer { display: flex; flex-direction: column; align-items: center; gap: 12px; padding: 18px 0 34px; }
</style>
