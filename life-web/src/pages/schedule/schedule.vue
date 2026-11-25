<template>
  <Shell :active="tab === 'trips' ? 'trips' : 'schedule'">
  <view class="page-wrap arrange">
    <template v-if="tab === 'trips'">
      <view class="head">
        <text class="page-title">我的行程</text>
        <text class="link" @click="backToToday">‹ 回到今天</text>
      </view>
      <TripsView ref="tripsView" />
    </template>
    <template v-else>
    <view class="head">
      <view class="head-text">
        <view class="page-title">{{ title }}</view>
        <view class="page-sub">{{ sub }}</view>
      </view>
      <view class="seg" role="tablist">
        <view class="seg-item" :class="{ on: view === 'day' && date === today }" role="tab" @click="pickDay(today)">今天</view>
        <view class="seg-item" :class="{ on: view === 'day' && date === tomorrow }" role="tab" @click="pickDay(tomorrow)">明天</view>
        <view class="seg-item" :class="{ on: view === 'week' }" role="tab" @click="openWeek">本周</view>
        <view class="seg-item" :class="{ on: view === 'all' }" role="tab" @click="openAll">全部</view>
      </view>
    </view>

    <!-- 某一天：时间线；电脑上右边是地图和本周 -->
    <view v-if="view === 'day'" class="day-wrap" :class="{ wide }">
      <view class="day-main">
        <DayTimeline :agenda="agenda" :is-today="date === today" :tomorrow="tomorrowAgenda" @open="openEntry" @tomorrow="pickDay(tomorrow)" />
      </view>
      <view v-if="wide" class="day-side">
        <RouteMap v-if="stops.length" :stops="stops" color="0071E3" :w="640" :h="420" empty-text="这天的安排没有地点" />
        <view v-else class="card muted map-empty">这天的安排没有地点，地图上没有可画的</view>
        <view class="section-title">本周</view>
        <WeekView strip :start="weekOf(date)" :today="today" :active="date" @pick="pickDay" />
      </view>
    </view>

    <!-- 本周：每天一行，点进去看那天 -->
    <template v-else-if="view === 'week'">
      <view class="week-nav">
        <text class="link" @click="weekStart = addDays(weekStart, -7)">‹ 上一周</text>
        <text class="muted">{{ weekRange }}</text>
        <text class="link" @click="weekStart = addDays(weekStart, 7)">下一周 ›</text>
      </view>
      <WeekView ref="weekView" :start="weekStart" :today="today" @pick="pickDay" />
    </template>

    <!-- 全部：原来的日程列表和新建表单 -->
    <template v-else>
    <view class="top">
      <text class="muted">未来 60 天</text>
      <button class="btn small" @click="showForm = !showForm">{{ showForm ? "收起" : "新建日程" }}</button>
    </view>

    <view v-if="showForm" class="card form">
      <input id="event-title" v-model="form.title" class="input" placeholder="做什么，比如：交电费" />
      <view class="row">
        <picker mode="date" :value="form.date" @change="form.date = $event.detail.value">
          <view class="input picker">{{ form.date }}</view>
        </picker>
        <picker mode="time" :value="form.time" @change="form.time = $event.detail.value">
          <view class="input picker">{{ form.time }}</view>
        </picker>
      </view>
      <input id="event-location" v-model="form.location" class="input" placeholder="地点（可不填）" />
      <picker :range="remindLabels" :value="form.remindIndex" @change="form.remindIndex = Number($event.detail.value)">
        <view class="input picker">提醒：{{ remindLabels[form.remindIndex] }}</view>
      </picker>
      <button class="btn" :disabled="!form.title.trim() || saving" @click="create">保存</button>
    </view>

    <view v-if="loaded && !groups.length" class="empty">
      最近没有日程。<br />可以在对话里说"明天早上 8 点提醒我交电费"。
    </view>

    <view v-for="g in groups" :key="g.day">
      <view class="section-title">{{ g.label }}</view>
      <view class="card day">
        <view v-for="e in g.events" :key="e.id" class="event" @click="openDetail(e)">
          <text class="time">{{ e.allDay ? "全天" : hm(new Date(e.startAt)) }}</text>
          <view class="event-body">
            <view class="event-title">{{ e.title }}</view>
            <view v-if="e.location" class="muted small">{{ e.location }}</view>
          </view>
          <text v-if="e.source !== 'USER'" class="chip" :class="e.source === 'TRAVEL' ? 'travel' : ''">
            {{ SOURCE[e.source] || e.source }}
          </text>
          <text class="del" @click.stop="remove(e)">删除</text>
        </view>
      </view>
    </view>
    </template>

    </template>
  </view>

  <!-- 加一件事：跟星络说，或者手动填 -->
  <view v-if="tab !== 'trips'" class="fab" :class="{ wide }" aria-label="加一件事" @click="addOne">
    <Icon name="plus" :size="24" color="#fff" />
  </view>

  <view v-if="detail" class="sheet-mask" @click.self="closeDetail">
    <view class="sheet">
      <view class="sheet-bar" />
      <view class="d-title">{{ detail.title }}</view>
      <view class="d-row"><Icon name="clock" :size="15" color="var(--muted)" /><text>{{ whenText(detail) }}</text></view>
      <view v-if="detail.location" class="d-row"><Icon name="pin" :size="15" color="var(--muted)" /><text>{{ detail.location }}</text></view>
      <view v-if="detailEntry && leaveText(detailEntry)" class="d-row"><Icon name="car" :size="15" color="var(--muted)" /><text>{{ leaveText(detailEntry) }}</text></view>
      <view v-if="detail.description" class="d-desc">{{ detail.description }}</view>
      <view v-if="detail.source !== 'USER'" class="d-row muted small">来自{{ SOURCE[detail.source] || detail.source }}</view>
      <view v-if="detail.location" class="d-acts">
        <button class="btn" @click="goNav">导航</button>
        <button class="btn ghost" @click="goTaxi">{{ detailEntry && canGo(detailEntry) ? taxiText(detailEntry) : "打车" }}</button>
      </view>
      <view class="muted small">叫车和付款在高德里确认，星络不会替你下单。</view>
      <view class="d-foot">
        <text class="del" @click="remove(detail)">删除这条日程</text>
        <text class="d-close" @click="closeDetail">关闭</text>
      </view>
    </view>
  </view>
  </Shell>
