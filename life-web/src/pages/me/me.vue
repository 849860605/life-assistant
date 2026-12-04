<template>
  <Shell active="me">
  <view class="page-wrap me-page">
    <view v-if="user" class="account">
      <UserAvatar :size="52" />
      <view class="account-body">
        <view class="name">{{ user.nickname || user.username }}</view>
        <view class="muted small">{{ user.username }}<text v-if="user.email"> · {{ user.email }}</text> · 时区 {{ user.timezone }}</view>
      </view>
      <button class="btn ghost small" @click="logout">退出登录</button>
    </view>

    <!-- 积分：可用多少、今天赠送、购买入口，放在第一屏 -->
    <view class="card member-card">
      <view class="mc-top">
        <view>
          <view class="muted small">可用积分</view>
          <view class="mc-title">{{ creditTotal ?? "—" }}<text class="muted small"> 积分</text></view>
          <view class="muted small">{{ cv ? `今天赠送剩 ${cv.dailyLeft} / ${cv.daily}${cv.member && cv.memberExpiresAt ? ` · 会员 ${memberDate} 前不扣积分` : ""}` : "加载中…" }}</view>
        </view>
        <button class="btn mc-btn" @click="go('/pages/member/member')">购买积分</button>
      </view>
      <text class="link small" @click="go('/pages/member/member')">价格和积分明细 ›</text>
    </view>

    <view class="card links">
      <view class="link-row" @click="goSchedule"><text>我的日程和提醒</text><text class="muted">›</text></view>
      <view class="link-row" @click="go('/pages/chat/chat')"><text>对话记录</text><text class="muted">›</text></view>
      <view class="link-row" @click="go('/pages/fav/fav')"><text>我的收藏</text><text class="muted">›</text></view>
      <view class="link-row" @click="go('/pages/search/watch')"><text>机票盯价</text><text class="muted">每小时推一条价格汇总 ›</text></view>
      <view class="link-row" @click="mail.open = !mail.open">
        <text>{{ user?.email ? "邮箱" : "绑定邮箱" }}</text>
        <text class="muted">{{ mail.open ? "收起" : user?.email ? `${user.email} · 换绑 ›` : "绑了能用邮箱登录、找回密码 ›" }}</text>
      </view>
      <view class="link-row" @click="pw.open = !pw.open"><text>修改密码</text><text class="muted">{{ pw.open ? "收起" : "›" }}</text></view>
    </view>

    <!-- 绑定邮箱：收验证码确认是自己的邮箱，绑好后能用邮箱登录和找回密码 -->
    <view v-if="mail.open" class="card stack">
      <input id="bind-email" v-model="mail.email" class="input" placeholder="邮箱" />
      <view class="row">
        <input id="bind-code" v-model="mail.code" class="input grow" type="number" maxlength="6" placeholder="6 位验证码" />
        <button class="btn ghost small" :disabled="!canSendMail" @click="sendBindCode">{{ mail.sending ? "发送中…" : mail.countdown ? `${mail.countdown} 秒后重发` : "获取验证码" }}</button>
      </view>
      <view v-if="mail.hint" class="muted small">{{ mail.hint }}</view>
      <view class="row">
        <button class="btn small" :disabled="!canBind" @click="bindEmail">{{ mail.saving ? "绑定中…" : "绑定" }}</button>
        <button class="btn ghost small" @click="closeMail">取消</button>
      </view>
    </view>

    <!-- 修改密码：要原密码，改完其他设备上的登录会退出 -->
    <view v-if="pw.open" class="card stack">
      <input id="pw-old" v-model="pw.old" class="input" password placeholder="原密码" />
      <input id="pw-new" v-model="pw.next" class="input" password placeholder="新密码：8 到 64 位，同时有字母和数字" />
      <input id="pw-again" v-model="pw.again" class="input" password placeholder="再输一遍新密码" />
      <view v-if="pwProblem" class="muted small">{{ pwProblem }}</view>
      <view class="row">
        <button class="btn small" :disabled="!!pwProblem || !pw.old || !pw.next || pw.saving" @click="changePassword">{{ pw.saving ? "保存中…" : "改密码" }}</button>
        <button class="btn ghost small" @click="closePassword">取消</button>
      </view>
    </view>

    <!-- 常用地址：默认地址同步成家庭地址，首页今日安排按它算几点出发 -->
    <view class="section-title">外观</view>
    <view class="card theme-card"><ThemePicker /></view>

    <view class="section-title">常用地址</view>
    <AddressList />

    <!-- 记忆 -->
    <view class="section-title">助手记住的事</view>
    <view class="card">
      <view v-if="!memories.length" class="muted small">还没有记忆。对话里说"记住：我不吃辣"，或者在下面添加。</view>
      <view v-for="m in memories" :key="m.id" class="memory">
        <text class="chip">{{ CATEGORY[m.category] }}</text>
        <view class="memory-body">
          <view>{{ m.content }}</view>
          <view class="muted small">
            {{ m.source === "USER_STATED" ? "你说的" : m.source === "AI_INFERRED" ? "助手推断" : "手动添加" }}
            <text v-if="m.sensitive"> · 加密保存，不发给模型</text>
          </view>
        </view>
        <text class="del" @click="removeMemory(m)">删除</text>
      </view>
      <view class="add-memory">
        <picker :range="categoryLabels" :value="memoryForm.categoryIndex"
                @change="memoryForm.categoryIndex = Number($event.detail.value)">
          <view class="input picker">{{ categoryLabels[memoryForm.categoryIndex] }}</view>
        </picker>
        <input id="memory-content" v-model="memoryForm.content" class="input grow" placeholder="比如：海鲜过敏" />
        <button class="btn small" :disabled="!memoryForm.content.trim()" @click="addMemory">添加</button>
      </view>
    </view>

    <!-- Bark 推送 -->
    <view class="section-title">iPhone 推送（Bark）</view>
    <view class="card stack">
      <view class="muted small">在 iPhone 上装 Bark，把 App 首页链接里的那段 Key 填到这里，日程提醒就会推到手机上。</view>
      <view class="row">
        <input id="bark-key" v-model="barkKey" class="input grow" placeholder="Bark 设备 Key" />
        <button class="btn small" :disabled="!barkKey.trim()" @click="saveBark">保存</button>
      </view>
      <button class="btn ghost small self-start" @click="testPush">发一条测试推送</button>
    </view>

    <!-- 每日简报 -->
    <view class="section-title">每日简报</view>
    <view class="card stack">
      <view class="muted small">每天早上推一条：天气、今天的日程、快出发的行程（倒计时、目的地天气、还没订的机票酒店）。内容直接来自数据，不是 AI 写的。</view>
      <view class="row between">
        <text>每天推送</text>
        <switch :checked="brief.enabled" color="#2563EB" @change="toggleBrief" />
      </view>
      <view class="row between">
        <text>推送时间</text>
        <picker mode="time" :value="brief.sendTime" @change="brief.sendTime = $event.detail.value; saveBrief()">
          <view class="input picker">{{ brief.sendTime }}</view>
        </picker>
      </view>
      <view class="row">
        <input id="brief-city" v-model="brief.city" class="input grow" :placeholder="brief.suggestedCity ? `看天气的城市（不填用 ${brief.suggestedCity}）` : '看天气的城市，比如：深圳'" />
        <button class="btn small" @click="saveBrief">保存</button>
      </view>
      <view v-if="!brief.hasChannel" class="small warn-t">还没填 Bark Key，填好上面的推送才能收到</view>
      <view v-if="todayBrief" class="brief">
        <view class="b-title">{{ todayBrief.title }}</view>
        <view v-for="s in todayBrief.sections" :key="s.key" class="b-sec" @click="s.url && go(s.url)">
          <view class="b-head">{{ s.title }}</view>
          <view v-for="l in s.lines" :key="l" class="b-line">{{ l }}</view>
        </view>
        <view v-if="!todayBrief.sections.length" class="muted small">今天没有日程和行程</view>
      </view>
      <button class="btn ghost small self-start" :disabled="!brief.hasChannel || pushing" @click="pushBrief">{{ pushing ? "推送中…" : "现在推一条试试" }}</button>
    </view>

    <!-- 出门提醒、前一晚推明天 -->
    <view class="section-title">出门提醒</view>
    <view class="card stack">
      <view class="muted small">按"今天"页算好的出门时间推到手机：几点出门、路上多久、打车多少钱。路上变堵或者前一件事改晚了，会再推一次。</view>
      <view class="row between">
        <text>快出门时提醒我</text>
        <switch :checked="dayRem.leaveEnabled" color="#2563EB" @change="toggleDayRem('leaveEnabled', $event)" />
      </view>
      <view class="row between">
        <text>提前多久</text>
        <picker :range="LEAD_TEXT" :value="LEADS.indexOf(dayRem.leaveLead)" @change="dayRem.leaveLead = LEADS[$event.detail.value]; saveDayRem()">
          <view class="input picker">{{ LEAD_TEXT[LEADS.indexOf(dayRem.leaveLead)] }}</view>
        </picker>
      </view>
      <view class="row between">
        <text>前一晚推明天的安排</text>
        <switch :checked="dayRem.eveningEnabled" color="#2563EB" @change="toggleDayRem('eveningEnabled', $event)" />
      </view>
      <view class="row between">
        <text>推送时间</text>
        <picker mode="time" :value="dayRem.eveningTime" @change="dayRem.eveningTime = $event.detail.value; saveDayRem()">
          <view class="input picker">{{ dayRem.eveningTime }}</view>
        </picker>
      </view>
      <view class="muted small">明天没有安排就不推。</view>
      <view v-if="!dayRem.hasChannel" class="small warn-t">还没填 Bark Key，填好上面的推送才能收到</view>
      <button class="btn ghost small self-start" :disabled="!dayRem.hasChannel || pushingTomorrow" @click="pushTomorrow">{{ pushingTomorrow ? "推送中…" : "现在推一条明天的试试" }}</button>
    </view>

    <!-- 日历订阅 -->
    <view class="section-title">日历订阅</view>
    <view class="card stack">
      <view class="muted small">
        iPhone：设置 → 日历 → 账户 → 添加账户 → 其他 → 添加已订阅的日历，填下面的地址。地址要用部署后的公网域名。
      </view>
      <view v-if="feedUrl" class="feed">
        <text class="feed-url">{{ feedUrl }}</text>
        <button class="btn small" @click="copy(feedUrl)">复制</button>
        <view class="muted small">这个地址只显示这一次，关掉页面就看不到了。</view>
      </view>
      <button class="btn ghost small self-start" @click="createFeed">生成订阅地址</button>
      <view v-for="t in tokens" :key="t.id" class="token">
        <text>{{ t.name }}</text>
        <text class="muted small mono">{{ t.prefix }}…</text>
        <text class="del" @click="revoke(t)">吊销</text>
      </view>
    </view>

    <!-- 协议、联系方式和注销账号 -->
    <view class="card links">
      <view class="link-row" @click="go('/pages/legal/legal?doc=terms')"><text>用户协议</text><text class="muted">›</text></view>
      <view class="link-row" @click="go('/pages/legal/legal?doc=privacy')"><text>隐私政策</text><text class="muted">›</text></view>
      <view v-if="contactEmail" class="link-row" @click="copy(contactEmail)"><text>联系我们</text><text class="muted">{{ contactEmail }} · 复制</text></view>
      <view class="link-row" @click="del.open = !del.open"><text class="danger-text">注销账号</text><text class="muted">{{ del.open ? "收起" : "›" }}</text></view>
    </view>
    <!-- 注销账号：说清楚删什么、积分作废，输密码再二次确认 -->
    <view v-if="del.open" class="card stack">
      <view class="small del-note">
        注销后会<text class="strong">立即删除</text>你的全部对话、长期记忆、行程、日程和提醒、收藏、上传的文件和常用地址，所有设备上的登录随即失效，<text class="strong">无法恢复</text>。
        账号里剩余的积分一并作废，买的积分要退款，请在注销前联系我们<text v-if="contactEmail">（{{ contactEmail }}）</text>。付款订单和积分记录按法律保留 3 年，但不再关联你的身份。
      </view>
      <input id="del-password" v-model="del.password" class="input" password placeholder="输入当前密码确认" />
      <view class="row">
        <button class="btn small danger" :disabled="!del.password || del.saving" @click="deleteAccount">{{ del.saving ? "注销中…" : "注销账号" }}</button>
        <button class="btn ghost small" @click="closeDelete">取消</button>
      </view>
    </view>
    <IcpFooter />
  </view>
  </Shell>
