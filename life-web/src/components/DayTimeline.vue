<template>
  <view class="dt">
    <view v-if="!agenda" class="muted state">加载中…</view>
    <template v-else>
      <view class="summary">
        <text class="chip">{{ count }} 件事{{ count && done.length === timed.length && !allDay.length ? " · 都已完成" : "" }}</text>
        <text v-if="done.length && done.length < timed.length" class="chip">已完成 {{ done.length }} 件</text>
        <text v-if="roadMinutes" class="chip">路上共 {{ durText(roadMinutes) }}</text>
        <text v-if="lateCount" class="chip warn">{{ lateCount }} 处来不及</text>
        <text v-if="agenda.trip" class="chip travel">旅行第 {{ agenda.trip.dayNo }} / {{ agenda.trip.totalDays }} 天</text>
      </view>

      <!-- 只在今天显示：正在进行的事 > 下一件事 > 都办完了就预告明天（明天也没有就不显示） -->
      <view v-if="isToday && going" class="next">
        <text class="n-label">进行中</text>
        <text class="n-big">{{ going.title }}</text>
        <text class="n-line">{{ goingLine }}</text>
      </view>
      <view v-else-if="isToday && (next || tomorrowFirst)" class="next">
        <template v-if="next">
          <text class="n-label">下一步</text>
          <text class="n-big">{{ next.leaveAt ? `${next.leaveAt} 出门` : `${next.time} ${next.title}` }}</text>
          <text class="n-line">{{ nextLine }}</text>
          <view v-if="canGo(next)" class="n-acts">
            <button class="n-btn" @click="navigate(next)">导航</button>
            <button class="n-btn" @click="takeTaxi(next)">{{ taxiText(next) }}</button>
          </view>
        </template>
        <template v-else-if="tomorrowFirst">
          <text class="n-label">{{ count ? "今天的事都办完了 · 明天" : "今天没有安排 · 明天" }}</text>
          <text class="n-big">{{ tomorrowFirst.leaveAt ? `${tomorrowFirst.leaveAt} 出门` : `${tomorrowFirst.time} ${tomorrowFirst.title}` }}</text>
          <text class="n-line">明天 {{ tomorrow!.entries.length }} 件事，第一件 {{ tomorrowFirst.time }} {{ tomorrowFirst.title }}{{ tomorrowFirst.place ? ` · ${tomorrowFirst.place}` : "" }}</text>
          <view class="n-acts"><button class="n-btn" @click="emit('tomorrow')">看明天</button></view>
        </template>
      </view>

      <view v-if="!agenda.home && hasPlace" class="notice warn">
        <text>还没设家的地址，第一件事几点出门算不出来。</text>
        <text class="link" @click="goMe">去设置 ›</text>
      </view>

      <view v-if="!timed.length && !allDay.length" class="empty">
        这天还没有安排。<br />在下面说一句，比如"明天下午三点去华西医院拿报告"。
      </view>

      <view v-if="allDay.length" class="allday">
        <view v-for="e in allDay" :key="e.kind + e.id" class="ad-item" @click="emit('open', e)">
          <text class="chip">全天</text><text>{{ e.title }}</text>
        </view>
      </view>

      <!-- 已经结束的收成一行，点开再看 -->
      <view v-if="isToday && done.length" class="done-row" @click="showDone = !showDone">
        <text>已完成 {{ done.length }} 件</text>
        <text class="muted">{{ showDone ? "收起" : "展开" }}</text>
      </view>
      <view class="tl">
        <template v-for="e in shown" :key="e.kind + e.id">
          <!-- 两件事之间的路：怎么走、多久、几点走；赶不上标黄 -->
          <view v-if="e.minutes != null && !e.past && !e.ongoing" class="leg" :class="{ bad: e.late }">
            <view class="rail"><view class="dash" /></view>
            <view class="leg-info">
              <text class="mode">{{ MODE[e.mode || "DRIVE"] }}</text>
              <text>{{ e.minutes }} 分钟</text>
              <text v-if="e.taxi && e.mode !== 'WALK'">· 打车约 ¥{{ e.taxi }}</text>
              <text v-if="e.late">· {{ e.leaveAt }} 走也会晚 {{ e.late }} 分钟</text>
              <text v-else-if="e.leaveAt">· {{ e.leaveAt }} 走</text>
            </view>
          </view>
          <view class="ev" :class="{ past: e.past }">
            <view class="t">{{ e.time }}<text v-if="e.end" class="t-end">{{ e.end }}</text></view>
            <view class="card" :class="[e.kind === 'TRIP' ? 'trip' : 'event', { conflict: e.late }]" @click="emit('open', e)">
              <view class="c-name">
                <text>{{ e.title }}</text>
                <text v-if="e.ongoing" class="chip ok">进行中</text>
                <text v-else-if="e.kind === 'TRIP'" class="chip travel">行程</text>
              </view>
              <text v-if="e.place" class="c-place">{{ e.place }}</text>
              <view v-if="e.late && !e.past" class="decide" @click.stop>
                <text class="q">{{ e.from ? `「${short(e.from)}」` : "上一件" }}结束再走，会晚 {{ e.late }} 分钟</text>
                <view class="opts">
                  <text class="opt rec" @click="askFix(e)">问星络怎么调</text>
                  <text class="opt" @click="emit('open', e)">改时间</text>
                </view>
              </view>
            </view>
          </view>
        </template>
      </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import type { AgendaEntry, TodayAgenda } from "../api/types";