</template>

<script setup lang="ts">
import Shell from "../../components/Shell.vue";
import { computed, reactive, ref, watch } from "vue";
import { onLoad, onShow } from "@dcloudio/uni-app";
import { api } from "../../api";
import { showError } from "../../api/http";
import type { AgendaEntry, ScheduleEvent, TodayAgenda, WeatherToday } from "../../api/types";
import Icon from "../../components/Icon.vue";
import DayTimeline from "../../components/DayTimeline.vue";
import RouteMap from "../../components/RouteMap.vue";
import TripsView from "../../components/TripsView.vue";
import WeekView from "../../components/WeekView.vue";
import { addDays, dayLabel, hm, mdw, toOffsetIso, ymd } from "../../utils/format";
import { currentCity, type MapStop } from "../../utils/place";
import { useWide } from "../../utils/screen";
import { canGo, leaveText, navigate, openEventLater, searchPlace, takePendingEvent, takeTaxi, taxiText } from "../../utils/today";

const SOURCE: Record<string, string> = { TRAVEL: "出游", FITNESS: "健身", AI: "助手" };
const REMINDS: { label: string; minutes: number | null }[] = [
  { label: "不提醒", minutes: null },
  { label: "准时", minutes: 0 },
  { label: "提前 15 分钟", minutes: 15 },
  { label: "提前 30 分钟", minutes: 30 },
  { label: "提前 1 小时", minutes: 60 },
  { label: "提前 1 天", minutes: 1440 },
];
const remindLabels = REMINDS.map((r) => r.label);

const events = ref<ScheduleEvent[]>([]);
const loaded = ref(false);
const showForm = ref(false);
const saving = ref(false);
const form = reactive({ title: "", date: ymd(new Date(Date.now() + 86400000)), time: "09:00", location: "", remindIndex: 3 });