</template>

<script setup lang="ts">
import IcpFooter from "../../components/IcpFooter.vue";
import Shell from "../../components/Shell.vue";
import AddressList from "../../components/AddressList.vue";
import { computed, reactive, ref } from "vue";
import { onShow } from "@dcloudio/uni-app";
import { useWide } from "../../utils/screen";
import { api } from "../../api";
import { showError, toLogin } from "../../api/http";
import ThemePicker from "../../components/ThemePicker.vue";
import UserAvatar from "../../components/UserAvatar.vue";
import { looksLikeEmail, passwordProblem } from "../../utils/password";
import type { Brief, BriefSettings, DayReminderSettings, MemoryCategory, MemoryItem, TokenView, UserView } from "../../api/types";
import { creditTotal, credits, refreshCredits } from "../../utils/credits";
import { clearMediaTicket } from "../../utils/media";

const CATEGORY: Record<MemoryCategory, string> = {
  PROFILE: "基本信息",
  PREFERENCE: "偏好",
  RELATION: "家人朋友",
  HEALTH: "健康",
  FINANCE: "财务",
};
const categories = Object.keys(CATEGORY) as MemoryCategory[];
const categoryLabels = categories.map((c) => CATEGORY[c]);

const user = ref<UserView | null>(null);
/** 积分，第一屏显示；老会员到期前不扣积分 */
const cv = computed(() => credits.data?.view || null);
const memberDate = computed(() => {
  const d = cv.value?.memberExpiresAt ? new Date(cv.value.memberExpiresAt) : null;
  return d ? `${d.getFullYear()} 年 ${d.getMonth() + 1} 月 ${d.getDate()} 日` : "";
});

