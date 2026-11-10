<template>
  <view class="overlay" :class="{ full: !wide }" @click.self="emit('close')">
    <view class="modal" :class="{ phone: !wide }">
      <view class="m-head">
        <view v-if="!wide && picked" class="m-back" @click="unpick"><Icon name="back" :size="18" color="var(--ink)" /></view>
        <view class="m-titles">
          <view class="m-title">换交通</view>
          <view class="m-sub">D{{ dayNo }} {{ dateText }} · 现在是 {{ item.start }}{{ item.end ? "–" + item.end : "" }} {{ item.name }}</view>
        </view>
        <view class="m-close" @click="emit('close')"><Icon name="close" :size="20" color="var(--ink)" /></view>
      </view>

      <view class="body">
        <!-- 左：交通方式、出发时段、候选班次 -->
        <view v-if="wide || !picked" class="list-col">
          <view class="controls">
            <view class="kinds">
              <text v-for="k in KINDS" :key="k.key" class="kind" :class="{ on: kind === k.key }" @click="switchKind(k.key)">
                <Icon :name="k.icon" :size="14" :color="kind === k.key ? 'var(--accent)' : 'var(--muted)'" /> {{ k.label }}
              </text>
            </view>
            <view v-if="list.length" class="slots">
              <text v-for="s in SLOTS" :key="s.key" class="slot" :class="{ on: slot === s.key, empty: !count(s.key) }" @click="slot = s.key">
                {{ s.label }}<text class="slot-n">{{ count(s.key) }}</text>
              </text>
            </view>
          </view>

          <scroll-view scroll-y class="list">
            <view v-if="loading" class="state">
              <view class="spinner" />
              <text>正在查 {{ dateText }} {{ routeText }}的{{ kindLabel }}…</text>
              <text v-if="kind === 'FLIGHT'" class="muted small">要比好几个平台的价格，大概半分钟</text>
            </view>
            <view v-else-if="needAsk" class="state">
              <text>查 {{ dateText }} 的航班，会比几个平台的价格</text>
              <text class="muted small">{{ costText }}</text>
              <button class="btn small" @click="load">查航班</button>
            </view>
            <view v-else-if="error" class="state">
              <text>{{ error }}</text>
              <button class="btn ghost small" @click="load">再查一次</button>
            </view>
            <view v-else-if="!shown.length" class="state muted">{{ list.length ? "这个时段没有班次，换个时段看看" : `没查到这天的${kindLabel}` }}</view>
            <view v-for="o in shown" :key="o.no + o.depTime" class="opt" :class="{ picked: isPicked(o), current: o.current }" @click="pick(o)">
              <view class="opt-time">
                <text class="t">{{ o.depTime }}</text>
                <text class="dur">{{ duration(o.minutes) }}</text>
                <text class="t">{{ o.arrTime }}<text v-if="o.nextDay" class="plus1">+1</text></text>
              </view>
              <view class="opt-main">
                <view class="opt-line">
                  <text class="no">{{ o.carrier ? o.carrier + " " : "" }}{{ o.no }}</text>
                  <text v-if="o.recommended" class="badge rec">推荐</text>
                  <text v-if="o.current" class="badge cur">现在这班</text>
                  <text v-if="o.transfer" class="badge">{{ o.via ? o.via + "中转" : "中转" }}</text>
                </view>
                <view class="opt-sub">{{ o.depStation }} → {{ o.arrStation }}</view>
                <view class="effect" :class="o.tone"><Icon :name="o.tone === 'ok' ? 'check' : 'clock'" :size="12" :color="toneColor(o.tone)" />{{ o.summary }}</view>
              </view>
              <view class="opt-price">
                <text v-if="o.price != null" class="price">¥{{ o.price }}</text>
                <text v-else class="muted small">暂无价格</text>
                <text v-if="o.seat" class="muted small">{{ o.seat }}</text>
                <text v-if="o.left != null" class="muted small" :class="{ soldout: o.left === 0 }">{{ o.left === 0 ? "无票" : `余 ${o.left} 张` }}</text>
              </view>
            </view>
            <view v-if="note && list.length" class="muted small foot">{{ note }}</view>
          </scroll-view>
        </view>

        <!-- 右：换上之后当天怎么变 -->
        <scroll-view v-if="wide || picked" scroll-y class="preview-col">
          <view class="box-title">换上之后</view>
          <view v-if="!picked" class="muted small hint">在左边选一班，这里会列出当天其他安排怎么跟着挪。</view>
          <view v-else-if="previewing" class="state"><view class="spinner" /><text>正在重新排这一天…</text></view>
          <view v-else-if="previewError" class="state"><text>{{ previewError }}</text></view>
          <template v-else-if="preview">
            <view class="swap">
              <view class="swap-row"><text class="swap-k">原</text><text class="swap-name old">{{ preview.oldTime }} {{ preview.oldName }}</text></view>
              <view class="swap-row"><text class="swap-k new">新</text><text class="swap-name">{{ preview.item.start }}–{{ preview.item.end }} {{ preview.item.name }}</text></view>
            </view>
            <view v-if="!preview.moved.length && !preview.dropped.length && !preview.conflicts.length" class="group ok">
              <Icon name="checkCircle" :size="14" color="var(--ok)" /><text>当天其他安排都不用动</text>
            </view>
            <view v-if="preview.moved.length" class="group">
              <view class="g-title">跟着挪时间（{{ preview.moved.length }}）</view>
              <view v-for="m in preview.moved" :key="m.id" class="row">
                <text class="row-name">{{ m.name }}</text>
                <text class="row-time"><text class="old">{{ m.from }}</text> → {{ m.to }}</text>
              </view>
            </view>
            <view v-if="preview.dropped.length" class="group bad">
              <view class="g-title">排不下，会去掉（{{ preview.dropped.length }}）</view>
              <view v-for="d in preview.dropped" :key="d.id" class="row">
                <text class="row-name">{{ d.name }}</text>
                <text class="row-time">{{ d.reason }}</text>
              </view>
            </view>
            <view v-if="preview.conflicts.length" class="group bad">
              <view class="g-title">保留或已预约，没有动（{{ preview.conflicts.length }}）</view>
              <view v-for="c in preview.conflicts" :key="c.id" class="row col">
                <text class="row-name">{{ c.name }}</text>
                <text class="row-time">{{ c.problem }}</text>
              </view>
            </view>
            <view v-if="preview.notes.length" class="notes">
              <view v-for="n in preview.notes" :key="n" class="note">· {{ n }}</view>
            </view>
            <view class="muted small">保存后存成新版本，不满意可以在版本记录里换回去。</view>
          </template>
          <view class="actions">
            <button class="btn confirm" :disabled="!preview || saving || previewing" @click="confirm">{{ saving ? "保存中…" : "确认换成这班" }}</button>
            <button v-if="picked?.url" class="btn ghost" @click="openUrl(picked.url)">去{{ picked.platform || "平台" }}看看</button>
          </view>
        </scroll-view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { api } from "../api";
