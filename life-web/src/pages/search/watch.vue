<template>
  <Shell active="flight">
    <view class="page-wrap watch-page">
      <view class="head">
        <view>
          <view class="page-title">机票盯价</view>
          <view class="page-sub">每小时去飞猪、携程、美团等平台查一次最低价，所有航线合成一条推送到手机；23 点到早上 7 点不查不推，页面上随时能看。</view>
        </view>
      </view>

      <view v-if="loaded && !hasChannel" class="notice" @click="go('/pages/me/me')">
        还没设置推送渠道：在「我的」里填 Bark 设备 key 才能收到每小时的汇总 ›
      </view>

      <!-- 新增：出发、到达、日期、目标价 -->
      <view class="card add">
        <view class="add-row">
          <input id="watch-origin" v-model="form.origin" class="input city" placeholder="出发城市" />
          <view class="arrow" @click="swap"><Icon name="swap" :size="16" color="var(--muted)" /></view>
          <input id="watch-destination" v-model="form.destination" class="input city" placeholder="到达城市" />
        </view>
        <view class="add-row">
          <picker mode="date" :value="form.date" :start="today" @change="form.date = $event.detail.value">
            <view class="input field">{{ form.date ? cnDay(form.date) : "出发日期" }}</view>
          </picker>
          <input id="watch-target" v-model="form.target" class="input target" type="number" placeholder="目标价（选填）" />
          <button class="btn add-btn" :disabled="adding || !canAdd" @click="add">{{ adding ? "正在查现价…" : "开始盯" }}</button>
        </view>
        <view class="add-row opts">
          <view class="opt" :class="{ on: form.nearby }" @click="form.nearby = !form.nearby">
            <Icon :name="form.nearby ? 'check' : 'circle'" :size="14" :color="form.nearby ? 'var(--accent)' : 'var(--muted)'" />附近机场一起盯（深圳连香港、广州）
          </view>
          <view class="opt" :class="{ on: form.directOnly }" @click="form.directOnly = !form.directOnly">
            <Icon :name="form.directOnly ? 'check' : 'circle'" :size="14" :color="form.directOnly ? 'var(--accent)' : 'var(--muted)'" />只看直飞
          </view>
        </view>
        <view class="hint">也可以在对话里说一句"帮我盯着 2 月 3 号深圳或附近飞巴厘岛的直飞机票"。往返要分别盯去程和回程。</view>
      </view>

      <view v-if="!loaded" class="state">加载中…</view>
      <view v-else-if="error" class="state">{{ error }} <text class="link" @click="load">重试</text></view>
      <view v-else-if="!list.length" class="empty">还没有在盯的航线。填上面的表单，或者在对话里让星络帮你盯。</view>

      <view v-else class="list">
        <view v-for="w in list" :key="w.id" class="row" :class="{ off: w.status !== 'ACTIVE' }">
          <view class="row-head">
            <view class="route">
              {{ origins(w).join(" / ") }} → {{ w.destination }}
              <text class="date">{{ cnDay(w.depDate) }}</text>
              <text v-if="w.directOnly" class="tag">只看直飞</text>
              <text v-if="w.cabin !== 'ECONOMY'" class="tag">{{ w.cabin === "FIRST" ? "头等" : "公务" }}</text>
              <text v-if="w.status === 'PAUSED'" class="tag">已暂停</text>
              <text v-else-if="w.status === 'DONE'" class="tag">已过期</text>
            </view>
            <view class="acts">
              <text class="link" @click="toggleHistory(w)">{{ open[w.id] ? "收起" : "走势" }}</text>
              <text class="link" @click="compare(w)">比价</text>
              <text v-if="w.status !== 'DONE'" class="link" :class="{ busy: checking[w.id] }" @click="check(w)">{{ checking[w.id] ? "查价中…" : "现在查" }}</text>
              <text v-if="w.status !== 'DONE'" class="link muted-link" @click="pause(w)">{{ w.status === "PAUSED" ? "继续" : "暂停" }}</text>
              <text class="link muted-link" @click="remove(w)">删除</text>
            </view>
          </view>

          <view v-if="w.lastPrice != null" class="price-line">
            <text class="price">¥{{ w.lastPrice }}</text>
            <text v-if="origins(w).length > 1 && w.lastOrigin" class="from">{{ w.lastOrigin }}出发</text>
            <text class="platform" @click="openUrl(w.lastUrl)">{{ w.lastPlatform }}<text v-if="w.lastFlightNo"> {{ w.lastFlightNo }}</text></text>
            <text v-if="w.prevPrice != null && w.prevPrice !== w.lastPrice" class="diff" :class="w.lastPrice < w.prevPrice ? 'down' : 'up'">
              {{ w.lastPrice < w.prevPrice ? "↓" : "↑" }}{{ Math.abs(w.lastPrice - w.prevPrice) }}
            </text>
            <text v-else-if="w.prevPrice != null" class="muted small">持平</text>
            <text v-if="w.lowestPrice != null && w.lowestPrice < w.lastPrice" class="muted small">最低 ¥{{ w.lowestPrice }}</text>
            <text v-else-if="w.lowestPrice != null && w.prevPrice != null && w.lastPrice < w.prevPrice" class="small down">新低</text>
            <text v-if="w.targetPrice" class="small" :class="w.lastPrice <= w.targetPrice ? 'down' : 'muted'">
              目标 ¥{{ w.targetPrice }}{{ w.lastPrice <= w.targetPrice ? " ✓" : "" }}
            </text>
          </view>
          <view v-else class="price-line muted small">{{ w.lastError || "还没查到价格" }}</view>
          <view v-if="origins(w).length > 1 && byOrigin(w).length" class="sub small muted">
            <text v-for="o in byOrigin(w)" :key="o.city" class="by-origin">{{ o.city }} {{ o.price == null ? "无" : "¥" + o.price }}</text>
          </view>
          <view class="sub small muted">
            <text v-if="w.lastCheckedAt">查于 {{ ago(w.lastCheckedAt) }}</text>
            <text v-if="w.lastPrice != null && w.lastError"> · 这次没查到，是上次的价</text>
          </view>

          <!-- 这次查到的航班：直飞在前，再按价格 -->
          <view v-if="flights(w).length" class="flights">
            <view class="ftable">
              <view class="frow fhead">
                <text v-if="origins(w).length > 1" class="fc fc-origin">出发</text>
                <text class="fc fc-no">航班</text>
                <text class="fc fc-air">航司</text>
                <text class="fc fc-time">起飞 → 到达</text>
                <text class="fc fc-dur">全程</text>
                <text class="fc fc-price">价格</text>
              </view>
              <view v-for="(f, i) in (allFlights[w.id] ? flights(w) : flights(w).slice(0, 5))" :key="i" class="frow" :class="{ direct: !f.transfer }" @click="openUrl(f.url)">
                <text v-if="origins(w).length > 1" class="fc fc-origin">{{ f.origin }}</text>
                <text class="fc fc-no">{{ f.flightNo }}</text>
                <text class="fc fc-air">{{ f.airline }}</text>
                <text class="fc fc-time">{{ f.dep }} → {{ f.arr }}{{ f.nextDay ? " +1" : "" }}<text class="small muted"> {{ f.transfer ? "经" + (f.via || "中转") : "直飞" }}</text></text>
                <text class="fc fc-dur">{{ dur(f.minutes) }}</text>
                <text class="fc fc-price">¥{{ f.price }}<text class="small muted"> {{ f.platform }}</text></text>
              </view>
            </view>
            <text v-if="flights(w).length > 5" class="link small" @click="allFlights[w.id] = !allFlights[w.id]">{{ allFlights[w.id] ? "收起" : `全部 ${flights(w).length} 班` }}</text>
          </view>

          <!-- 价格走势：最近 48 个点 -->
          <view v-if="open[w.id]" class="history">
            <view v-if="!history[w.id]" class="small muted">加载中…</view>
            <view v-else-if="!history[w.id]!.length" class="small muted">还没有价格记录</view>
            <template v-else>
              <view class="bars">
                <view v-for="p in [...history[w.id]!].reverse()" :key="p.id" class="bar-wrap" :title="`${queriedAt(p.checkedAt)} ¥${p.price}`">
                  <view class="bar" :style="{ height: barHeight(history[w.id]!, p.price) }" />
                </view>
              </view>
              <view class="points">
                <view v-for="p in history[w.id]!.slice(0, 8)" :key="p.id" class="point small">
                  <text class="muted">{{ queriedAt(p.checkedAt) }}</text>
                  <text>¥{{ p.price }}</text>
                  <text class="muted">{{ p.origin && origins(w).length > 1 ? p.origin + " " : "" }}{{ p.platform }}{{ p.flightNo ? " " + p.flightNo : "" }}</text>
                </view>
              </view>
            </template>
          </view>
        </view>
      </view>
    </view>
  </Shell>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { onShow } from "@dcloudio/uni-app";
