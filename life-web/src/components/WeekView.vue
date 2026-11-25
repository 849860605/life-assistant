<template>
  <view class="wv" :class="{ strip }">
    <view v-for="d in days" :key="d.date" class="day" :class="{ today: d.date === today, on: d.date === active }" @click="emit('pick', d.date)">
      <view class="dn">
        <text class="num">{{ d.dayNo }}</text>
        <text class="wk">{{ d.date === today ? "今天" : d.week }}</text>
      </view>
      <view class="body">
        <view class="bars">
          <view v-for="e in d.events.slice(0, 8)" :key="e.id" class="bar" :class="e.source === 'TRAVEL' ? 'trip' : ''" />
        </view>
        <text class="cnt">{{ d.events.length ? `${d.events.length} 件` : "没有安排" }}</text>
        <view v-if="!strip && d.events.length" class="items">
          <text v-for="e in d.events.slice(0, 4)" :key="e.id" class="item">{{ e.allDay ? "" : hm(new Date(e.startAt)) + " " }}{{ e.title }}</text>
          <text v-if="d.events.length > 4" class="item muted">等 {{ d.events.length }} 件</text>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { api } from "../api";
import type { ScheduleEvent } from "../api/types";
import { addDays, hm, mdw, ymd } from "../utils/format";

/**
 * 一周七天的概览："今天"页的本周标签（每天一行，列出前几件事）和电脑版右下角的本周条（strip，一行七格）。
 * start 是周一的日期；点某天发 pick，页面切到那天的时间线。
 */
const props = defineProps<{ start: string; today: string; active?: string | null; strip?: boolean }>();
const emit = defineEmits<{ (e: "pick", date: string): void }>();

const WEEK = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"];
const events = ref<ScheduleEvent[]>([]);

const days = computed(() =>
  Array.from({ length: 7 }, (_, i) => {
    const date = addDays(props.start, i);
    const d = mdw(new Date(date + "T00:00:00+08:00"));
    return {
      date,
      dayNo: d.day,
      week: WEEK[d.week],
      events: events.value.filter((e) => ymd(new Date(e.startAt)) === date).sort((a, b) => a.startAt.localeCompare(b.startAt)),
    };
  }),
);

/** 读这一周的日程；页面在新增、删除后调用刷新 */
async function load() {
  try {
    events.value = await api.events(props.start, addDays(props.start, 7));
  } catch {
    events.value = [];
  }
}

watch(() => props.start, load, { immediate: true });
defineExpose({ load });
</script>

<style scoped>
.wv { display: flex; flex-direction: column; gap: 8px; }
.day { background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius); padding: 10px 12px; display: grid; grid-template-columns: 44px 1fr; gap: 10px; cursor: pointer; }
.day.today { border-color: var(--accent); box-shadow: inset 3px 0 0 var(--accent); }
.day.on { background: var(--accent-soft); }
.dn { display: flex; flex-direction: column; align-items: center; line-height: 1.2; }
.num { font-size: 20px; font-weight: 700; font-variant-numeric: tabular-nums; }
.wk { font-size: 11px; color: var(--muted); }
.day.today .num, .day.today .wk { color: var(--accent); }
.body { display: flex; flex-direction: column; gap: 6px; min-width: 0; }
.bars { display: flex; gap: 3px; height: 6px; }
.bar { width: 18px; border-radius: 3px; background: var(--accent); }
.bar.trip { background: var(--ok); }
.cnt { font-size: 12px; color: var(--muted); }
.items { display: flex; flex-direction: column; gap: 2px; font-size: 13px; }
.item { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; font-variant-numeric: tabular-nums; }

/* 电脑版右下角：一行七格 */
.wv.strip { display: grid; grid-template-columns: repeat(7, minmax(0, 1fr)); gap: 8px; }
.wv.strip .day { grid-template-columns: 1fr; padding: 8px 10px; gap: 4px; }
.wv.strip .dn { flex-direction: row; align-items: baseline; gap: 6px; }
.wv.strip .num { font-size: 15px; }
.wv.strip .bar { flex: 1; width: auto; }
</style>