/** 按本地日期分组，组内按时间排。 */
const groups = computed(() => {
  const map = new Map<string, ScheduleEvent[]>();
  for (const e of [...events.value].sort((a, b) => a.startAt.localeCompare(b.startAt))) {
    const day = ymd(new Date(e.startAt));
    if (!map.has(day)) map.set(day, []);
    map.get(day)!.push(e);
  }
  return [...map.entries()].map(([day, list]) => ({ day, label: dayLabel(new Date(day + "T00:00:00")), events: list }));
});

/** 正在看详情的日程；从首页点进来时 detailEntry 带着首页查好的坐标和路程 */
const detail = ref<ScheduleEvent | null>(null);
const detailEntry = ref<AgendaEntry | null>(null);
const city = currentCity();

/** 页面看的是安排还是行程：链接带 ?tab=trips 时看行程（"我的行程"入口都进这里） */
const tab = ref<"schedule" | "trips">("schedule");
const tripsView = ref<InstanceType<typeof TripsView> | null>(null);
let shown = false;

const wide = useWide();
const today = ymd(new Date());
const tomorrow = addDays(today, 1);
const WEEK = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"];

/** 安排看哪种：某一天的时间线、本周、全部日程列表；date 是看的那天 */
const view = ref<"day" | "week" | "all">("day");
const date = ref(today);
const weekStart = ref(weekOf(today));
const agenda = ref<TodayAgenda | null>(null);
const weather = ref<WeatherToday | null>(null);
const weekView = ref<InstanceType<typeof WeekView> | null>(null);
/** 明天的安排：只在今天的事都结束了（或今天没有）时读，用来预告明天 */
const tomorrowAgenda = ref<TodayAgenda | null>(null);

onLoad((q) => {
  if (q?.tab === "trips") tab.value = "trips";
  if (q?.new) {
    view.value = "all";
    showForm.value = true;
  }
  if (q?.date && /^\d{4}-\d{2}-\d{2}$/.test(q.date)) date.value = q.date;
  // 从推送点进来的（出门提醒、日程提醒）：打开那条日程
  if (q?.event && /^\d+$/.test(q.event)) openEventLater(Number(q.event));
});

// 回到页面时刷新当前看的内容（行程第一次由组件自己加载）
onShow(() => {
  if (tab.value === "trips") {
    if (shown) tripsView.value?.load();
  } else refresh();
  shown = true;
});

watch(tab, (t) => {
  if (t === "schedule") refresh();
});

/** 按当前看的内容重新加载：某天读那天的安排，本周让周视图重读，全部读 60 天日程 */
function refresh() {
  if (view.value === "day") loadDay();
  else if (view.value === "week") weekView.value?.load();
  else load();
}

/** 读某天的安排（带路程和来不及的标记）；今天顺便读天气 */
async function loadDay() {
  const d = date.value;
  agenda.value = null;
  if (d === today) tomorrowAgenda.value = null;
  try {
    const a = await api.today(city, d === today ? undefined : d);
    if (d === date.value) agenda.value = a;
    if (d === today && a.entries.every((e) => e.past)) {
      api.today(city, tomorrow).then((t) => (tomorrowAgenda.value = t)).catch(() => {});
    }
    // 首页点了某件事、或从推送点进来的：打开它的详情
    const p = takePendingEvent();
    if (p) {
      const list = await api.events(d, addDays(d, 1));
      detail.value = list.find((x) => x.id === p.id) || null;
      detailEntry.value = p.entry || a.entries.find((x) => x.kind === "EVENT" && x.id === String(p.id)) || null;
    }
  } catch (e) {
    showError(e);
    agenda.value = { date: d, entries: [], trip: null, home: null };
  }
  if (d === today && !weather.value) api.weatherToday(city).then((w) => (weather.value = w)).catch(() => {});
}

/** 那天所在那周的周一 */
function weekOf(day: string): string {
  const w = mdw(new Date(day + "T00:00:00+08:00")).week;
  return addDays(day, -((w + 6) % 7));
}

function pickDay(d: string) {
  view.value = "day";
  date.value = d;
  loadDay();
}

function openWeek() {
  view.value = "week";
  weekStart.value = weekOf(date.value);
}

function openAll() {
  view.value = "all";
  load();
}

function backToToday() {
  tab.value = "schedule";
  view.value = "day";
  date.value = today;
}