/** 修改密码表单 */
const pw = reactive({ open: false, old: "", next: "", again: "", saving: false });

/** 新密码哪里不合规（和后端规则一致），没填时为空 */
const pwProblem = computed(() => {
  if (!pw.next) return "";
  const p = passwordProblem(pw.next);
  if (p) return "新" + p;
  if (pw.again && pw.again !== pw.next) return "两次输入的新密码不一样";
  if (!pw.again) return "再输一遍新密码";
  return "";
});

/** 绑定邮箱表单：倒计时秒数、发送中、发到哪了 */
const mail = reactive({ open: false, email: "", code: "", sending: false, saving: false, countdown: 0, hint: "" });
let mailTimer: ReturnType<typeof setInterval> | null = null;
const canSendMail = computed(() => !mail.sending && mail.countdown === 0 && looksLikeEmail(mail.email));
const canBind = computed(() => !mail.saving && looksLikeEmail(mail.email) && /^\d{6}$/.test(mail.code.trim()));

function closeMail() {
  Object.assign(mail, { open: false, email: "", code: "", hint: "" });
}

/** 给要绑定的邮箱发验证码，成功后倒计时 */
async function sendBindCode() {
  if (!canSendMail.value) return;
  mail.sending = true;
  try {
    const r = await api.sendEmailCode(mail.email.trim(), "BIND");
    mail.hint = `验证码已发到 ${mail.email.trim()}，10 分钟内有效；没收到的话看看垃圾邮件`;
    mail.countdown = r.cooldown || 60;
    if (mailTimer) clearInterval(mailTimer);
    mailTimer = setInterval(() => {
      mail.countdown -= 1;
      if (mail.countdown <= 0 && mailTimer) {
        clearInterval(mailTimer);
        mailTimer = null;
      }
    }, 1000);
  } catch (e) {
    showError(e);
  } finally {
    mail.sending = false;
  }
}

