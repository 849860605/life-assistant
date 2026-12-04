<template>
  <Shell active="chat" :show-recent="false" fill>
  <view class="chat" :class="{ wide, split: showPanel }">
    <!-- 对话列表：电脑上是左边栏（和首页一样，可收起），手机上是抽屉 -->
    <view v-if="!wide || showList" class="aside" :class="{ open: showList }">
      <ConvSidebar ref="sidebar" :current-id="currentId" :collapsible="wide" @open="open" @new="startNew" @deleted="onDeleted" @collapse="toggleList" />
    </view>
    <view v-if="showList && !wide" class="mask" @click="showList = false" />

    <view class="main" :class="{ hero }">
      <!-- 电脑上没有标题栏：左边栏收起时左上角给个展开按钮，右侧面板收起时右上角给个显示按钮 -->
      <view v-if="wide" class="float-bar">
        <view v-if="!showList" class="float-btn" title="展开对话列表" @click="toggleList"><Icon name="right" :size="16" color="var(--ink)" /></view>
        <view v-if="!showList" class="float-btn" title="新对话" @click="startNew"><Icon name="plus" :size="16" color="var(--ink)" /></view>
        <view v-if="hasPanel && panelClosed" class="float-btn text right" @click="panelClosed = false">{{ latestTrip ? "显示行程" : "显示方案" }}</view>
      </view>
      <view v-else class="toolbar">
        <view class="tb-icon" aria-label="历史对话" @click="toggleList"><Icon name="clock" :size="18" color="var(--ink)" /></view>
        <view class="toolbar-title"><view class="bot-name">{{ currentId ? currentTitle : "新对话" }}</view></view>
        <view class="tb-icon" aria-label="新对话" @click="startNew"><Icon name="plus" :size="18" color="var(--ink)" /></view>
      </view>

      <!-- 新对话就是首页（电脑和手机都是）：标题、提醒、输入框、三个起步入口；发出第一句后原地变成对话，输入框固定在底部 -->
      <view v-if="hero" class="hero-head">
        <view class="eyebrow">
          <BrandMark :size="18" /><text>星络 · 日常安排与出行</text>
        </view>
        <text class="hero-title">你好，我是星络</text>
        <text class="hero-sub">说一句要做什么、在哪，我算好路上时间；有变化帮你重排。出门旅行也交给我。</text>
        <!-- 当前城市的今天天气：手机上这一行兼作换城市的入口，电脑上城市在顶部导航里换，点开直接看天气页 -->
        <view v-if="weather || !wide" class="hero-weather" :class="{ tap: !wide }" @click="tapWeather">
          <template v-if="!wide">
            <Icon name="pin" :size="14" color="var(--muted)" /><text class="hw-strong">{{ city }}</text>
            <Icon name="down" :size="12" color="var(--muted)" />
          </template>
          <template v-if="weather">
            <Icon name="weather" :size="15" color="var(--accent)" />
            <text class="hw-strong">{{ weather.temp }}°C</text>
            <text>{{ weather.text }}</text>
            <text class="hw-sep">·</text>
            <text class="hw-verdict">{{ weather.verdict }}</text>
          </template>
        </view>
        <view v-if="nextEvent" class="next" @click="goTab('/pages/schedule/schedule')">
          <Icon name="bell" :size="15" color="var(--accent)" />
          <text class="next-when">{{ nextEvent.when }}</text>
          <text class="next-title">{{ nextEvent.title }}</text>
          <text v-if="nextEvent.location" class="next-loc">· {{ nextEvent.location }}</text>
          <Icon name="right" :size="14" color="var(--muted)" />
        </view>
      </view>

      <scroll-view v-else scroll-y class="messages" :scroll-top="scrollTop" :scroll-with-animation="false">
        <view class="thread">
          <view v-if="!messages.length" class="welcome">
            <view class="greet">
              <BrandMark :size="28" />
              <view class="greet-bubble">
                <view>你好！我是星络。</view>
                <view>我可以帮你规划行程、推荐景点美食、查询机票酒店并比价，也能记日程、提醒天气。</view>
                <view class="greet-tip">说说你想做什么，或从下面的示例开始：</view>
                <view class="suggestions">
                  <view v-for="s in suggestions" :key="s.text" class="suggestion" @click="send(s.text)">
                    <Icon :name="s.icon" :size="16" color="var(--muted)" /><text class="suggestion-text">{{ s.text }}</text><Icon name="right" :size="14" color="var(--accent)" />
                  </view>
                </view>
              </view>
            </view>
          </view>

          <view v-for="m in messages" :key="m.key" class="msg" :class="m.role">
            <template v-if="m.role === 'user'">
              <view class="u-col">
                <view class="bubble">
                  <text v-if="m.text">{{ m.text }}</text>
                  <view v-if="m.files?.length" class="b-files">
                    <view v-for="f in m.files" :key="f.id" class="b-file" @click="openFile(f.id)"><Icon :name="fileIcon(f.name)" :size="13" color="currentColor" /><text>{{ f.name }}</text></view>
                  </view>
                </view>
                <view v-if="m.addState" class="add-note">
                  <template v-if="m.addState === 'waiting'">
                    <text>等星络看到…</text>
                    <text class="link" @click="restartNow">不等了，马上重来</text>
                  </template>
                  <text v-else class="seen"><Icon name="check" :size="11" color="var(--ok)" /> 星络已看到</text>
                </view>
              </view>
              <UserAvatar :size="30" />
            </template>
            <view v-else class="answer">
              <view class="answer-head">
                <BrandMark :size="24" />
                <text v-if="m.skillId" class="chip" :class="m.skillId">{{ m.skillName || skillName(m.skillId) }}</text>
              </view>
              <view v-if="steps(m).length" class="progress">
                <view v-for="(st, si) in steps(m)" :key="si" class="pstep" :class="st.state">
                  <view class="pdot"><Icon :name="st.state === 'done' ? 'check' : 'refresh'" :size="12" color="#fff" /></view>
                  <view>
                    <view class="ptitle">{{ st.title }}</view>
                    <view v-if="st.detail" class="pdetail">{{ st.detail }}</view>
                  </view>
                </view>
              </view>
              <template v-for="seg in segments(m)" :key="seg.key">
                <view v-if="seg.card" class="answer-card">
                  <ChatCard :card="seg.card" :active="m === messages[messages.length - 1] && !sending" :conversation-id="currentId" @submit="send" />
                </view>
                <view v-else class="answer-text"><MarkdownView :text="seg.text || ''" /></view>
              </template>
              <view v-if="m.status === 'waiting'" class="status answer-text">
                {{ m.skillId ? "正在查资料、计算…" : "正在理解你的问题…" }}
              </view>
              <view v-if="m.status === 'streaming'" class="caret" />
              <view v-if="m.status === 'stopped'" class="status">已停止</view>
              <view v-if="m.status === 'error'" class="error">
                {{ m.error }}<text v-if="m.quota" class="quota-link" @click="openMember">购买积分 ›</text>
                <text v-else-if="m === messages[messages.length - 1] && !sending" class="quota-link" @click="retry(m)">重试</text>
              </view>
              <view v-if="m.text && (m.status === 'done' || m.status === 'stopped')" class="answer-actions">
                <view class="act-btn" :class="{ ok: copiedKey === m.key }" @click="copyAnswer(m)">
                  <Icon :name="copiedKey === m.key ? 'check' : 'copy'" :size="14" color="currentColor" />
                  <text>{{ copiedKey === m.key ? "已复制" : "复制" }}</text>
                </view>
                <text v-if="m.spent" class="spent">本次用了 {{ m.spent }} 积分</text>
              </view>
              <view v-if="refinable(m)" class="chips refine">
                <text v-for="r in REFINES" :key="r.label" class="chip-btn" @click="prefill(r.text)">{{ r.label }}</text>
              </view>
              <view v-if="m.suggestions?.length && m === messages[messages.length - 1] && !sending && m.status === 'done'" class="chips">
                <text v-for="(c, i) in m.suggestions" :key="c" class="chip-btn" :class="{ first: i === 0 }" @click="send(c, [], true)">{{ c }}</text>
              </view>
            </view>
          </view>
        </view>
      </scroll-view>

      <view class="composer">
        <!-- 星络以为现在在聊什么：没说的地点、天数按这里的来；点 × 换个话题 -->
        <view v-if="topicText" class="topic" :title="topic?.task || ''">
          <text class="topic-label">正在聊</text>
          <text class="topic-text">{{ topicText }}</text>
          <view class="topic-x" title="换个话题" @click="clearTopic"><Icon name="close" :size="11" color="var(--muted)" /></view>
        </view>
        <view class="composer-box" :class="{ talk }">
          <view v-if="pending.length" class="att-list">
            <view v-for="(a, i) in pending" :key="a.key" class="att" :class="a.state">
              <Icon :name="fileIcon(a.name)" :size="14" color="var(--muted)" />
              <view class="att-body">
                <text class="att-name">{{ a.name }}</text>
                <text class="att-state">{{ a.state === "uploading" ? "识别中，图片和扫描件要十几秒…" : a.state === "error" ? a.error : a.view?.error ? "没识别出来：" + a.view.error : `已识别 ${a.view?.chars} 字` }}</text>
              </view>
              <view class="att-x" @click="pending.splice(i, 1)"><Icon name="close" :size="12" color="var(--muted)" /></view>
            </view>
          </view>
          <!-- 手机默认按住说话：左边换键盘，右边拍照、加文件 -->
          <view v-if="talk" class="voice-row">
            <view class="vr-btn" role="button" aria-label="打字输入" @click="useKeyboard"><Icon name="keyboard" :size="24" color="var(--ink)" /></view>
            <HoldToTalk @text="sendVoice" />
            <view v-if="sending" class="vr-btn stop" role="button" aria-label="停止" @click="stop"><Icon name="stop" :size="14" color="#fff" fill /></view>
            <view class="vr-btn" role="button" aria-label="拍照" @click="takePhoto"><Icon name="camera" :size="24" color="var(--ink)" /></view>
            <view class="vr-btn" role="button" aria-label="上传文件" @click="pickFiles"><Icon name="add" :size="24" color="var(--ink)" /></view>
          </view>
          <template v-else>
            <textarea
              id="chat-input"
              v-model="input"
              class="composer-input"
              :focus="inputFocus"
              :auto-height="true"
              :maxlength="4000"
              :show-confirm-bar="false"
              confirm-type="return"
              :placeholder="hero ? '明天下午三点去华西医院拿报告，或者：周末从' + city + '出发玩两天…' : sending ? '可以随时补充，星络下一步就会看到' : '你可以继续补充需求，例如：更换航班、增加景点…'"
              @confirm="sendInput"
              @blur="inputFocus = false"
            />
            <view class="composer-tools">
              <view class="tool" @click="pickFiles"><Icon name="plus" :size="14" color="var(--muted)" /><text>上传文件</text></view>
              <template v-if="hero">
                <view class="tool" @click="goPage('/pages/search/flight')"><Icon name="depart" :size="14" color="var(--muted)" /><text>{{ wide ? "机票比价" : "机票" }}</text></view>
                <view class="tool" @click="goPage('/pages/search/hotel')"><Icon name="bed" :size="14" color="var(--muted)" /><text>{{ wide ? "酒店比价" : "酒店" }}</text></view>
              </template>
              <VoiceButton v-if="wide" @text="addVoice" />
              <view v-else class="tool-ic" role="button" aria-label="按住说话" title="按住说话" @click="useTalk"><Icon name="mic" :size="18" color="var(--ink)" /></view>
              <view v-if="sending && !input.trim()" class="send stop-btn" title="停止" @click="stop"><Icon name="stop" :size="14" color="#fff" fill /></view>
              <view v-else class="send" :class="{ off: !canSend }" @click="sendInput"><Icon name="send" :size="18" color="#fff" /></view>
            </view>
          </template>
        </view>
      </view>

      <!-- 今天有航班：直接放动态卡片（免费试查 / 会员不限） -->
      <view v-if="hero && todayFlight" class="today-flight">
        <view class="tf-title">今天的航班 · {{ todayFlight.time }} {{ todayFlight.title }}</view>
        <FlightStatusCard :flight-no="todayFlight.no" :date="ymd(new Date())" />
      </view>

      <view v-if="hero" class="hero-starts">
        <view v-for="c in STARTS" :key="c.title" class="start" @click="c.go()">
          <view class="start-ic"><Icon :name="c.icon" :size="18" color="var(--accent)" /></view>
          <view class="start-body">
            <text class="start-title">{{ c.title }}</text>
            <text class="start-desc">{{ c.desc }}</text>
          </view>
          <Icon name="right" :size="14" color="var(--muted)" />
        </view>
      </view>
    </view>

    <CityPicker v-if="picking" :current="city" @close="picking = false" @pick="changeCity" />
    <PlanPanel v-if="showPanel" class="side-panel" :trip="latestTrip" :plans="latestPlans" @send="send" @close="panelClosed = true" />
  </view>
  </Shell>