import { api } from "../../api";
import { showError } from "../../api/http";
import type { FlightWatch, FlightWatchFlight, FlightWatchPrice } from "../../api/types";
import Icon from "../../components/Icon.vue";
import Shell from "../../components/Shell.vue";
import { ago, openUrl, queriedAt, weekday, ymd } from "../../utils/format";

/**
 * 机票盯价：列出在盯的航线和最新价、涨跌、历史最低、目标价；可以新增、现在查一次、暂停、删除、看走势。
 * 推送本身由后端每小时发一条汇总，这里只是看和管理。
 */
const list = ref<FlightWatch[]>([]);
const hasChannel = ref(true);
const loaded = ref(false);
const error = ref("");
const adding = ref(false);
const checking = reactive<Record<number, boolean>>({});
const open = reactive<Record<number, boolean>>({});
const history = reactive<Record<number, FlightWatchPrice[] | undefined>>({});
/** 哪些盯价展开了全部航班 */
const allFlights = reactive<Record<number, boolean>>({});
const today = ymd(new Date());
const form = reactive({ origin: "", destination: "", date: "", target: "", nearby: false, directOnly: false });
const canAdd = computed(() => form.origin.trim() && form.destination.trim() && form.date);

onShow(load);

async function load() {
  try {
    const r = await api.flightWatches();
    list.value = r.watches;
    hasChannel.value = r.hasChannel;
    error.value = "";
  } catch (e) {
    error.value = e instanceof Error ? e.message : "没加载出来";
  } finally {
    loaded.value = true;
  }
}