import { canGo, navigate, takeTaxi, taxiText } from "../utils/today";

/**
 * 一天的时间线："今天"页用。上面是件数、路上总时长、来不及几处；今天的话再给一张卡片：
 * 有正在进行的事说它几点结束，否则说下一件几点出门、怎么去，都办完了预告明天（tomorrow 是明天的安排，页面在今天办完时才读）。
 * 下面按时间列每件事（今天已经结束的收成一行），两件事之间画出路程，上一件结束再走赶不上的标黄，
 * 并给"问星络怎么调""改时间"两个办法。点某件事发 open，点"看明天"发 tomorrow。
 */
const props = defineProps<{ agenda: TodayAgenda | null; isToday: boolean; tomorrow?: TodayAgenda | null }>();
const emit = defineEmits<{ (e: "open", entry: AgendaEntry): void; (e: "tomorrow"): void }>();

const MODE: Record<string, string> = { DRIVE: "开车", WALK: "步行", TRANSIT: "公交地铁" };

const allDay = computed(() => (props.agenda?.entries || []).filter((e) => e.time === "全天"));
const timed = computed(() => (props.agenda?.entries || []).filter((e) => e.time !== "全天"));
const count = computed(() => props.agenda?.entries.length || 0);
const roadMinutes = computed(() => timed.value.reduce((n, e) => n + (e.past ? 0 : e.minutes || 0), 0));
const lateCount = computed(() => timed.value.filter((e) => e.late && !e.past).length);
const hasPlace = computed(() => timed.value.some((e) => e.place));
const done = computed(() => timed.value.filter((e) => e.past));
const going = computed(() => timed.value.find((e) => e.ongoing) || null);
const next = computed(() => timed.value.find((e) => !e.past && !e.ongoing) || null);
const showDone = ref(false);
/** 时间线上列出的：今天已经结束的默认收起 */
const shown = computed(() => (props.isToday && !showDone.value ? timed.value.filter((e) => !e.past) : timed.value));
const tomorrowFirst = computed(() => props.tomorrow?.entries.find((e) => e.time !== "全天") || props.tomorrow?.entries[0] || null);

/** 进行中的说明：交通说几点到哪，其他说几点结束 */
const goingLine = computed(() => {
  const e = going.value;
  if (!e) return "";
  const to = e.place?.includes("→") ? e.place.split("→").pop()!.trim() : e.place;
  if (e.type === "TRANSPORT") return `${e.end} 到${to ? ` ${to}` : ""}`;
  return `${e.end} 结束${e.place ? ` · ${e.place}` : ""}`;
});

/** 下一步的说明："去 天府软件园 · 开车约 32 分钟，9:30 开始"；路程没算出来就只说几点开始、在哪 */
const nextLine = computed(() => {
  const e = next.value;
  if (!e) return "";
  const where = e.place ? `去 ${e.place}` : e.title;
  if (e.minutes == null) return `${where} · ${e.time} 开始`;
  return `${where} · ${MODE[e.mode || "DRIVE"]}约 ${e.minutes} 分钟，${e.time} 开始`;
});

/** 分钟数写成"1 小时 52 分""40 分钟" */
function durText(m: number): string {
  if (m < 60) return `${m} 分钟`;
  return `${Math.floor(m / 60)} 小时${m % 60 ? ` ${m % 60} 分` : ""}`;
}

function short(s: string): string {
  return s.length > 10 ? s.slice(0, 10) + "…" : s;
}