</template>

<script setup lang="ts">
import { computed, nextTick, reactive, ref, watch, onMounted, onUnmounted } from "vue";
import { onLoad, onShow } from "@dcloudio/uni-app";
import { api } from "../../api";
import { ApiError, getToken, showError } from "../../api/http";
import { streamMessage } from "../../api/sse";
import type { Card, ChatMessage, Conversation, Progress } from "../../api/types";
import MarkdownView from "../../components/MarkdownView.vue";
import ChatCard from "../../components/cards/ChatCard.vue";
import Icon from "../../components/Icon.vue";
import BrandMark from "../../components/BrandMark.vue";
import PlanPanel from "../../components/PlanPanel.vue";
import CityPicker from "../../components/CityPicker.vue";
import FlightStatusCard from "../../components/FlightStatusCard.vue";
import Shell from "../../components/Shell.vue";
import ConvSidebar from "../../components/ConvSidebar.vue";
import UserAvatar from "../../components/UserAvatar.vue";
import VoiceButton from "../../components/VoiceButton.vue";
import HoldToTalk from "../../components/HoldToTalk.vue";
import { useWide } from "../../utils/screen";
import { savePlans } from "../../utils/plans";
import { currentCity, pickedCity, setCurrentCity } from "../../utils/place";
import { creditTotal, refreshCredits } from "../../utils/credits";
import { flightNoIn } from "../../utils/priceCheck";
import { dayLabel, hm, markdownToPlain, relativeTime, SKILL_NAMES, ymd } from "../../utils/format";
import { ensureMediaTicket } from "../../utils/media";
import { fileIcon, fileUrl, splitAttachments, UPLOAD_EXTS, type Attached } from "../../utils/attach";
import { loadDraft, saveDraft, takeHandoff } from "../../utils/handoff";
import type { ScheduleEvent, TodayAgenda, WeatherToday, UploadView } from "../../api/types";