/** 全部出发城市：主出发地在前，一起盯的附近城市在后 */
function origins(w: FlightWatch): string[] {
  const extra = (w.extraOrigins || "").split(",").map((c) => c.trim()).filter(Boolean);
  return [w.origin, ...extra.filter((c) => c !== w.origin)];
}

/** 各出发地这次的最低价（后端存的 JSON），解析不了就不显示 */
function byOrigin(w: FlightWatch): { city: string; price: number | null }[] {
  try {
    const m = JSON.parse(w.originPrices || "{}") as Record<string, number | null>;
    return Object.entries(m).map(([city, price]) => ({ city, price }));
  } catch {
    return [];
  }
}

/** 这次查到的航班（后端存的 JSON，直飞在前），解析不了就不显示 */
function flights(w: FlightWatch): FlightWatchFlight[] {
  try {
    const l = JSON.parse(w.topFlights || "[]");
    return Array.isArray(l) ? (l as FlightWatchFlight[]) : [];
  } catch {
    return [];
  }
}

/** 315 分钟显示成 5h15m */
function dur(minutes?: number | null) {
  if (!minutes) return "";
  return `${Math.floor(minutes / 60)}h${minutes % 60 ? (minutes % 60) + "m" : ""}`;
}

/** "2026-12-20" 显示成"12/20 周日" */
function cnDay(date: string) {
  return `${Number(date.slice(5, 7))}/${Number(date.slice(8, 10))} ${weekday(date)}`;
}

