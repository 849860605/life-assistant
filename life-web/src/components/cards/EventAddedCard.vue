<template>
  <view class="xcard added">
    <view class="xcard-head">
      <text class="xcard-title">{{ state === "removed" ? "已撤销" : "已加到日程" }} · {{ data.title }}</text>
      <text class="xcard-meta">{{ day }}</text>
    </view>
    <view class="body" :class="{ gone: state === 'removed' }">
      <view class="line"><text class="k">时间</text><text>{{ data.start }}{{ data.end ? `–${data.end}` : "" }}</text></view>
      <view v-if="data.location" class="line"><text class="k">地点</text><text>{{ data.location }}</text></view>
      <view v-if="route" class="line"><text class="k">路上</text><text>{{ route }}</text></view>
      <view v-else-if="noHome" class="line muted small">在「我的」里设好家的地址，就能算出几点出门、路上多久</view>
      <view class="line"><text class="k">提醒</text><text>{{ data.remind }}</text></view>
      <view v-if="entry?.late" class="warn">上一件事结束马上走，也会晚到约 {{ entry.late }} 分钟</view>
      <view v-for="c in data.clashes || []" :key="c.title + c.time" class="warn">和 {{ c.time }} 的「{{ c.title }}」时间重叠</view>
    </view>
    <view class="actions">
      <text v-if="state === 'removed'" class="muted done">这条日程已经删掉了</text>
      <template v-else>
        <button class="btn small ghost" :disabled="state === 'busy'" @click="undo">{{ state === "busy" ? "撤销中…" : "撤销" }}</button>
        <button class="btn small" @click="open">去调整</button>
      </template>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import { api } from "../../api";
import type { AgendaEntry } from "../../api/types";
import { dayLabel, ymd } from "../../utils/format";
import { currentCity } from "../../utils/place";
import { leaveText, openEventLater } from "../../utils/today";

/**
 * 新建日程卡：星络在对话里建了日程后发来的，给用户核对时间、地点、路上多久、和别的事撞没撞，能撤销。
 * 路程和"会不会晚到"现查"今天"页同一个接口，所以和"今天"页一致；日程已经被删了就显示已撤销（刷新页面也对）。
 */
const props = defineProps<{ data: any }>();

const state = ref<"idle" | "busy" | "removed">("idle");
const entry = ref<AgendaEntry | null>(null);
const noHome = ref(false);

const day = computed(() => dayLabel(new Date(props.data.date + "T12:00:00+08:00")));
const route = computed(() => {
  const e = entry.value;
  if (!e || e.minutes == null) return "";
  const taxi = e.taxi ? ` · 打车约 ¥${e.taxi}` : "";
  // 来不及时"建议几点出发"会比开始时间还晚，只说路上多久，晚到多少在下面提示
  return e.late ? `从${e.from}过去 · 车程约 ${e.minutes} 分钟${taxi}` : leaveText(e) + taxi;
});

const today = ymd(new Date());
api.today(currentCity(), props.data.date === today ? undefined : props.data.date).then((a) => {
  const found = a.entries.find((x) => x.kind === "EVENT" && x.id === String(props.data.eventId));
  if (!found) state.value = "removed";
  entry.value = found || null;
  noHome.value = !a.home && !!props.data.location;
}).catch(() => {});

async function undo() {
  if (state.value !== "idle") return;
  state.value = "busy";
  try {
    await api.deleteEvent(props.data.eventId);
    state.value = "removed";
  } catch (e) {
    state.value = "idle";
    uni.showToast({ title: e instanceof Error ? e.message : "撤销失败", icon: "none" });
  }
}

/** 到"今天"页的那一天，打开这条日程的详情改时间、地点 */
function open() {
  openEventLater(props.data.eventId, entry.value || undefined);
  uni.reLaunch({ url: `/pages/schedule/schedule?date=${props.data.date}` });
}
</script>

<style scoped>
.body { display: flex; flex-direction: column; gap: 6px; padding: 10px 14px 4px; font-size: 14px; line-height: 1.5; }
.body.gone { opacity: 0.5; text-decoration: line-through; }
.line { display: flex; gap: 10px; }
.k { color: var(--muted); flex-shrink: 0; width: 2.5em; }
.warn { font-size: 13px; color: var(--warn); background: var(--warn-soft); border-radius: 8px; padding: 6px 10px; }
.actions { display: flex; justify-content: flex-end; align-items: center; gap: 8px; padding: 10px 14px 12px; }
.actions .btn { margin: 0; }
.done { font-size: 13px; }
</style>