/** 来不及时让星络出主意：把这件事、上一件、路上多久、晚多少说清楚 */
function askFix(e: AgendaEntry) {
  const day = props.agenda?.date || "";
  const q = `${day} ${e.time} 的「${e.title}」来不及：${e.from ? `「${e.from}」` : "上一件事"}结束后过去要 ${e.minutes} 分钟，会晚 ${e.late} 分钟，帮我看看怎么调整`;
  uni.reLaunch({ url: "/pages/chat/chat?q=" + encodeURIComponent(q) });
}

function goMe() {
  uni.switchTab({ url: "/pages/me/me" });
}
</script>

<style scoped>
.dt { display: flex; flex-direction: column; gap: 12px; }
.state { padding: 24px 4px; }
.summary { display: flex; flex-wrap: wrap; gap: 6px; }
.chip.warn { background: var(--warn-soft); color: var(--warn); }

.next { background: var(--accent); color: var(--accent-ink); border-radius: 14px; padding: 14px 16px; display: flex; flex-direction: column; gap: 6px; }
.n-label { font-size: 12px; opacity: 0.85; letter-spacing: 0.04em; }
.n-big { font-size: 26px; font-weight: 700; line-height: 1.15; font-variant-numeric: tabular-nums; }
.n-line { font-size: 13px; opacity: 0.92; }
.n-acts { display: flex; gap: 8px; margin-top: 4px; flex-wrap: wrap; }
.n-btn { margin: 0; height: 30px; line-height: 30px; padding: 0 12px; border-radius: 8px; font-size: 13px; background: rgba(255, 255, 255, 0.2); color: #fff; border: none; }
.n-btn::after { border: none; }

.notice .link { margin-left: auto; white-space: nowrap; }
.done-row { display: flex; justify-content: space-between; align-items: center; background: var(--surface); border: 1px solid var(--line); border-radius: 10px; padding: 9px 12px; font-size: 14px; cursor: pointer; }
.chip.ok { background: var(--ok-soft); color: var(--ok); }

.allday { display: flex; flex-direction: column; gap: 6px; }
.ad-item { display: flex; align-items: center; gap: 8px; background: var(--surface); border: 1px solid var(--line); border-radius: 10px; padding: 8px 12px; cursor: pointer; }

.tl { display: flex; flex-direction: column; }
.ev { display: grid; grid-template-columns: 48px 1fr; gap: 10px; }
.ev.past { opacity: 0.5; }
.t { font-size: 13px; font-weight: 600; text-align: right; padding-top: 10px; font-variant-numeric: tabular-nums; display: flex; flex-direction: column; }
.t-end { font-weight: 400; color: var(--muted); font-size: 11px; }
.card { padding: 10px 12px; display: flex; flex-direction: column; gap: 4px; border-left-width: 3px; border-left-color: var(--accent); cursor: pointer; margin-bottom: 8px; }
.card.trip { border-left-color: var(--ok); }
.card.conflict { border-color: var(--warn); border-left-color: var(--warn); }
.c-name { font-weight: 600; font-size: 15px; display: flex; justify-content: space-between; gap: 8px; }
.c-place { font-size: 12px; color: var(--muted); }

.leg { display: grid; grid-template-columns: 48px 1fr; gap: 10px; margin: -4px 0 4px; }
.rail { display: flex; justify-content: flex-end; }
.dash { width: 2px; margin-right: 6px; background: repeating-linear-gradient(to bottom, var(--line) 0 4px, transparent 4px 8px); }
.leg-info { padding: 4px 0 8px; font-size: 12px; color: var(--muted); display: flex; flex-wrap: wrap; gap: 4px 6px; align-items: center; }
.mode { font-size: 11px; padding: 2px 6px; border-radius: 4px; background: var(--surface-2); color: var(--ink); }
.leg.bad .leg-info { color: var(--warn); }
.leg.bad .dash { background: repeating-linear-gradient(to bottom, var(--warn) 0 4px, transparent 4px 8px); }

.decide { background: var(--warn-soft); border-radius: 10px; padding: 10px 12px; display: flex; flex-direction: column; gap: 8px; margin-top: 4px; cursor: default; }
.q { font-size: 13px; color: var(--warn); font-weight: 600; }
.opts { display: flex; gap: 8px; flex-wrap: wrap; }
.opt { background: var(--surface); border: 1px solid var(--line); border-radius: 8px; padding: 6px 10px; font-size: 13px; cursor: pointer; }
.opt.rec { border-color: var(--accent); color: var(--accent); }
</style>