function swap() {
  [form.origin, form.destination] = [form.destination, form.origin];
}

/** 新增并马上查一次现价（十几秒） */
async function add() {
  if (!canAdd.value || adding.value) return;
  adding.value = true;
  try {
    const target = Number(form.target);
    const w = await api.addFlightWatch({
      origin: form.origin.trim(),
      destination: form.destination.trim(),
      date: form.date,
      targetPrice: target > 0 ? target : null,
      nearby: form.nearby,
      directOnly: form.directOnly,
    });
    list.value = [w, ...list.value.filter((x) => x.id !== w.id)];
    form.target = "";
    uni.showToast({ title: w.lastPrice != null ? `现价 ¥${w.lastPrice}，开始盯了` : "开始盯了", icon: "none" });
  } catch (e) {
    showError(e);
  } finally {
    adding.value = false;
  }
}

function replace(w: FlightWatch) {
  list.value = list.value.map((x) => (x.id === w.id ? w : x));
}

async function check(w: FlightWatch) {
  if (checking[w.id]) return;
  checking[w.id] = true;
  try {
    replace(await api.checkFlightWatch(w.id));
    if (open[w.id]) history[w.id] = await api.flightWatchPrices(w.id);
  } catch (e) {
    showError(e);
  } finally {
    checking[w.id] = false;
  }
}

async function pause(w: FlightWatch) {
  try {
    replace(await api.pauseFlightWatch(w.id, w.status !== "PAUSED"));
  } catch (e) {
    showError(e);
  }
}

function remove(w: FlightWatch) {
  uni.showModal({
    title: "删除盯价",
    content: `不再盯 ${origins(w).join("/")} → ${w.destination} ${cnDay(w.depDate)} 的机票？`,
    confirmText: "删除",
    confirmColor: "#C4372B",
    success: async (r) => {
      if (!r.confirm) return;
      try {
        await api.removeFlightWatch(w.id);
        list.value = list.value.filter((x) => x.id !== w.id);
      } catch (e) {
        showError(e);
      }
    },
  });
}

async function toggleHistory(w: FlightWatch) {
  open[w.id] = !open[w.id];
  if (open[w.id] && !history[w.id]) {
    try {
      history[w.id] = await api.flightWatchPrices(w.id);
    } catch (e) {
      history[w.id] = [];
      showError(e);
    }
  }
}

/** 柱子高度：最低价 20%、最高价 100%，都一样就一半 */
function barHeight(points: FlightWatchPrice[], price: number) {
  const prices = points.map((p) => p.price);
  const min = Math.min(...prices);
  const max = Math.max(...prices);
  if (max === min) return "50%";
  return `${20 + ((price - min) / (max - min)) * 80}%`;
}

/** 去机票比价页看这天的全部航班：几个出发地一起盯的，按最便宜的那个出发地查 */
function compare(w: FlightWatch) {
  const origin = (origins(w).length > 1 && w.lastOrigin) || w.origin;
  uni.navigateTo({
    url: `/pages/search/flight?origin=${encodeURIComponent(origin)}&destination=${encodeURIComponent(w.destination)}&date=${w.depDate}`,
  });
}

function go(url: string) {
  uni.navigateTo({ url });
}
</script>