/** 页面上的一条消息；assistant 消息的 status 跟着流式事件变化。 */
interface UiMessage {
  key: number;
  role: "user" | "assistant";
  text: string;
  /** 工具发来的卡片，offset 是它在 text 里的位置 */
  cards: Card[];
  skillId?: string;
  skillName?: string;
  status?: "waiting" | "streaming" | "done" | "stopped" | "error";
  error?: string;
  /** 积分不够：错误下面给个购买积分的入口 */
  quota?: boolean;
  /** 这一轮用了多少积分（回答结束后按前后余额算） */
  spent?: number;
  /** 用户消息带的附件 */
  files?: Attached[];
  /** 回答下面的快捷回复，只在最新一条回答下显示 */
  suggestions?: string[];
  /** 工具执行中的实时进度（比价查到第几家），按 id 覆盖；回答结束后不再显示 */
  progress?: Progress[];
  /** 回答过程中补充的话：waiting 等星络看到，seen 已看到；addId 是发给后端的编号 */
  addState?: "waiting" | "seen";
  addId?: string;
}

/** 输入框上方待发送的附件：上传完就已经识别好了 */
interface PendingFile {
  key: number;
  name: string;
  state: "uploading" | "ok" | "error";
  view?: UploadView;
  error?: string;
}
const pending = ref<PendingFile[]>([]);
const MAX_FILES = 5;
/** 有字，或者有识别完的附件、没有还在上传的，才能发 */
const canSend = computed(() => !pending.value.some((a) => a.state === "uploading")
  && (!!input.value.trim() || pending.value.some((a) => a.state === "ok")));

/** 还能再带几个文件；满了提示一下返回 0 */
function fileRoom(): number {
  const room = MAX_FILES - pending.value.length;
  if (room <= 0) uni.showToast({ title: `一次最多带 ${MAX_FILES} 个文件`, icon: "none" });
  return Math.max(room, 0);
}

/** 选文件并逐个上传识别；失败的留在列表里显示原因，可以删掉。 */
function pickFiles() {
  const room = fileRoom();
  if (!room) return;
  uni.chooseFile({
    count: room,
    extension: UPLOAD_EXTS,
    success: (res) => uploadPicked((Array.isArray(res.tempFiles) ? res.tempFiles : [res.tempFiles]) as any[], room),
  });
}

/** 拍一张照片（手机上直接打开相机），和选的文件一样上传识别 */
function takePhoto() {
  const room = fileRoom();
  if (!room) return;
  uni.chooseImage({
    count: 1,
    sourceType: ["camera"],
    success: (res) => uploadPicked((Array.isArray(res.tempFiles) ? res.tempFiles : [res.tempFiles]) as any[], room),
  });
}

function uploadPicked(files: any[], room: number) {
  for (const f of files.slice(0, room)) {
    const item = reactive<PendingFile>({ key: ++seq, name: f.name || "照片.jpg", state: "uploading" });
    pending.value.push(item);
    api.uploadFile({ path: f.path, name: f.name || "照片.jpg", file: f instanceof File ? f : undefined })
      .then((view) => {
        item.view = view;
        item.state = "ok";
      })
      .catch((e) => {
        item.state = "error";
        item.error = e instanceof Error ? e.message : String(e);
      });
  }
}

/** 输入框发送：带上识别好的附件；只发了文件没打字时补一句。 */
/**
 * 输入框的回车：电脑上 Enter 发送、Shift+Enter 或 Ctrl+Enter 换行；手机上 Enter 就是换行，点发送按钮发。
 * uni 的 textarea 设了 confirm-type 后会把所有回车都拦成"确认"，换不了行，所以这里改成 return 类型、自己监听按键。
 * 中文输入法选词时的回车（isComposing）不算。
 */
function onComposerKeydown(e: KeyboardEvent) {
  if (e.key !== "Enter" || e.isComposing || (e as KeyboardEvent & { keyCode?: number }).keyCode === 229) return;
  const el = e.target as HTMLElement | null;
  if (!el || el.tagName !== "TEXTAREA" || !el.closest("#chat-input")) return;
  if (!wide.value || e.shiftKey || e.ctrlKey || e.metaKey || e.altKey) return;
  e.preventDefault();
  sendInput();
}

onMounted(() => {
  // #ifdef H5
  document.addEventListener("keydown", onComposerKeydown, true);
  // #endif
});

onUnmounted(() => {
  // #ifdef H5
  document.removeEventListener("keydown", onComposerKeydown, true);
  // #endif
});

function sendInput() {
  if (sending.value) {
    interject();
    return;
  }
  if (!canSend.value) return;
  const ok = pending.value.filter((a) => a.state === "ok" && a.view);
  const text = input.value.trim() || (ok.length > 1 ? "帮我看看这几个文件" : "帮我看看这个文件");
  const files = ok.map((a) => ({ id: a.view!.id, name: a.view!.name }));
  pending.value = [];
  send(text, files);
}

/** 在新标签页打开原文件 */
async function openFile(id: string) {
  await ensureMediaTicket();
  window.open(fileUrl(id), "_blank");
}

/** 示例问题，城市用顶栏选的当前城市；icon 是前面的双色图标 */
const city = currentCity();
const suggestions = [
  { text: `帮我规划${city} 4 天 3 晚行程`, icon: "calendar" },
  { text: `带父母去${city}，有哪些适合的景点？`, icon: "compass" },
  { text: `${city}有哪些必吃的美食？`, icon: "food" },
  { text: `${city}这周天气怎么样？`, icon: "weather" },
  { text: `帮我找去${city}的机票`, icon: "plane" },
];

const wide = useWide();

/** 当前会话里最后一张行程卡，电脑上的右侧面板显示它；之后在对话里局部改过的，版本号用最新改动卡上的，面板会重新加载 */
const latestTrip = computed(() => {
  let changed: { tripId: number; version: number } | null = null;
  for (let i = messages.value.length - 1; i >= 0; i--) {
    for (const c of [...messages.value[i].cards].reverse()) {
      if (c.kind === "trip_change" && !changed) changed = c.data;
      if (c.kind === "trip") return changed && changed.tripId === c.data.tripId ? { ...c.data, version: changed.version } : c.data;
    }
  }
  return null;
});

/** 当前会话里最后一张方案卡（三套方案），右侧面板在还没有行程时显示它 */
const latestPlans = computed(() => {
  for (let i = messages.value.length - 1; i >= 0; i--) {
    const card = [...messages.value[i].cards].reverse().find((c) => c.kind === "plan_options");
    if (card) return card.data;
  }
  return null;
});

/**
 * 回答顶部的进度：路由完成算"理解需求"，每张卡片对应一步；还没结束时，工具报的实时进度（比价查到第几家）
 * 排在后面，没有实时进度时最后一步显示"处理中"。实时进度只在回答过程中显示，结束后由卡片那一步代替。
 */