/** 标题：某天是"今天 · 11月13日 周四"，本周、全部各有自己的 */
const title = computed(() => {
  if (view.value === "week") return "本周";
  if (view.value === "all") return "全部日程";
  return dayLabel(new Date(date.value + "T00:00:00+08:00"));
});

const sub = computed(() => {
  if (view.value === "week") return "每天几件事，点进去看那天怎么走";
  if (view.value === "all") return "未来 60 天，可以新建和删除";
  const w = weather.value;
  if (date.value === today && w) return `${city} · ${w.text} ${w.tempMin}–${w.tempMax}°C`;
  return city;
});

const weekRange = computed(() => {
  const a = mdw(new Date(weekStart.value + "T00:00:00+08:00"));
  const b = mdw(new Date(addDays(weekStart.value, 6) + "T00:00:00+08:00"));
  return `${a.month}月${a.day}日 – ${a.month === b.month ? "" : b.month + "月"}${b.day}日 · ${WEEK[1]}到${WEEK[0]}`;
});

/** 电脑版地图上的点：有坐标的各项，按时间顺序连线 */
const stops = computed<MapStop[]>(() =>
  (agenda.value?.entries || [])
    .filter((e) => e.lng != null && e.lat != null && e.time !== "全天")
    .map((e) => ({ id: e.kind + e.id, name: e.title, lng: e.lng as number, lat: e.lat as number })),
);

/** 点时间线上的一项：行程项去行程详情，日程打开详情（带上算好的路程） */
async function openEntry(e: AgendaEntry) {
  if (e.kind === "TRIP" && e.tripId) {
    uni.navigateTo({ url: `/pages/trips/detail?id=${e.tripId}` });
    return;
  }
  try {
    const list = await api.events(date.value, addDays(date.value, 1));
    detail.value = list.find((x) => String(x.id) === e.id) || null;
    detailEntry.value = detail.value ? e : null;
  } catch (err) {
    showError(err);
  }
}

/** 右下角"＋"：跟星络说（去对话页）或者手动填写（全部日程的新建表单） */
function addOne() {
  uni.showActionSheet({
    itemList: ["跟星络说", "手动填写"],
    success: (res) => {
      if (res.tapIndex === 0) {
        uni.switchTab({ url: "/pages/chat/chat" });
      } else {
        openAll();
        showForm.value = true;
      }
    },
  });
}

/** 读今天起 60 天内的日程；首页点了某一项进来的，读完打开它的详情。 */
async function load() {
  const today = new Date();
  try {
    events.value = await api.events(ymd(today), ymd(new Date(today.getTime() + 60 * 86400000)));
    const p = takePendingEvent();
    if (p) {
      detail.value = events.value.find((e) => e.id === p.id) || null;
      detailEntry.value = p.entry || null;
    }
  } catch (e) {
    showError(e);
  } finally {
    loaded.value = true;
  }
}

/** 按表单新建日程，成功后收起表单并刷新。 */
async function create() {
  saving.value = true;
  try {
    await api.createEvent({
      title: form.title.trim(),
      startAt: toOffsetIso(form.date, form.time),
      location: form.location.trim() || undefined,
      remindMinutesBefore: REMINDS[form.remindIndex].minutes,
    });
    form.title = "";
    form.location = "";
    showForm.value = false;
    uni.showToast({ title: "已保存", icon: "success" });
    await load();
  } catch (e) {
    showError(e);
  } finally {
    saving.value = false;
  }
}

function openDetail(e: ScheduleEvent) {
  detail.value = e;
  detailEntry.value = null;
}

function closeDetail() {
  detail.value = null;
  detailEntry.value = null;
}

/** 详情里的时间：日期、几点到几点（全天的写全天） */
function whenText(e: ScheduleEvent): string {
  const start = new Date(e.startAt);
  const day = dayLabel(new Date(ymd(start) + "T00:00:00"));
  if (e.allDay) return `${day} 全天`;
  return `${day} ${hm(start)}${e.endAt ? ` – ${hm(new Date(e.endAt))}` : ""}`;
}

/** 导航：首页查到了坐标就直接导航，否则在高德里搜这个地点 */
function goNav() {
  const e = detailEntry.value;
  if (e && canGo(e)) navigate(e);
  else if (detail.value?.location) searchPlace(detail.value.location, city);
}