/** 用验证码绑定邮箱，绑好后账号卡片上显示新邮箱 */
async function bindEmail() {
  if (!canBind.value) return;
  mail.saving = true;
  try {
    user.value = await api.bindEmail(mail.email.trim(), mail.code.trim());
    closeMail();
    uni.showToast({ title: "邮箱绑好了，以后可以用邮箱登录", icon: "none", duration: 2500 });
  } catch (e) {
    showError(e);
  } finally {
    mail.saving = false;
  }
}

function closePassword() {
  Object.assign(pw, { open: false, old: "", next: "", again: "" });
}

async function changePassword() {
  if (pwProblem.value || !pw.old || !pw.next) return;
  pw.saving = true;
  try {
    await api.changePassword(pw.old, pw.next);
    // 改密码后之前的下载票据作废，下次用到时重新领
    clearMediaTicket();
    closePassword();
    uni.showToast({ title: "密码已改好，其他设备上的登录已退出", icon: "none", duration: 2500 });
  } catch (e) {
    showError(e);
  } finally {
    pw.saving = false;
  }
}
const memories = ref<MemoryItem[]>([]);
const tokens = ref<TokenView[]>([]);
const barkKey = ref("");
const feedUrl = ref("");
const memoryForm = reactive({ categoryIndex: 1, content: "" });
const brief = reactive<BriefSettings>({ enabled: true, sendTime: "07:30", city: "", hasChannel: false });
const todayBrief = ref<Brief | null>(null);
const pushing = ref(false);
const wide = useWide();
const LEADS = [0, 5, 10, 15, 20, 30];
const LEAD_TEXT = LEADS.map((m) => (m ? `出门前 ${m} 分钟` : "到出门时间再推"));
const dayRem = reactive<DayReminderSettings>({ leaveEnabled: true, leaveLead: 10, eveningEnabled: true, eveningTime: "21:00", hasChannel: false });
const pushingTomorrow = ref(false);

