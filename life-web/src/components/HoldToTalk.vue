<template>
  <view class="htt" :class="{ on: state === 'recording', cancel: state === 'recording' && cancelling, busy: state === 'busy' }"
        role="button" aria-label="按住说话"
        @touchstart.prevent="down" @touchmove.prevent="move" @touchend.prevent="up" @touchcancel="abort"
        @mousedown="down">
    <view v-if="state === 'recording'" class="htt-tip" :class="{ cancel: cancelling }">
      <view class="htt-dot" />
      <text>{{ cancelling ? "松开手指，取消发送" : `${seconds}″ · 松开发送，上滑取消` }}</text>
    </view>
    <text class="htt-label">{{ label }}</text>
  </view>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref } from "vue";
import { api } from "../api";
import { RecorderError, startRecording, type Recording } from "../utils/recorder";

/**
 * 按住说话（手机输入框默认）：按住录音，松开转成文字直接发出去；按住时手指上滑超过一段距离就是取消。
 * 第一次用浏览器会先问麦克风权限，这时手指已经松开了，这次就不录，允许以后再按住说。
 */
const emit = defineEmits<{ (e: "text", text: string): void }>();

/** 上滑多少像素算取消 */
const CANCEL_PX = 60;
/** 按住不到这么久算误触，不发 */
const MIN_MS = 600;

const state = ref<"idle" | "starting" | "recording" | "busy">("idle");
const cancelling = ref(false);
const seconds = ref(0);
let rec: Recording | null = null;
let pressed = false;
let startY = 0;
let startedAt = 0;

const label = computed(() => {
  if (state.value === "busy") return "识别中…";
  if (state.value === "recording") return cancelling.value ? "松开 取消" : "松开 发送";
  return "按住 说话";
});

function pointY(e: any): number {
  const t = e.touches?.[0] || e.changedTouches?.[0];
  return t ? t.clientY : e.clientY ?? 0;
}

async function down(e: any) {
  if (state.value !== "idle") return;
  pressed = true;
  // 鼠标（电脑窄窗口）：拖出按钮外也要跟踪，松开在哪都算
  if (e.type === "mousedown") {
    window.addEventListener("mousemove", move);
    window.addEventListener("mouseup", () => {
      window.removeEventListener("mousemove", move);
      up();
    }, { once: true });
  }
  startY = pointY(e);
  cancelling.value = false;
  seconds.value = 0;
  state.value = "starting";
  try {
    const r = await startRecording((s) => (seconds.value = s), () => finish());
    // 等权限、开麦克风的时候已经松手了：这次不录
    if (!pressed) {
      r.cancel();
      state.value = "idle";
      return;
    }
    rec = r;
    startedAt = Date.now();
    state.value = "recording";
    navigator.vibrate?.(15);
  } catch (err) {
    state.value = "idle";
    uni.showToast({ title: err instanceof RecorderError ? err.message : "录音失败", icon: "none", duration: 3000 });
  }
}

function move(e: any) {
  if (!pressed || state.value !== "recording") return;
  cancelling.value = startY - pointY(e) > CANCEL_PX;
}

function up() {
  if (!pressed) return;
  pressed = false;
  if (state.value !== "recording") return;
  if (cancelling.value) return abort();
  if (Date.now() - startedAt < MIN_MS) {
    abort();
    uni.showToast({ title: "说话时间太短", icon: "none" });
    return;
  }
  finish();
}

/** 放弃这次录音 */
function abort() {
  pressed = false;
  rec?.cancel();
  rec = null;
  cancelling.value = false;
  if (state.value !== "busy") state.value = "idle";
}

/** 结束录音、转文字、交给外面发出去；到 60 秒也会自动走到这里 */
async function finish() {
  if (!rec || state.value !== "recording") return;
  const r = rec;
  rec = null;
  pressed = false;
  cancelling.value = false;
  state.value = "busy";
  try {
    const wav = await r.stop();
    if (!wav) {
      uni.showToast({ title: "没听到声音，靠近麦克风再说一次", icon: "none" });
      return;
    }
    const { text } = await api.transcribe(new File([wav], "voice.wav", { type: "audio/wav" }));
    if (text) emit("text", text);
    else uni.showToast({ title: "没听清，再说一次试试", icon: "none" });
  } catch (err) {
    uni.showToast({ title: err instanceof Error ? err.message : "识别失败", icon: "none", duration: 3000 });
  } finally {
    state.value = "idle";
  }
}

onUnmounted(() => rec?.cancel());
</script>

<style scoped>
.htt {
  position: relative; flex: 1; min-width: 0; height: 44px; display: flex; align-items: center; justify-content: center;
  border-radius: 12px; cursor: pointer; touch-action: none;
  user-select: none; -webkit-user-select: none; -webkit-touch-callout: none;
}
.htt-label { font-size: 16px; font-weight: 600; color: var(--ink); letter-spacing: 0.08em; }
.htt.on { background: var(--accent-soft); }
.htt.on .htt-label { color: var(--accent); }
.htt.cancel { background: var(--danger-soft); }
.htt.cancel .htt-label { color: var(--danger); }
.htt.busy .htt-label { color: var(--muted); font-weight: 400; }
.htt-tip {
  position: absolute; bottom: calc(100% + 18px); left: 50%; transform: translateX(-50%);
  display: flex; align-items: center; gap: 8px; padding: 10px 16px; border-radius: 12px; white-space: nowrap;
  background: var(--ink); color: var(--surface); font-size: 14px; font-variant-numeric: tabular-nums;
  box-shadow: var(--shadow); pointer-events: none;
}
.htt-tip.cancel { background: var(--danger); color: #fff; }
.htt-dot { width: 8px; height: 8px; border-radius: 50%; background: var(--danger); animation: htt-pulse 1s ease-in-out infinite; }
.htt-tip.cancel .htt-dot { background: #fff; }
@keyframes htt-pulse { 50% { opacity: 0.35; } }
@media (prefers-reduced-motion: reduce) { .htt-dot { animation: none; } }
</style>