function steps(m: UiMessage): { title: string; detail?: string; state: "done" | "doing" }[] {
  if (m.role !== "assistant" || (!m.cards.length && m.status === "done")) return [];
  const out: { title: string; detail?: string; state: "done" | "doing" }[] = [];
  if (m.skillId) out.push({ title: "理解你的需求", detail: m.skillName || skillName(m.skillId), state: "done" });
  for (const c of m.cards) {
    const d = c.data || {};
    if (c.kind === "flights") out.push({ title: "查询航班信息", detail: `${d.origin} → ${d.destination}，找到 ${d.flights?.length ?? 0} 个航班`, state: "done" });
    else if (c.kind === "hotels") out.push({ title: "查询酒店信息", detail: `比价 ${d.results?.length ?? 0} 家酒店`, state: "done" });
    else if (c.kind === "restaurants") out.push({ title: "查询美食", detail: `找到 ${d.restaurants?.length ?? 0} 家餐厅`, state: "done" });
    else if (c.kind === "trip") out.push({ title: "生成行程方案", detail: `${d.title}（${d.days?.length ?? 0} 天）`, state: "done" });
    else if (c.kind === "trip_change") out.push({ title: "修改行程", detail: (d.changes || [])[0] || d.title, state: "done" });
    else if (c.kind === "plan_options") out.push({ title: "生成三套方案", detail: (d.options || []).map((o: any) => o.title).join("、"), state: "done" });
    else if (c.kind === "requirement") out.push({ title: "整理需求", detail: "请在卡片上确认", state: "done" });
  }
  for (const p of m.progress || []) if (p.id.startsWith("interject:")) out.push({ title: "收到补充，按补充调整", detail: p.detail, state: "done" });
  if (m.status === "waiting" || m.status === "streaming") {
    const live = (m.progress || []).filter((p) => !p.done);
    for (const p of live) out.push({ title: p.title, detail: p.detail, state: "doing" });
    if (!live.length) out.push({ title: m.cards.length ? "整理结果中…" : "正在查询…", state: "doing" });
  }
  return out.length > 1 || m.status !== "done" ? out : [];
}

/** 刚复制的是哪条回答，按钮显示"已复制"两秒 */
const copiedKey = ref<number | null>(null);

/** 复制一条回答：转成纯文本（去掉加粗、井号这些 Markdown 记号），粘到微信、备忘录里也干净。 */
function copyAnswer(m: UiMessage) {
  uni.setClipboardData({
    data: markdownToPlain(m.text),
    success: () => {
      copiedKey.value = m.key;
      setTimeout(() => {
        if (copiedKey.value === m.key) copiedKey.value = null;
      }, 2000);
    },
    fail: () => uni.showToast({ title: "复制失败，可以选中文字手动复制", icon: "none" }),
  });
}





const conversations = ref<Conversation[]>([]);
const currentId = ref<string | null>(null);
const messages = ref<UiMessage[]>([]);

/** 电脑上的右侧面板：会话里有行程或方案才显示，平时对话居中占满；用户收起后，来了新的行程或方案再自动展开 */
const panelClosed = ref(false);
const hasPanel = computed(() => !!(latestTrip.value || latestPlans.value?.options?.length));
const showPanel = computed(() => wide.value && hasPanel.value && !panelClosed.value);
watch([latestTrip, latestPlans], () => (panelClosed.value = false));

// 记下最近的方案，方案对比页从本地读
watch(latestPlans, (plans) => {
  if (plans) savePlans(plans, currentId.value);
});
const input = ref(loadDraft("chat"));
const sending = ref(false);
/** 历史对话：手机上是抽屉；电脑上是左边一栏，可以收起，记住上次的选择 */
const showList = ref(false);
const sidebar = ref<InstanceType<typeof ConvSidebar> | null>(null);

// 输入框的字存成草稿，刷新、出错都不丢
watch(input, (v) => saveDraft("chat", v));
// 当前会话写进地址栏：刷新还在这个会话；点"问星络"或 Logo 打开的是不带 id 的首页
watch(currentId, (id) => {
  loadTopic();
  // #ifdef H5
  history.replaceState(history.state, "", id ? `#/pages/chat/chat?id=${id}` : "#/pages/chat/chat");
  // #endif
});

/** 当前话题（后端的对话状态）：正在做的事和已知条件 */
const topic = ref<{ task: string | null; items: { key: string; label: string; value: string }[] } | null>(null);

/** 标签上的字：已知条件连起来（信阳 · 4天 · 2人），没有条件时显示正在做的事 */
const topicText = computed(() => {
  const t = topic.value;
  if (!t) return "";
  const unit: Record<string, (v: string) => string> = {
    days: (v) => (/^\d+$/.test(v) ? `${v}天` : v),
    people: (v) => (/^\d+$/.test(v) ? `${v}人` : v),
    budget: (v) => (/^\d+$/.test(v) ? `预算¥${v}` : v),
    origin: (v) => `从${v}出发`,
  };
  const parts = t.items.map((i) => (unit[i.key] ? unit[i.key](i.value) : i.value));
  return parts.length ? parts.join(" · ") : t.task || "";
});

/** 读当前会话的话题；新对话没有 */
async function loadTopic() {
  const id = currentId.value;
  if (!id) {
    topic.value = null;
    return;
  }
  try {
    const t = await api.conversationState(id);
    if (id === currentId.value) topic.value = t;
  } catch {
    // 读不到不显示，不影响聊天
  }
}

/** 点了 ×：清掉话题，下一句当新话题 */
async function clearTopic() {
  const id = currentId.value;
  topic.value = null;
  if (id) await api.clearConversationState(id).catch(showError);
}

/** 方案或行程出来后，回答下面固定给的几种调整，点了放进输入框补充后再发 */
const REFINES = [
  { label: "调整预算", text: "预算调整为每人 " },
  { label: "换掉去过的景点", text: "这些地方我去过了，换成别的：" },
  { label: "少走点路", text: "每天少走点路，步行强度降低一些" },
  { label: "补充条件", text: "再补充几个条件：" },
];

const scrollTop = ref(0);
let controller: AbortController | null = null;
let seq = 0;

const currentTitle = computed(() => {
  const c = conversations.value.find((x) => x.id === currentId.value);
  return c?.title || "新对话";
});

onShow(() => {
  // 电脑上默认展开对话列表，收起过就记住
  if (wide.value) showList.value = uni.getStorageSync("chat:list") !== "0";
  loadConversations();
  loadHome();
});

/** 从首页等处跳过来：q 是要直接发的问题，id 是要打开的会话。 */
onLoad(async (query) => {
  if (query?.id) {
    await open({ id: query.id } as Conversation, true);
  }
  if (query?.q) {
    send(decodeURIComponent(query.q));
  } else if (query?.handoff) {
    const h = takeHandoff();
    if (h) send(h.text, h.files);
  }
});

/** 刷新左侧会话列表，失败只提示不打断；没登录不请求（App 会跳登录页）。 */
async function loadConversations() {
  if (!getToken()) return;
  try {
    conversations.value = await api.conversations();
    sidebar.value?.load();
  } catch (e) {
    showError(e);
  }
}