/** 读出门提醒设置；出错不影响页面其他部分 */
async function loadDayRem() {
  try {
    Object.assign(dayRem, await api.dayReminders());
  } catch (e) {
    showError(e);
  }
}

function toggleDayRem(key: "leaveEnabled" | "eveningEnabled", e: any) {
  dayRem[key] = e.detail.value;
  saveDayRem();
}

async function saveDayRem() {
  try {
    const { hasChannel, ...s } = dayRem;
    Object.assign(dayRem, await api.saveDayReminders(s));
    uni.showToast({ title: "已保存", icon: "success" });
  } catch (e) {
    showError(e);
  }
}

async function pushTomorrow() {
  pushingTomorrow.value = true;
  try {
    await api.pushTomorrow();
    uni.showToast({ title: "已推送，看看手机", icon: "none" });
  } catch (e) {
    showError(e);
  } finally {
    pushingTomorrow.value = false;
  }
}

/** 读简报设置和今天的内容；简报出错不影响页面其他部分 */
async function loadBrief() {
  try {
    const [s, b] = await Promise.all([api.briefSettings(), api.brief()]);
    Object.assign(brief, s, { city: s.city || "" });
    todayBrief.value = b;
  } catch (e) {
    showError(e);
  }
}

function toggleBrief(e: any) {
  brief.enabled = e.detail.value;
  saveBrief();
}