import { showError } from "../api/http";
import type { ItineraryItem, TransportOption, TransportPreview, TripDetail } from "../api/types";
import { credits, refreshCredits } from "../utils/credits";
import { openUrl } from "../utils/format";
import { useWide } from "../utils/screen";
import Icon from "./Icon.vue";

/**
 * 换交通弹窗（行程详情页）：在当天同一段路的真实班次里挑一班，每班直接标出换上之后其他安排要不要挪；
 * 选中后右边列出具体挪到几点、哪些排不下，确认后存成新版本。高铁打开就查（只查飞猪，不扣积分）；
 * 飞机要比几个平台，按一次比价扣积分，所以先说清楚再点"查航班"。手机上全屏，选中后切到预览。
 */
const props = defineProps<{ tripId: number; item: ItineraryItem; dayNo: number; date?: string }>();
const emit = defineEmits<{ (e: "close"): void; (e: "saved", d: TripDetail): void }>();

type Kind = "TRAIN" | "FLIGHT";
const KINDS: { key: Kind; label: string; icon: string }[] = [
  { key: "TRAIN", label: "高铁火车", icon: "train" },
  { key: "FLIGHT", label: "飞机", icon: "plane" },
];
/** 按出发时间分的时段 */
const SLOTS = [
  { key: "all", label: "全部", from: "00:00", to: "24:00" },
  { key: "early", label: "早上", from: "00:00", to: "09:00" },
  { key: "am", label: "上午", from: "09:00", to: "12:00" },
  { key: "pm", label: "下午", from: "12:00", to: "18:00" },
  { key: "night", label: "晚上", from: "18:00", to: "24:00" },
];