/** 按卡片位置把回答切成"文字、卡片、文字…"几段，卡片插在它出现时已输出的文字后面。 */
function segments(m: UiMessage): { key: string; text?: string; card?: Card }[] {
  const out: { key: string; text?: string; card?: Card }[] = [];
  let pos = 0;
  const cards = [...m.cards].sort((a, b) => (a.offset ?? 0) - (b.offset ?? 0));
  cards.forEach((card, i) => {
    const at = Math.min(card.offset ?? m.text.length, m.text.length);
    if (at > pos && m.text.slice(pos, at).trim()) out.push({ key: `t${i}`, text: m.text.slice(pos, at) });
    pos = Math.max(pos, at);
    out.push({ key: `c${i}`, card });
  });
  if (m.text.slice(pos).trim()) out.push({ key: "tail", text: m.text.slice(pos) });
  return out;
}

/** 历史消息的 metadata 里取卡片。 */
function cardsOf(m: ChatMessage): Card[] {
  if (!m.metadata) return [];
  try {
    const meta = typeof m.metadata === "string" ? JSON.parse(m.metadata) : m.metadata;
    return Array.isArray(meta?.cards) ? meta.cards : [];
  } catch {
    return [];
  }
}

/** 历史消息 metadata 里存的快捷回复 */
function suggestionsOf(m: ChatMessage): string[] {
  if (!m.metadata) return [];
  try {
    const meta = typeof m.metadata === "string" ? JSON.parse(m.metadata) : m.metadata;
    return Array.isArray(meta?.suggestions) ? meta.suggestions : [];
  } catch {
    return [];
  }
}

function skillName(id: string) {
  return SKILL_NAMES[id] || id;
}

/** 打开或收起历史对话（电脑上记住选择）。 */
function toggleList() {
  showList.value = !showList.value;
  if (wide.value) uni.setStorageSync("chat:list", showList.value ? "1" : "0");
}

/** 最新一条回答带行程或方案、已经说完时，下面给几种常用调整 */
function refinable(m: UiMessage): boolean {
  return m === messages.value[messages.value.length - 1] && !sending.value && m.status === "done"
    && m.cards.some((c) => c.kind === "trip" || c.kind === "plan_options" || c.kind === "trip_change");
}

/** 语音转好的文字接在输入框后面，用户看过再发 */
function addVoice(text: string) {
  input.value = input.value.trim() ? `${input.value.trim()} ${text}` : text;
}

/** 手机输入方式：默认按住说话，切到打字后记住，下次打开还是打字 */
const TALK_KEY = "chat:input-mode";
const talkMode = ref(uni.getStorageSync(TALK_KEY) !== "text");
const talk = computed(() => talkMode.value && !wide.value);
const inputFocus = ref(false);

function useKeyboard() {
  talkMode.value = false;
  uni.setStorageSync(TALK_KEY, "text");
  // 等输入框渲染出来再弹键盘
  nextTick(() => (inputFocus.value = true));
}

function useTalk() {
  talkMode.value = true;
  uni.setStorageSync(TALK_KEY, "talk");
}

/** 按住说完松开：直接发出去（星络在回答时就是补充一句）；文件还在识别发不了时切回打字，让用户看到这段字 */
function sendVoice(text: string) {
  addVoice(text);
  if (sending.value || canSend.value) {
    sendInput();
  } else {
    useKeyboard();
    uni.showToast({ title: "文件还在识别，识别完再发", icon: "none" });
  }
}

/** 把一句话放进输入框，补充完再发 */
function prefill(text: string) {
  input.value = text;
}

/** 没打开任何对话、也没有消息时，整页就是首页的样子 */
const hero = computed(() => !currentId.value && !messages.value.length);

const picking = ref(false);
const events = ref<ScheduleEvent[]>([]);
const agenda = ref<TodayAgenda | null>(null);
const weather = ref<WeatherToday | null>(null);
/** 首页天气的下次查询时间：成功半小时一次（和后端缓存一致），失败 5 分钟后再试，不重复占查询额度 */
let weatherNext = 0;

/** 最近一条还没到时间的日程（全天的当天也算），首页上显示一行；今天算出了几点出门的，直接说几点出门 */
const nextEvent = computed(() => {
  const go = agenda.value?.entries.find((x) => !x.past && x.time !== "全天" && x.leaveAt);
  if (go) return { title: go.title, location: go.place, when: `今天 ${go.leaveAt} 出门` };
  const now = Date.now();
  const today = ymd(new Date());
  const e = events.value
    .filter((x) => (x.allDay ? ymd(new Date(x.startAt)) >= today : Date.parse(x.startAt) > now))
    .sort((a, b) => a.startAt.localeCompare(b.startAt))[0];
  if (!e) return null;
  const d = new Date(e.startAt);
  return { title: e.title, location: e.location, when: `${dayLabel(d)} ${e.allDay ? "全天" : hm(d)}` };
});

/** 今天安排里第一个还没过的航班（标题里带航班号），出发当天在首页直接看动态 */
const todayFlight = computed(() => {
  const e = agenda.value?.entries.find((x) => x.kind === "TRIP" && !x.past && flightNoIn(x.title));
  return e ? { no: flightNoIn(e.title)!, time: e.time, title: e.title } : null;
});

/** 首页用到的提醒、今日安排和天气；每次回到这页都刷新，取不到就不显示 */
function loadHome() {
  if (!getToken()) return;
  const today = ymd(new Date());
  api.events(today, ymd(new Date(Date.now() + 30 * 86400000))).then((list) => (events.value = list)).catch(() => {});
  api.today(city).then((a) => (agenda.value = a)).catch(() => {});
  if (Date.now() >= weatherNext) {
    weatherNext = Date.now() + 5 * 60 * 1000;
    api.weatherToday(city).then((w) => {
      weather.value = w;
      weatherNext = Date.now() + 30 * 60 * 1000;
    }).catch(() => {});
  }
}

/** 手机上点天气这一行换城市（顶部导航在手机上不显示），电脑上城市在导航里换，这里点开天气页看详情 */
function tapWeather() {
  if (wide.value) goPage("/pages/weather/weather?city=" + encodeURIComponent(city));
  else picking.value = true;
}

function changeCity(c: string) {
  picking.value = false;
  setCurrentCity(c);
  weather.value = null;
  weatherNext = 0;
  uni.reLaunch({ url: "/pages/chat/chat" });
}

function goTab(url: string) {
  uni.reLaunch({ url });
}

const STARTS = [
  { title: "加一件事", desc: "说时间和地点，我算几点出门", icon: "clock", go: () => prefill("明天下午三点去") },
  { title: "周末不知道去哪", desc: "按出发地和预算推荐去处", icon: "compass", go: () => prefill(`从${city}出发，周末玩两天，预算1500元，推荐几个地方`) },
  { title: "已有目的地，帮我规划", desc: "路线、交通、住宿一次排好", icon: "route", go: () => prefill(`从${city}出发去`) },
];

function goPage(url: string) {
  uni.navigateTo({ url });
}

/** 出错的回答重新发一次：去掉这一问一答，用原来的文字和附件重发 */
function retry(m: UiMessage) {
  const i = messages.value.indexOf(m);
  const question = messages.value[i - 1];
  if (i < 1 || question?.role !== "user") return;
  messages.value.splice(i - 1, 2);
  send(question.text, question.files || []);
}

/** 回到空白的新对话；真正建会话放到发第一条消息时。 */
function startNew() {
  if (sending.value) return;
  currentId.value = null;
  messages.value = [];
  if (!wide.value) showList.value = false;
}