async function saveBrief() {
  try {
    const s = await api.saveBriefSettings({ enabled: brief.enabled, sendTime: brief.sendTime, city: brief.city?.trim() || null });
    Object.assign(brief, s, { city: s.city || "" });
    todayBrief.value = await api.brief();
    uni.showToast({ title: "已保存", icon: "success" });
  } catch (e) {
    showError(e);
  }
}

async function pushBrief() {
  pushing.value = true;
  try {
    todayBrief.value = await api.pushBrief();
    uni.showToast({ title: "已推送，看看手机", icon: "none" });
  } catch (e) {
    showError(e);
  } finally {
    pushing.value = false;
  }
}

onShow(async () => {
  try {
    const [me, mems, toks] = await Promise.all([api.me(), api.memories(), api.tokens()]);
    user.value = me;
    memories.value = mems;
    tokens.value = toks.filter((t) => t.scope === "CALENDAR_FEED");
  } catch (e) {
    showError(e);
  }
  loadBrief();
  loadDayRem();
  refreshCredits();
});

/** 日程页现在是底部标签页：手机用 switchTab，电脑上整页切换 */
function goSchedule() {
  if (wide.value) uni.reLaunch({ url: "/pages/schedule/schedule" });
  else uni.switchTab({ url: "/pages/schedule/schedule" });
}

/** 手动添加一条记忆；键用时间戳生成，同类同键才会覆盖，所以不会冲掉别的记忆。 */
async function addMemory() {
  try {
    await api.saveMemory({
      category: categories[memoryForm.categoryIndex],
      key: `manual_${Date.now()}`,
      content: memoryForm.content.trim(),
    });
    memoryForm.content = "";
    memories.value = await api.memories();
  } catch (e) {
    showError(e);
  }
}

function removeMemory(m: MemoryItem) {
  confirm("删除记忆", `删除"${m.content}"？`, async () => {
    await api.deleteMemory(m.id);
    memories.value = await api.memories();
  });
}

async function saveBark() {
  try {
    await api.configureBark(barkKey.value.trim());
    uni.showToast({ title: "已保存", icon: "success" });
    brief.hasChannel = true;
    dayRem.hasChannel = true;
  } catch (e) {
    showError(e);
  }
}

async function testPush() {
  try {
    await api.testNotify();
    uni.showToast({ title: "已发送，看看手机", icon: "none" });
  } catch (e) {
    showError(e);
  }
}

/** 生成日历订阅用的个人令牌，地址只在这次显示。 */
async function createFeed() {
  try {
    const token = await api.createToken("iPhone 日历", "CALENDAR_FEED");
    feedUrl.value = `${location.origin}/api/v1/calendar/feed/${token.plainKey}.ics`;
    tokens.value = (await api.tokens()).filter((t) => t.scope === "CALENDAR_FEED");
  } catch (e) {
    showError(e);
  }
}

/** 吊销日历订阅地址。 */
function revoke(t: TokenView) {
  confirm("吊销订阅地址", "吊销后用这个地址订阅的日历会停止同步。", async () => {
    await api.revokeToken(t.id);
    tokens.value = tokens.value.filter((x) => x.id !== t.id);
  });
}

function copy(text: string) {
  uni.setClipboardData({ data: text });
}

/** 联系邮箱（协议里写的那个），没配时不显示 */
const contactEmail = ref<string | null>(null);
api.contact().then((c) => (contactEmail.value = c.email)).catch(() => {});

/** 注销账号表单 */
const del = reactive({ open: false, password: "", saving: false });

function closeDelete() {
  Object.assign(del, { open: false, password: "" });
}

/** 二次确认后注销，成功后回登录页 */
function deleteAccount() {
  if (!del.password) return;
  confirm("确定注销账号？", "对话、记忆、行程等全部数据会立即删除，剩余积分作废，无法恢复。", async () => {
    del.saving = true;
    try {
      await api.deleteAccount(del.password);
      clearMediaTicket();
      uni.showToast({ title: "账号已注销", icon: "none", duration: 2500 });
      setTimeout(toLogin, 1200);
    } finally {
      del.saving = false;
    }
  });
}