<style scoped>
.watch-page { max-width: 960px; }
.head { display: flex; align-items: flex-end; justify-content: space-between; gap: 16px; flex-wrap: wrap; }
.notice { font-size: 13px; color: var(--warn); background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius); padding: 10px 14px; cursor: pointer; }
.add { display: flex; flex-direction: column; gap: 10px; }
.add-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.city { flex: 1; min-width: 120px; }
.arrow { width: 32px; height: 32px; border-radius: 50%; border: 1px solid var(--line); display: flex; align-items: center; justify-content: center; cursor: pointer; flex-shrink: 0; }
.add-row picker { flex: 1; min-width: 140px; }
.field { display: flex; align-items: center; cursor: pointer; }
.target { width: 150px; flex: none; }
.add-btn { flex: none; min-width: 120px; }
.hint { font-size: 12px; color: var(--muted); }
.opts { gap: 16px; }
.opt { display: flex; align-items: center; gap: 6px; font-size: 13px; color: var(--muted); cursor: pointer; }
.opt.on { color: var(--ink); }
.from { font-size: 13px; font-weight: 600; }
.by-origin { margin-right: 12px; }
.state, .empty { text-align: center; padding: 48px 16px; font-size: 14px; color: var(--muted); }
.empty { background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius); }
.list { background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius); overflow: hidden; }
.row { padding: 14px 18px; border-bottom: 1px solid var(--line); display: flex; flex-direction: column; gap: 6px; }
.row:last-child { border-bottom: none; }
.row.off .route, .row.off .price-line { opacity: 0.55; }
.row-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.route { font-size: 16px; font-weight: 700; display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.date { font-size: 13px; font-weight: 500; color: var(--muted); }
.tag { font-size: 11px; font-weight: 400; padding: 1px 6px; border-radius: 4px; background: var(--surface-2); color: var(--muted); }
.acts { display: flex; gap: 14px; flex-wrap: wrap; }
.link { color: var(--accent); cursor: pointer; font-size: 14px; white-space: nowrap; }
.link.busy { color: var(--muted); }
.muted-link { color: var(--muted); }
.price-line { display: flex; align-items: baseline; gap: 10px; flex-wrap: wrap; font-size: 14px; }
.price { font-size: 22px; font-weight: 800; font-variant-numeric: tabular-nums; }
.platform { color: var(--accent); cursor: pointer; }
.diff { font-weight: 600; font-variant-numeric: tabular-nums; }
.down { color: #2e8b57; }
.up { color: #c2560c; }
.small { font-size: 12px; }
.flights { display: flex; flex-direction: column; gap: 6px; margin-top: 4px; }
.ftable { display: flex; flex-direction: column; border: 1px solid var(--line); border-radius: 8px; overflow: hidden; }
.frow { display: flex; align-items: center; gap: 8px; padding: 6px 10px; font-size: 13px; border-bottom: 1px solid var(--line); cursor: pointer; font-variant-numeric: tabular-nums; }
.frow:last-child { border-bottom: none; }
.frow.direct { background: var(--surface-2); }
.fhead { font-size: 12px; color: var(--muted); cursor: default; }
.fc { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.fc-origin { width: 44px; flex-shrink: 0; }
.fc-no { flex: 1.2; min-width: 90px; }
.fc-air { flex: 1; min-width: 60px; }
.fc-time { flex: 1.8; min-width: 150px; }
.fc-dur { width: 60px; flex-shrink: 0; }
.fc-price { width: 110px; flex-shrink: 0; text-align: right; font-weight: 600; }
.history { margin-top: 4px; padding-top: 10px; border-top: 1px dashed var(--line); display: flex; flex-direction: column; gap: 8px; }
.bars { display: flex; align-items: flex-end; gap: 3px; height: 48px; }
.bar-wrap { flex: 1; max-width: 14px; height: 100%; display: flex; align-items: flex-end; }
.bar { width: 100%; background: var(--accent); border-radius: 2px 2px 0 0; opacity: 0.75; }
.points { display: flex; flex-direction: column; gap: 2px; }
.point { display: flex; gap: 12px; font-variant-numeric: tabular-nums; }
@media (max-width: 767px) {
  .acts { gap: 12px; }
  .fc-air, .fc-dur { display: none; }
  .fc-time { min-width: 120px; }
  .fc-price { width: 90px; }
  .target { width: 120px; }
  .add-btn { width: 100%; }
}
</style>