/** 打开一个历史会话，只显示用户和助手的消息；quiet 时打不开（比如已删除）就静默回到新对话。 */
async function open(c: Conversation, quiet = false) {
  if (sending.value) return;
  if (!wide.value) showList.value = false;
  currentId.value = c.id;
  try {
    const history = await api.messages(c.id);
    messages.value = history
      .filter((m) => m.role === "USER" || m.role === "ASSISTANT")
      .sort((a, b) => a.id - b.id)
      .map((m) => ({
        key: ++seq,
        role: m.role === "USER" ? "user" : "assistant",
        ...(m.role === "USER" ? splitAttachments(m.content) : { text: m.content }),
        cards: cardsOf(m),
        suggestions: m.role === "ASSISTANT" ? suggestionsOf(m) : undefined,
        skillId: m.role === "ASSISTANT" && c.skillId ? c.skillId : undefined,
        status: "done",
      }));
    scrollToBottom();
  } catch (e) {
    if (quiet) {
      currentId.value = null;
      messages.value = [];
    } else showError(e);
  }
}

/** 会话删掉后：删的是当前会话就回到新对话，再刷新列表。 */
async function onDeleted(c: Conversation) {
  if (c.id === currentId.value) startNew();
  await loadConversations();
}

/** 发一条消息并流式显示回答，第一条消息时先建会话；chip 表示点的是快捷回复（后端沿用当前技能、记下点了哪个）。 */
async function send(raw: string, files: Attached[] = [], chip = false) {
  const text = raw.trim();
  if (!text || sending.value) return;
  input.value = "";
  sending.value = true;
  messages.value.push({ key: ++seq, role: "user", text, cards: [], files });
  messages.value.push({ key: ++seq, role: "assistant", text: "", cards: [], status: "waiting" });
  // 取响应式代理，后面直接改它，界面才会更新
  const answer = messages.value[messages.value.length - 1];
  scrollToBottom();

  controller = new AbortController();
  // 记下发之前的积分，回答结束后算这一轮用了多少
  const before = creditTotal.value ?? (await refreshCredits());
  try {
    if (!currentId.value) {
      currentId.value = (await api.createConversation()).id;
    }
    await streamMessage(currentId.value, text, (event) => {
      if (event.type === "route") {
        answer.skillId = event.skillId;
        answer.skillName = event.skillName;
        // 路由时已经更新了话题，马上刷新标签
        loadTopic();
      } else if (event.type === "delta") {
        answer.text += event.text || "";
        answer.status = "streaming";
        scrollToBottom();
      } else if (event.type === "card" && event.card) {
        answer.cards.push(event.card);
        answer.status = "streaming";
        scrollToBottom();
      } else if (event.type === "progress" && event.progress?.id.startsWith("interject:")) {
        const added = messages.value.find((x) => x.addId === event.progress!.id.slice("interject:".length));
        if (added) added.addState = "seen";
        (answer.progress || (answer.progress = [])).push(event.progress);
      } else if (event.type === "progress" && event.progress) {
        const list = answer.progress || (answer.progress = []);
        const i = list.findIndex((p) => p.id === event.progress!.id);
        if (i >= 0) list[i] = event.progress;
        else list.push(event.progress);
      } else if (event.type === "suggestions") {
        answer.suggestions = event.suggestions || [];
        scrollToBottom();
      } else if (event.type === "error") {
        answer.status = "error";
        answer.error = event.message || "这次回答出错了";
      } else if (event.type === "done" && answer.status !== "error") {
        answer.status = "done";
      }
    }, controller.signal, { files: files.map((f) => f.id), chip, city: pickedCity() });
    if (answer.status === "waiting" || answer.status === "streaming") {
      answer.status = "done";
    }
  } catch (e) {
    if (e instanceof DOMException && e.name === "AbortError") {
      answer.status = "stopped";
    } else {
      answer.status = "error";
      answer.error = e instanceof Error ? e.message : String(e);
      answer.quota = e instanceof ApiError && e.code === 402;
    }
  } finally {
    sending.value = false;
    controller = null;
    scrollToBottom();
    loadConversations();
    loadTopic();
    refreshCredits().then((after) => {
      if (before != null && after != null && before > after) answer.spent = before - after;
    });
    // 星络这一轮没来得及看到的补充：从原位置拿掉，合成一条正常发出去
    const left = messages.value.filter((x) => x.addState === "waiting");
    for (const x of messages.value) if (x.addState === "seen") x.addState = undefined;
    if (left.length) {
      messages.value = messages.value.filter((x) => x.addState !== "waiting");
      send(left.map((x) => x.text).join("\n"));
    }
  }
}

/** 回答过程中补充：插在这条回答前面显示，交给后端，星络下一次工具调用结束后看到。 */
async function interject() {
  const text = input.value.trim();
  if (!text || !sending.value) return;
  input.value = "";
  const addId = String(++seq);
  const at = messages.value.length - 1;
  messages.value.splice(at, 0, { key: ++seq, role: "user", text, cards: [], addState: "waiting", addId });
  scrollToBottom();
  try {
    // 会话还没建好、或者超过 500 字（后端一句补充最多收 500 字）时先留着，这轮结束后正常发送
    if (currentId.value && text.length <= 500) await api.interject(currentId.value, addId, text);
  } catch (e) {
    // 没交上去的同样留着，回答结束后正常发送
  }
}

/** 不等了：停掉当前回答，补充的话在回答结束时自动合成一条重新发 */
function restartNow() {
  stop();
}

/** 停止接收当前回答。后端已经生成的部分仍会存进记录。 */
function stop() {
  controller?.abort();
}

/** 滚到底：scroll-top 的值变了才会生效，所以在两个大数之间切换。 */
function scrollToBottom() {
  nextTick(() => {
    scrollTop.value = scrollTop.value === 1e7 ? 1e7 + 1 : 1e7;
  });
}

/** 对话次数用完时去会员页 */
function openMember() {
  uni.navigateTo({ url: "/pages/member/member" });
}
</script>

<style scoped>
.chat {
  display: flex;
  height: calc(100vh - var(--window-top) - var(--window-bottom));
  overflow: hidden;
}

/* 会话列表 */
.aside {
  width: 280px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  background: var(--surface);
  border-right: 1px solid var(--line);
}
.aside-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 14px;
  border-bottom: 1px solid var(--line);
}
.aside-head .btn { margin: 0; }
.aside-search { display: flex; align-items: center; gap: 6px; margin: 10px 12px 4px; padding: 0 10px; height: 34px; border-radius: 8px; background: var(--surface-2); }
.aside-search-input { flex: 1; font-size: 13px; }
.aside-clear { display: flex; cursor: pointer; }
.conv-rename { display: flex; align-items: center; gap: 8px; }
.conv-top { display: flex; align-items: center; gap: 6px; }
.conv-top .conv-title { flex: 1; min-width: 0; }
.conv-menu { opacity: 0; }
.conv:hover .conv-menu, .conv.active .conv-menu { opacity: 1; }
@media (hover: none) { .conv-menu { opacity: 1; } }
.conv-input { flex: 1; height: 32px; font-size: 14px; min-width: 0; }
.conv-act { color: var(--accent); cursor: pointer; white-space: nowrap; font-size: 12px; }
.conv-act.muted { color: var(--muted); }
.conv-act.first { margin-left: auto; color: var(--muted); }
.conv-act.first:hover { color: var(--accent); }
.aside-title { font-weight: 600; }
.aside-list { flex: 1; height: 0; }
.conv {
  padding: 10px 14px;
  border-bottom: 1px solid var(--line);
  cursor: pointer;
}
.conv.active { background: var(--accent-soft); }
.conv-title {
  font-size: 14px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.conv-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 4px;
  font-size: 12px;
}
.conv-del { color: var(--muted); padding: 2px 4px; }
.conv-del:hover { color: var(--danger); }
.mask { display: none; }