function goTaxi() {
  const e = detailEntry.value;
  if (e && canGo(e)) takeTaxi(e);
  else if (detail.value?.location) searchPlace(detail.value.location, city);
}

/** 删除前确认，提醒会一起删掉。 */
function remove(e: ScheduleEvent) {
  uni.showModal({
    title: "删除日程",
    content: `删除"${e.title}"？相关提醒也会取消。`,
    confirmText: "删除",
    confirmColor: "#B4442F",
    success: async (res) => {
      if (!res.confirm) return;
      try {
        await api.deleteEvent(e.id);
        closeDetail();
        refresh();
      } catch (err) {
        showError(err);
      }
    },
  });
}
</script>

<style scoped>
.head { display: flex; align-items: flex-end; justify-content: space-between; gap: 12px 16px; flex-wrap: wrap; }
.head-text { display: flex; flex-direction: column; gap: 2px; }
.head .link { white-space: nowrap; }
.day-wrap { display: flex; flex-direction: column; gap: 16px; }
.day-wrap.wide { display: grid; grid-template-columns: minmax(0, 440px) minmax(0, 1fr); gap: 24px; align-items: start; }
.day-side { display: flex; flex-direction: column; gap: 12px; position: sticky; top: 72px; }
.day-side .section-title { margin: 4px 2px -4px; }
.map-empty { padding: 40px 16px; text-align: center; }
.week-nav { display: flex; justify-content: space-between; align-items: center; gap: 8px; font-size: 14px; }
.fab { position: fixed; right: 20px; bottom: calc(var(--window-bottom, 0px) + 20px + env(safe-area-inset-bottom, 0px)); z-index: 50; width: 52px; height: 52px; border-radius: 50%; background: var(--accent); display: flex; align-items: center; justify-content: center; box-shadow: 0 4px 16px rgba(0, 0, 0, 0.18); cursor: pointer; }
.fab.wide { right: 40px; bottom: 40px; }
.top { display: flex; align-items: center; justify-content: space-between; margin: 0 4px; }
.top .btn { margin: 0; }
.form { display: flex; flex-direction: column; gap: 10px; margin-top: 12px; }
.form .btn { margin: 0; }
.row { display: flex; gap: 10px; }
.row picker { flex: 1; }
.picker { display: flex; align-items: center; width: 100%; }
.day { padding: 4px 16px; }
.event {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
  border-bottom: 1px solid var(--line);
}
.event:last-child { border-bottom: none; }
.time { width: 44px; flex-shrink: 0; font-variant-numeric: tabular-nums; color: var(--accent); font-weight: 600; }
.event-body { flex: 1; min-width: 0; }
.event-title { word-break: break-word; }
.small { font-size: 13px; }
.del { font-size: 13px; color: var(--muted); cursor: pointer; flex-shrink: 0; }
.del:hover { color: var(--danger); }
.event { cursor: pointer; }
.sheet-mask { position: fixed; inset: 0; z-index: 200; background: rgba(15, 23, 42, 0.45); display: flex; align-items: flex-end; justify-content: center; }
.sheet { width: 100%; max-width: 520px; background: var(--surface); border-radius: 18px 18px 0 0; padding: 10px 18px calc(18px + env(safe-area-inset-bottom, 0px)); display: flex; flex-direction: column; gap: 10px; box-sizing: border-box; }
.sheet-bar { width: 36px; height: 4px; border-radius: 2px; background: var(--line); align-self: center; }
.d-title { font-size: 18px; font-weight: 800; }
.d-row { display: flex; align-items: center; gap: 8px; font-size: 14px; }
.d-desc { font-size: 14px; color: var(--muted); white-space: pre-wrap; }
.d-acts { display: flex; gap: 10px; }
.d-acts .btn { flex: 1; margin: 0; }
.d-foot { display: flex; justify-content: space-between; padding-top: 6px; border-top: 1px solid var(--line); }
.d-close { font-size: 13px; color: var(--accent); cursor: pointer; }
@media (min-width: 1024px) { .sheet-mask { align-items: center; } .sheet { border-radius: 18px; } }
@media (min-width: 1024px) {
  .page, .container { max-width: 1180px; padding: 24px 28px; }
  .list { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
}
</style>