const wide = useWide();
const kind = ref<Kind>(/航班|飞机|机场|[A-Z0-9]{2}\d{3,4}/.test(props.item.name) && !/高铁|动车|火车|[GDC]\d{1,4}/.test(props.item.name) ? "FLIGHT" : "TRAIN");
const slot = ref("all");
const list = ref<TransportOption[]>([]);
const route = ref<{ from: string; to: string } | null>(null);
const note = ref("");
const loading = ref(false);
const error = ref("");
/** 飞机还没查：要用户点一下（会扣积分） */
const needAsk = ref(false);
const picked = ref<TransportOption | null>(null);
const preview = ref<TransportPreview | null>(null);
const previewing = ref(false);
const previewError = ref("");
const saving = ref(false);

const kindLabel = computed(() => (kind.value === "FLIGHT" ? "航班" : "车次"));
const dateText = computed(() => (props.date ? `${Number(props.date.slice(5, 7))}月${Number(props.date.slice(8, 10))}日` : ""));
const routeText = computed(() => (route.value ? `${route.value.from} → ${route.value.to} ` : ""));
const costText = computed(() => {
  const v = credits.data?.view;
  if (v?.member) return "会员不扣积分";
  const price = v?.plan.prices.compare;
  return price ? `按一次比价扣 ${price} 积分，没查到不扣` : "按一次比价扣积分，没查到不扣";
});

function inSlot(o: TransportOption, key: string) {
  const s = SLOTS.find((x) => x.key === key)!;
  return o.depTime >= s.from && o.depTime < s.to;
}
function count(key: string) {
  return list.value.filter((o) => inSlot(o, key)).length;
}
const shown = computed(() => list.value.filter((o) => inSlot(o, slot.value)));

function duration(minutes?: number | null) {
  if (!minutes) return "";
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return h ? `${h}小时${m ? m + "分" : ""}` : `${m}分`;
}
function toneColor(tone: string) {
  return tone === "ok" ? "var(--ok)" : tone === "warn" ? "var(--warn)" : "var(--danger)";
}
function isPicked(o: TransportOption) {
  return picked.value?.no === o.no && picked.value?.depTime === o.depTime;
}

/** 查当前方式的候选班次 */
async function load() {
  needAsk.value = false;
  loading.value = true;
  error.value = "";
  list.value = [];
  try {
    const r = await api.transportOptions(props.tripId, props.item.id, kind.value);
    list.value = r.options;
    route.value = { from: r.from, to: r.to };
    note.value = r.note || "";
    if (kind.value === "FLIGHT") refreshCredits();
  } catch (e: any) {
    error.value = e?.message || "查询失败，稍后再试";
  } finally {
    loading.value = false;
  }
}

function switchKind(k: Kind) {
  if (kind.value === k) return;
  kind.value = k;
  slot.value = "all";
  unpick();
  list.value = [];
  error.value = "";
  if (k === "FLIGHT") needAsk.value = true;
  else load();
}