async function logout() {
  try {
    await api.logout();
  } finally {
    toLogin();
  }
}

/** 二次确认后执行，出错弹提示。 */
function confirm(title: string, content: string, action: () => Promise<void>) {
  uni.showModal({
    title,
    content,
    confirmText: "确定",
    confirmColor: "#B4442F",
    success: async (res) => {
      if (!res.confirm) return;
      try {
        await action();
      } catch (e) {
        showError(e);
      }
    },
  });
}

/** 打开日程、对话等二级页面。 */
/** 对话页是底部标签页，只能用 reLaunch 打开；其他页面正常压栈 */
function go(url: string) {
  if (url.startsWith("/pages/chat/chat")) uni.reLaunch({ url });
  else uni.navigateTo({ url });
}
</script>

<style scoped>
.theme-card { padding: 8px 8px 8px 4px; }
.me-page { max-width: 760px; }
.account { display: flex; align-items: center; gap: 14px; padding: 4px 0; }
.account .btn { margin: 0; }
.account-body { flex: 1; min-width: 0; }
.name { font-size: 22px; font-weight: 700; }
.member-card { display: flex; flex-direction: column; gap: 12px; padding: 18px 20px; }
.mc-top { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.mc-title { font-size: 17px; font-weight: 600; }
.mc-btn { margin: 0; height: 40px; }
.mc-usage { display: flex; flex-direction: column; gap: 6px; }
.mc-usage-text { display: flex; justify-content: space-between; font-size: 14px; }
.bar { height: 6px; border-radius: 3px; background: var(--surface-2); overflow: hidden; }
.bar-in { height: 100%; background: var(--accent); border-radius: 3px; }
.bar-in.full { background: var(--warn); }
.small { font-size: 13px; }
.mono { font-family: var(--mono); }
.memory {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 10px 0;
  border-bottom: 1px solid var(--line);
}
.memory .chip { margin-top: 2px; }
.memory-body { flex: 1; min-width: 0; word-break: break-word; }
.add-memory { display: flex; flex-wrap: wrap; gap: 8px; padding-top: 12px; align-items: center; }
.add-memory .btn { margin: 0; }
.picker { display: flex; align-items: center; min-width: 96px; }
.grow { flex: 1; min-width: 140px; }
.stack { display: flex; flex-direction: column; gap: 10px; }
.stack .btn { margin: 0; }
.self-start { align-self: flex-start; }
.row { display: flex; gap: 8px; align-items: center; }
.row .btn { margin: 0; }
.between { justify-content: space-between; }
.warn-t { color: var(--price); }
.brief { background: var(--surface-2); border-radius: 10px; padding: 12px; display: flex; flex-direction: column; gap: 10px; }
.b-title { font-weight: 600; font-size: 14px; }
.b-sec { cursor: pointer; }
.b-head { font-size: 12px; color: var(--muted); margin-bottom: 2px; }
.b-line { font-size: 13px; line-height: 1.6; color: var(--ink); }
.feed { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; background: var(--surface-2); padding: 10px; border-radius: 8px; }
.feed .btn { margin: 0; }
.feed-url { flex: 1; min-width: 0; font-family: var(--mono); font-size: 12px; word-break: break-all; }
.token { display: flex; align-items: center; gap: 10px; font-size: 14px; }
.del { margin-left: auto; font-size: 13px; color: var(--muted); cursor: pointer; flex-shrink: 0; }
.danger-text { color: var(--danger); }
.del-note { line-height: 1.7; color: var(--ink); }
.strong { font-weight: 700; }
.del:hover { color: var(--danger); }
.links { padding: 0 16px; margin-top: 12px; }
.addr-label { font-weight: 700; }
.link-row { display: flex; justify-content: space-between; padding: 13px 0; border-bottom: 1px solid var(--line); cursor: pointer; }
.link-row:last-child { border-bottom: none; }
@media (min-width: 1024px) {
  .page, .container { max-width: 1180px; padding: 24px 28px; }
  .list { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
}
</style>