/* 主区域 */
.main { flex: 1; min-width: 0; display: flex; flex-direction: column; }
.toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 16px;
  border-bottom: 1px solid var(--line);
  background: var(--surface);
}
.toolbar .btn { margin: 0; }
.tb-icon { width: 36px; height: 36px; border-radius: 8px; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.toolbar .toolbar-title { flex: 1; min-width: 0; text-align: center; }
/* 电脑：没有标题栏，悬浮的小按钮 */
.main { position: relative; }
.float-bar { position: absolute; top: 12px; left: 12px; right: 12px; z-index: 5; display: flex; gap: 6px; pointer-events: none; }
.float-btn { pointer-events: auto; height: 32px; min-width: 32px; padding: 0 8px; box-sizing: border-box; border-radius: 8px; background: var(--surface); border: 1px solid var(--line); display: flex; align-items: center; justify-content: center; cursor: pointer; font-size: 13px; }
.float-btn:hover { background: var(--surface-2); }
.float-btn.right { margin-left: auto; }
/* 对话列表的外框交给 ConvSidebar */
.aside { background: transparent; border-right: none; }
.aside :deep(.cs) { width: 100%; }
.tb-btn { display: inline-flex; align-items: center; gap: 4px; }
.toolbar-title {
  flex: 1;
  min-width: 0;
  font-size: 14px;
  color: var(--muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.messages { flex: 1; height: 0; }
.thread {
  max-width: 880px;
  margin: 0 auto;
  padding: 16px max(16px, env(safe-area-inset-right)) 24px max(16px, env(safe-area-inset-left));
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.welcome { padding: 8px 0; display: flex; flex-direction: column; gap: 14px; }
.greet { display: flex; gap: 8px; align-items: flex-start; }
.greet-bubble {
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: 4px 16px 16px 16px;
  padding: 10px 14px;
  font-size: 14px;
}
.suggestions { display: flex; flex-direction: column; gap: 8px; margin-top: 10px; }
.suggestion {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 9px 12px;
  font-size: 14px;
  cursor: pointer;
}
.suggestion:hover { border-color: var(--accent); }
.suggestion-text { flex: 1; min-width: 0; }

.msg.user { display: flex; justify-content: flex-end; }
.bubble {
  max-width: 85%;
  background: var(--accent);
  color: var(--accent-ink);
  padding: 9px 14px;
  border-radius: 16px 16px 4px 16px;
  white-space: pre-wrap;
  word-break: break-word;
}
.answer { display: flex; flex-direction: column; gap: 10px; }
.answer-text {
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: 4px 16px 16px 16px;
  padding: 12px 16px;
}
.answer-head { display: flex; align-items: center; gap: 8px; margin-bottom: -2px; }
.status { color: var(--muted); font-size: 14px; }
.error {
  margin-top: 6px;
  color: var(--danger);
  background: var(--danger-soft);
  padding: 8px 10px;
  border-radius: 8px;
  font-size: 14px;
}
.spent { font-size: 12px; color: var(--muted); margin-left: 4px; }
.quota-link { margin-left: 8px; color: var(--accent); font-weight: 600; cursor: pointer; }
.caret {
  display: inline-block;
  width: 8px;
  height: 16px;
  background: var(--accent);
  vertical-align: text-bottom;
  animation: blink 1s steps(2) infinite;
}
@keyframes blink { 50% { opacity: 0; } }
@media (prefers-reduced-motion: reduce) { .caret { animation: none; } }

/* 输入区 */
.composer {
  border-top: 1px solid var(--line);
  background: var(--surface);
  padding: 10px max(16px, env(safe-area-inset-right)) 10px max(16px, env(safe-area-inset-left));
}
.composer-inner {
  max-width: 880px;
  margin: 0 auto;
  display: flex;
  align-items: flex-end;
  gap: 10px;
}
.composer-input {
  flex: 1;
  min-height: 24px;
  max-height: 160px;
  overflow-y: auto;
  padding: 9px 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--bg);
  color: var(--ink);
  font-size: 15px;
  line-height: 1.5;
  width: auto;
}
.composer .btn { margin: 0; flex-shrink: 0; }

/* 窄屏：会话列表变抽屉，快捷入口每行 3 个 */
/* 会话列表：抽屉 */
.aside {
  position: fixed;
  z-index: 40;
  top: 0;
  bottom: 0;
  left: 0;
  width: min(300px, 82vw);
  background: var(--surface);
  transform: translateX(-100%);
  transition: transform 0.2s ease;
}
.aside.open { transform: translateX(0); }
.mask { display: block; position: fixed; z-index: 39; inset: 0; background: rgba(0, 0, 0, 0.3); }

/* 电脑：历史对话是左边可收起的一栏；平时对话居中占满导航下面的空间；有行程或方案时左边对话、右边面板 */
.chat.wide { height: auto; flex: 1; min-height: 0; }
.chat.wide .aside { position: relative; z-index: 20; background: transparent; transform: none; width: 260px; transition: none; height: 100%; }
.chat.wide .thread { padding-top: 56px; }
.chat.wide .main { background: var(--surface); }
.chat.wide.split .main { flex: 0 0 min(560px, 42%); border-right: 1px solid var(--line); }
.chat.wide.split .thread { padding-left: 16px; padding-right: 16px; }
.side-panel { flex: 1; min-width: 0; height: 100%; }

/* 进度 */
.progress { display: flex; flex-direction: column; gap: 8px; background: var(--surface); border: 1px solid var(--line); border-radius: 14px; padding: 12px 14px; }
.pstep { display: flex; gap: 10px; align-items: flex-start; }
.pdot { width: 20px; height: 20px; border-radius: 50%; background: var(--ok); display: flex; align-items: center; justify-content: center; flex-shrink: 0; margin-top: 1px; }
.pstep.doing .pdot { background: var(--accent); animation: spin 1.2s linear infinite; }
.pstep.doing .ptitle { color: var(--accent); }
@keyframes spin { to { transform: rotate(360deg); } }
@media (prefers-reduced-motion: reduce) { .pstep.doing .pdot { animation: none; } }
.ptitle { font-size: 14px; font-weight: 600; }
.pdetail { font-size: 12px; color: var(--muted); }

/* 头部和输入框 */
.bot-name { font-size: 16px; font-weight: 800; color: var(--ink); }
.beta { font-size: 11px; font-weight: 600; padding: 1px 6px; border-radius: 6px; background: var(--accent-soft); color: var(--accent); margin-left: 4px; }
.bot-sub { font-size: 12px; color: var(--muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.greet-tip { margin-top: 6px; color: var(--muted); }
.msg.user { gap: 8px; align-items: flex-start; }
.topic { max-width: 880px; box-sizing: border-box; margin: 0 auto 6px; display: flex; align-items: center; gap: 6px; font-size: 12px; }
.topic-label { flex-shrink: 0; color: var(--muted); }
.topic-text { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; padding: 2px 8px; border-radius: 999px; background: var(--accent-soft); color: var(--accent); }
.topic-x { flex-shrink: 0; display: flex; padding: 4px; cursor: pointer; }
.composer-box { max-width: 880px; box-sizing: border-box; margin: 0 auto; border: 1px solid var(--line); border-radius: 14px; padding: 10px 12px 8px; background: var(--surface); }
.composer-box .composer-input { border: none; background: transparent; padding: 2px 0; width: 100%; }
.answer-actions { display: flex; align-items: center; gap: 6px; margin-top: -2px; }
.act-btn { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; color: var(--muted); padding: 4px 8px; border-radius: 8px; cursor: pointer; }
.act-btn:hover { background: var(--surface-2); color: var(--ink); }
.act-btn.ok { color: var(--ok); }
.chips { display: flex; flex-wrap: wrap; gap: 8px; }
.chip-btn { font-size: 13px; padding: 6px 12px; border-radius: 999px; border: 1px solid var(--line); background: var(--surface); color: var(--ink); cursor: pointer; }
.chip-btn.first { border-color: var(--accent); color: var(--accent); background: var(--accent-soft); }
.chip-btn:active { opacity: 0.7; }
.att-list { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 8px; }
.att { display: flex; align-items: center; gap: 8px; max-width: 100%; padding: 6px 8px 6px 10px; border: 1px solid var(--line); border-radius: 10px; background: var(--surface-2); }
.att.error { border-color: var(--price); }
.att-body { display: flex; flex-direction: column; min-width: 0; }
.att-name { font-size: 13px; color: var(--ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 220px; }
.att-state { font-size: 11px; color: var(--muted); }
.att.error .att-state { color: var(--price); }
.att-x { padding: 4px; cursor: pointer; }
.u-col { display: flex; flex-direction: column; align-items: flex-end; gap: 4px; max-width: 85%; min-width: 0; }
.u-col .bubble { max-width: 100%; }
.add-note { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 4px 10px; font-size: 12px; color: var(--muted); }
.add-note .link { cursor: pointer; }
.add-note .seen { display: inline-flex; align-items: center; gap: 3px; }
.b-files { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 6px; }
.b-file { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; padding: 3px 8px; border-radius: 8px; background: rgba(255, 255, 255, 0.18); cursor: pointer; max-width: 240px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.composer-tools { display: flex; align-items: center; gap: 8px; margin-top: 6px; }
.tool { display: flex; align-items: center; gap: 4px; font-size: 12px; color: var(--muted); padding: 4px 8px; border: 1px solid var(--line); border-radius: 8px; cursor: pointer; white-space: nowrap; flex-shrink: 0; }
.tool text { white-space: nowrap; }
.model { margin-left: auto; }
.composer-tools .send { margin-left: auto; flex-shrink: 0; }
@media (max-width: 1023px) { .composer-tools { gap: 6px; } .tool { padding: 4px 6px; } }
.composer-tools .model ~ .send { margin-left: 0; }
.tool-ic { width: 34px; height: 34px; border-radius: 17px; display: flex; align-items: center; justify-content: center; cursor: pointer; flex-shrink: 0; }
/* 手机按住说话那一行 */
.composer-box.talk { padding: 4px 6px; border-radius: 16px; }
.voice-row { display: flex; align-items: center; gap: 4px; }
.vr-btn { width: 40px; height: 40px; display: flex; align-items: center; justify-content: center; border-radius: 50%; cursor: pointer; flex-shrink: 0; }
.vr-btn.stop { width: 32px; height: 32px; background: var(--danger); }
.send { width: 38px; height: 38px; border-radius: 50%; background: var(--accent); display: flex; align-items: center; justify-content: center; cursor: pointer; }
.send.off { opacity: 0.45; cursor: default; }
.stop-btn { background: var(--danger); }
@media (prefers-reduced-motion: reduce) { .aside { transition: none; } }

/* 首页状态：电脑上输入框居中，手机上从上往下排；下面三个起步入口 */
.main.hero { justify-content: center; gap: 20px; padding: 0 48px 10vh; box-sizing: border-box; overflow-y: auto; }
.hero-head { display: flex; flex-direction: column; align-items: center; gap: 10px; text-align: center; }
.eyebrow { display: flex; align-items: center; gap: 6px; font-size: 13px; color: var(--muted); }
.hero-title { font-size: 34px; font-weight: 700; letter-spacing: -0.02em; line-height: 1.2; }
.hero-sub { font-size: 16px; color: var(--muted); }
.chat.wide .main.hero .composer { border-top: none; background: transparent; padding: 4px 0 0; }
.chat.wide .main.hero .composer-box { border-radius: 24px; padding: 16px 16px 12px 20px; box-shadow: var(--shadow); }
.chat.wide .main.hero .composer-input { min-height: 72px; font-size: 16px; }
.hero-starts { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; width: 100%; max-width: 880px; margin: 0 auto; }
.hero-weather { display: flex; align-items: center; gap: 6px; font-size: 14px; color: var(--muted); }
.hero-weather.tap { cursor: pointer; }
.hw-strong { font-weight: 600; color: var(--ink); }
.hw-sep { color: var(--line); }
.hw-verdict { color: var(--accent); font-weight: 600; }
.next { display: flex; align-items: center; gap: 8px; padding: 8px 14px; border-radius: 999px; background: var(--surface); border: 1px solid var(--line); font-size: 14px; cursor: pointer; max-width: 100%; box-sizing: border-box; margin-top: 4px; }
.next-when { color: var(--accent); font-weight: 600; white-space: nowrap; }
.next-title { font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.next-loc { color: var(--muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; min-width: 0; }
.today-flight { width: 100%; max-width: 880px; margin: 0 auto; box-sizing: border-box; padding: 14px 16px 6px; background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius); }
.tf-title { font-size: 13px; color: var(--muted); font-weight: 600; }
@media (max-width: 1023px) {
  /* 手机：内容在上面滚动，输入框和对话时一样贴在底部（标签栏上方），发出第一句后位置不变 */
  .main.hero { justify-content: flex-start; padding: 16px 16px 0; gap: 16px; }
  .main.hero .composer { order: 10; margin: auto -16px 0; position: sticky; bottom: 0; z-index: 2; }
  .hero-head { align-items: stretch; text-align: left; gap: 8px; }
  .eyebrow { width: 100%; }
  .hero-title { font-size: 24px; }
  .hero-sub { font-size: 14px; }
  .next { border-radius: 10px; }
  .hero-starts { grid-template-columns: 1fr; gap: 8px; }
}
.start { display: flex; align-items: center; gap: 12px; padding: 14px 14px 14px 16px; background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius); cursor: pointer; transition: border-color 0.15s; }
.start:hover { border-color: var(--accent); }
.start-ic { width: 36px; height: 36px; border-radius: 10px; background: var(--accent-soft); display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.start-body { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.start-title { font-size: 15px; font-weight: 600; }
.start-desc { font-size: 13px; color: var(--muted); }

/* 电脑上对话时：输入框是浮在底部的圆角框，不是贴边的工具栏 */
.chat.wide .main:not(.hero) .composer { border-top: none; background: transparent; padding: 4px 24px 16px; }
.chat.wide .main:not(.hero) .composer-box { border-radius: 20px; padding: 12px 14px 10px 18px; box-shadow: var(--shadow); }
</style>