/** 选中一班：请后端按这一班重排当天，看哪些要挪 */
async function pick(o: TransportOption) {
  picked.value = o;
  preview.value = null;
  previewError.value = "";
  previewing.value = true;
  try {
    const p = await api.previewTransport(props.tripId, props.item.id, o);
    if (isPicked(o)) preview.value = p;
  } catch (e: any) {
    if (isPicked(o)) previewError.value = e?.message || "预览失败";
  } finally {
    if (isPicked(o)) previewing.value = false;
  }
}

function unpick() {
  picked.value = null;
  preview.value = null;
  previewError.value = "";
  previewing.value = false;
}

async function confirm() {
  if (!picked.value || !preview.value) return;
  saving.value = true;
  try {
    const d = await api.saveTransport(props.tripId, props.item.id, preview.value.version, picked.value);
    uni.showToast({ title: `已换成 ${picked.value.no}，存为第 ${d.version.version} 版`, icon: "none" });
    emit("saved", d);
    emit("close");
  } catch (e) {
    showError(e);
  } finally {
    saving.value = false;
  }
}

onMounted(() => {
  if (!credits.data) refreshCredits();
  if (kind.value === "FLIGHT") needAsk.value = true;
  else load();
});
</script>

<style scoped>
/* 电脑：居中弹窗，左边候选、右边预览；手机：全屏，一次只显示一栏 */
.overlay { position: fixed; inset: 0; z-index: 100; background: rgba(15, 23, 42, 0.45); display: flex; align-items: center; justify-content: center; padding: 24px; box-sizing: border-box; }
.modal { width: min(980px, 100%); height: min(760px, 100%); background: var(--bg); border-radius: 18px; display: flex; flex-direction: column; overflow: hidden; box-shadow: 0 24px 60px rgba(0, 0, 0, 0.3); }
.modal.phone { width: 100%; height: 100%; border-radius: 0; }
/* 手机：从页面标题栏下面铺满，不被标题栏盖住 */
.overlay.full { padding: 0; top: var(--window-top, 0px); bottom: var(--window-bottom, 0px); }
.m-head { display: flex; align-items: flex-start; gap: 10px; padding: 18px 20px 12px; background: var(--surface); border-bottom: 1px solid var(--line); }
.phone .m-head { padding: 12px max(16px, env(safe-area-inset-right)) 10px max(16px, env(safe-area-inset-left)); }
.m-titles { flex: 1; min-width: 0; }
.m-title { font-size: 20px; font-weight: 800; }
.m-sub { font-size: 13px; color: var(--muted); margin-top: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.m-close, .m-back { cursor: pointer; padding: 4px; }
.body { flex: 1; min-height: 0; display: grid; grid-template-columns: minmax(0, 1fr) 340px; grid-template-rows: minmax(0, 1fr); gap: 14px; padding: 14px; }
.phone .body { grid-template-columns: minmax(0, 1fr); padding: 10px max(12px, env(safe-area-inset-right)) calc(10px + env(safe-area-inset-bottom, 0px)) max(12px, env(safe-area-inset-left)); }
.list-col { display: flex; flex-direction: column; min-height: 0; gap: 10px; }
.controls { display: flex; flex-direction: column; gap: 8px; }
.kinds { display: flex; background: var(--surface-2); border-radius: 10px; padding: 3px; align-self: flex-start; }
.kind { display: flex; align-items: center; gap: 4px; font-size: 14px; padding: 6px 14px; border-radius: 8px; color: var(--muted); cursor: pointer; }
.kind.on { background: var(--surface); color: var(--accent); font-weight: 700; box-shadow: 0 1px 3px rgba(0, 0, 0, 0.08); }
.slots { display: flex; flex-wrap: wrap; gap: 6px; }
.slot { font-size: 13px; padding: 4px 12px; border-radius: 999px; border: 1px solid var(--line); background: var(--surface); cursor: pointer; }
.slot.on { border-color: var(--accent); background: var(--accent-soft); color: var(--accent); font-weight: 700; }
.slot.empty { color: var(--muted); }
.slot-n { margin-left: 4px; font-size: 11px; opacity: 0.7; font-variant-numeric: tabular-nums; }
.list { flex: 1; height: 0; }
.state { display: flex; flex-direction: column; align-items: center; gap: 10px; padding: 48px 12px; text-align: center; font-size: 14px; }
.state .btn { margin: 0; }
.spinner { width: 22px; height: 22px; border-radius: 50%; border: 3px solid var(--accent-soft); border-top-color: var(--accent); animation: spin 0.9s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
@media (prefers-reduced-motion: reduce) { .spinner { animation-duration: 3s; } }
.opt { display: flex; gap: 14px; align-items: center; padding: 12px 14px; border: 1px solid var(--line); border-radius: 14px; background: var(--surface); margin-bottom: 8px; cursor: pointer; }
.opt:hover { border-color: var(--accent); }
.opt.picked { border: 2px solid var(--accent); padding: 11px 13px; background: var(--accent-soft); }
.opt-time { display: grid; grid-template-columns: auto; justify-items: center; width: 78px; flex-shrink: 0; }
.opt-time .t { font-size: 17px; font-weight: 800; font-variant-numeric: tabular-nums; }
.dur { font-size: 11px; color: var(--muted); border-top: 1px solid var(--line); padding: 1px 4px; margin: 2px 0; white-space: nowrap; }
.plus1 { font-size: 10px; color: var(--danger); vertical-align: super; }
.opt-main { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 3px; }
.opt-line { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.no { font-weight: 700; font-size: 15px; }
.badge { font-size: 11px; padding: 1px 6px; border-radius: 4px; background: var(--surface-2); color: var(--muted); }
.badge.rec { background: var(--accent); color: #fff; }
.badge.cur { background: var(--surface-2); color: var(--ink); }
.opt-sub { font-size: 12px; color: var(--muted); }
.effect { display: flex; align-items: center; gap: 4px; font-size: 12px; }
.effect.ok { color: var(--ok); }
.effect.warn { color: var(--warn); }
.effect.bad { color: var(--danger); }
.opt-price { display: flex; flex-direction: column; align-items: flex-end; gap: 2px; flex-shrink: 0; }
.price { font-size: 16px; font-weight: 800; color: var(--price); font-variant-numeric: tabular-nums; }
.soldout { color: var(--danger); }
.foot { padding: 6px 2px 12px; }
.preview-col { background: var(--surface); border: 1px solid var(--line); border-radius: 14px; padding: 14px; box-sizing: border-box; height: 100%; }
.box-title { font-weight: 700; font-size: 15px; margin-bottom: 10px; }
.hint { line-height: 1.6; }
.swap { display: flex; flex-direction: column; gap: 6px; padding-bottom: 12px; border-bottom: 1px solid var(--line); margin-bottom: 12px; }
.swap-row { display: flex; gap: 8px; align-items: flex-start; font-size: 13px; }
.swap-k { flex-shrink: 0; font-size: 11px; padding: 1px 6px; border-radius: 4px; background: var(--surface-2); color: var(--muted); }
.swap-k.new { background: var(--accent); color: #fff; }
.swap-name.old { color: var(--muted); text-decoration: line-through; }
.group { display: flex; flex-direction: column; gap: 6px; margin-bottom: 12px; font-size: 13px; }
.group.ok { flex-direction: row; align-items: center; gap: 6px; color: var(--ok); }
.g-title { font-weight: 700; font-size: 13px; }
.group.bad .g-title { color: var(--danger); }
.row { display: flex; justify-content: space-between; gap: 10px; }
.row.col { flex-direction: column; gap: 2px; }
.row-name { min-width: 0; }
.row-time { flex-shrink: 0; color: var(--muted); font-variant-numeric: tabular-nums; }
.row-time .old { text-decoration: line-through; }
.notes { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--ink); background: var(--surface-2); border-radius: 10px; padding: 10px; margin-bottom: 10px; }
.actions { display: flex; flex-direction: column; gap: 8px; margin-top: 14px; }
.actions .btn { margin: 0; }
.muted { color: var(--muted); }
.small { font-size: 12px; }
</style>
