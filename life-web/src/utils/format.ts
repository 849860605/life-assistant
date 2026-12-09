import DOMPurify from "dompurify";
import { marked } from "marked";

marked.setOptions({ gfm: true, breaks: true });

// 回答里的链接一律新开窗口，不要把单页应用跳走
DOMPurify.addHook("afterSanitizeAttributes", (node) => {
  if (node.tagName === "A") {
    node.setAttribute("target", "_blank");
    node.setAttribute("rel", "noopener noreferrer");
  }
});

/**
 * 回答里不显示图片、音视频，也不许带 style：网页里藏的指令可能让模型输出一张"图片"，
 * 地址里拼上用户的记忆或日程，浏览器一显示就自动发给别人的服务器，用户什么都不用点。
 */
const SANITIZE = {
  FORBID_TAGS: ["img", "picture", "source", "video", "audio", "track", "svg", "math", "iframe", "form", "input", "style", "link"],
  FORBID_ATTR: ["style", "srcset", "background", "poster"],
};

/** Markdown 转成安全的 HTML：模型回答里可能带网页内容，必须过一遍 DOMPurify。 */
export function renderMarkdown(text: string): string {
  return DOMPurify.sanitize(marked.parse(text || "", { async: false }) as string, SANITIZE);
}

const pad = (n: number) => String(n).padStart(2, "0");

/**
 * 日期和时间一律按北京时间（账号默认时区 Asia/Shanghai，+8，没有夏令时）显示和计算，
 * 不跟着电脑或手机的时区走：行程、日程都是国内的时间，电脑时区设成别处时也不能显示错。
 */
const ZONE_MINUTES = 480;

/** 换成北京时间的"墙上时间"：返回的 Date 用 getUTC* 读出来就是北京时间的年月日时分。 */
function wall(date: Date): Date {
  return new Date(date.getTime() + ZONE_MINUTES * 60000);
}

/** 北京时间的日期 yyyy-MM-dd。 */
export function ymd(date: Date): string {
  const w = wall(date);
  return `${w.getUTCFullYear()}-${pad(w.getUTCMonth() + 1)}-${pad(w.getUTCDate())}`;
}

/** "yyyy-MM-dd" 往后（负数往前）挪几天，只做日期加减，不受时区影响。 */
export function addDays(date: string, days: number): string {
  const [y, m, d] = date.split("-").map(Number);
  const t = new Date(Date.UTC(y, m - 1, d + days));
  return `${t.getUTCFullYear()}-${pad(t.getUTCMonth() + 1)}-${pad(t.getUTCDate())}`;
}

/** 北京时间 HH:mm。 */
export function hm(date: Date): string {
  const w = wall(date);
  return `${pad(w.getUTCHours())}:${pad(w.getUTCMinutes())}`;
}

/** 北京时间的月、日、星期几（0 是周日）。 */
export function mdw(date: Date): { month: number; day: number; week: number } {
  const w = wall(date);
  return { month: w.getUTCMonth() + 1, day: w.getUTCDate(), week: w.getUTCDay() };
}

/** 北京时间的日期和时间拼成 ISO 字符串，例如 2026-11-07T04:00:00+08:00。 */
export function toOffsetIso(dateText: string, timeText: string): string {
  return `${dateText}T${timeText}:00+08:00`;
}

const WEEK = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"];

/** 日程分组标题：今天、明天，其他显示"11月7日 周六"。 */
export function dayLabel(date: Date): string {
  const diff = Math.round((Date.parse(ymd(date)) - Date.parse(ymd(new Date()))) / 86400000);
  const d = mdw(date);
  const base = `${d.month}月${d.day}日 ${WEEK[d.week]}`;
  if (diff === 0) return `今天 · ${base}`;
  if (diff === 1) return `明天 · ${base}`;
  return base;
}

/** 列表里的相对时间：刚刚、5 分钟前、今天 14:30、10月27日。 */
export function relativeTime(iso: string): string {
  const date = new Date(iso);
  const minutes = Math.floor((Date.now() - date.getTime()) / 60000);
  if (minutes < 1) return "刚刚";
  if (minutes < 60) return `${minutes} 分钟前`;
  if (ymd(date) === ymd(new Date())) return `今天 ${hm(date)}`;
  const d = mdw(date);
  return `${d.month}月${d.day}日`;
}

/** 技能 id 对应的中文名，历史会话没有 route 事件时用它显示。 */
export const SKILL_NAMES: Record<string, string> = {
  travel: "出游",
  schedule: "日程",
  food: "美食",
  general: "通用",
};

/** 打开外部链接（点评、预订页、高德地图）：网页里新开标签页；App 里拉起对应的 App 或系统浏览器；小程序里复制链接让用户自己打开。 */
export function openUrl(url?: string | null) {
  // 只开 http(s) 链接；链接可能来自模型输出，javascript: 之类的一律不开
  if (!url || !/^https?:\/\//i.test(url)) return;
  // #ifdef H5
  if (openAmapOnHarmony(url)) return;
  window.open(url, "_blank", "noopener");
  // #endif
  // #ifdef APP-PLUS
  openUrlInApp(url);
  // #endif
  // #ifndef H5 || APP-PLUS
  uni.setClipboardData({ data: url, success: () => uni.showToast({ title: "链接已复制", icon: "none" }) });
  // #endif
}

/**
 * App 里打开链接：高德的路线、地点链接换成 amapuri:// 直接拉起高德 App，拉不起来（没装高德、iOS 上）就退回网页版；
 * 其他链接交给系统浏览器，预订平台的网页自己会提示打开它们的 App。
 */
function openUrlInApp(url: string) {
  const scheme = amapScheme(url);
  if (scheme) {
    plus.runtime.openURL(scheme, () => plus.runtime.openURL(url));
    return;
  }
  plus.runtime.openURL(url);
}

/** 鸿蒙 5（HarmonyOS NEXT）的浏览器：不带 Android 标识，高德的跳转网页认不出来，只给网页版、调不起 App。 */
function isHarmonyNext(): boolean {
  const ua = navigator.userAgent;
  return /OpenHarmony|ArkWeb/i.test(ua) && !/Android/i.test(ua);
}

/** 高德跳转链接里的"经度,纬度,名称"拆开；格式不对时为空。 */
function amapPoint(v: string | undefined): { lng: string; lat: string; name: string } | null {
  if (!v) return null;
  const [lng, lat, ...rest] = v.split(",");
  if (!lng || !lat || Number.isNaN(Number(lng)) || Number.isNaN(Number(lat))) return null;
  return { lng, lat, name: rest.join(",") };
}

/** 拆高德跳转链接的路径和参数。不用 URL 对象：App 的逻辑层没有它。不是高德链接时为空。 */
function parseAmapUrl(url: string): { path: string; q: Record<string, string> } | null {
  const m = /^https?:\/\/uri\.amap\.com(\/[^?#]*)\??([^#]*)/i.exec(url);
  if (!m) return null;
  const q: Record<string, string> = {};
  try {
    for (const kv of m[2].split("&")) {
      if (!kv) continue;
      const i = kv.indexOf("=");
      const k = decodeURIComponent(i < 0 ? kv : kv.slice(0, i));
      q[k] = i < 0 ? "" : decodeURIComponent(kv.slice(i + 1).replace(/\+/g, " "));
    }
  } catch {
    return null;
  }
  return { path: m[1], q };
}

/**
 * 把高德的路线（/navigation）、地点（/marker）网页链接换成 amapuri://route/plan 调起链接（起点不填就是当前位置）。
 * 不是这两种链接时为空。
 */
export function amapScheme(url: string): string | null {
  const u = parseAmapUrl(url);
  if (!u) return null;
  let to: { lng: string; lat: string; name: string } | null = null;
  let from: { lng: string; lat: string; name: string } | null = null;
  if (u.path === "/navigation") {
    to = amapPoint(u.q.to);
    from = amapPoint(u.q.from);
  } else if (u.path === "/marker") {
    to = amapPoint(`${u.q.position || ""},${u.q.name || ""}`);
  }
  if (!to) return null;
  // 高德的出行方式：0 驾车、1 公交地铁、2 步行
  const t = { bus: "1", walk: "2" }[u.q.mode || ""] || "0";
  const params: Record<string, string> = { sourceApplication: "xinglo", dlat: to.lat, dlon: to.lng, dname: to.name, dev: "0", t };
  if (from) {
    params.slat = from.lat;
    params.slon = from.lng;
    params.sname = from.name;
  }
  const query = Object.keys(params)
    .map((k) => `${k}=${encodeURIComponent(params[k])}`)
    .join("&");
  return `amapuri://route/plan?${query}`;
}

/**
 * 鸿蒙 5 上用 amapuri:// 直接调起高德鸿蒙版；2 秒内页面没切走、也没弹"是否打开"，说明没装高德或调不起来，退回高德网页版。
 * 不是鸿蒙、或不是能转换的链接时返回 false。
 */
function openAmapOnHarmony(url: string): boolean {
  if (!isHarmonyNext()) return false;
  const scheme = amapScheme(url);
  if (!scheme) return false;
  let left = false;
  const away = () => (left = true);
  window.addEventListener("blur", away, { once: true });
  document.addEventListener("visibilitychange", away, { once: true });
  window.location.href = scheme;
  setTimeout(() => {
    window.removeEventListener("blur", away);
    document.removeEventListener("visibilitychange", away);
    if (!left && !document.hidden) window.location.href = url;
  }, 2000);
  return true;
}

/** "2026-03-10" 显示成"3/10"。 */
export function shortDate(date?: string | null): string {
  if (!date || date.length < 10) return date || "";
  return `${Number(date.slice(5, 7))}/${Number(date.slice(8, 10))}`;
}

/** "2026-03-10" 显示成"周二"。 */
export function weekday(date?: string | null): string {
  if (!date) return "";
  const d = new Date(`${date}T00:00:00`);
  return Number.isNaN(d.getTime()) ? "" : "周" + "日一二三四五六"[d.getDay()];
}

/** 卡片上的查询时间：今天的只显示"10:32"，更早的显示"10/29 10:32"。旧数据是"HH:mm"字符串，原样返回。 */
/** 查询时间写成"刚刚""12 分钟前""3 小时前"，超过一天写日期时间。 */
export function ago(value?: string | null): string {
  if (!value) return "";
  const t = new Date(value).getTime();
  if (Number.isNaN(t)) return value;
  const min = Math.floor((Date.now() - t) / 60000);
  if (min < 1) return "刚刚";
  if (min < 60) return `${min} 分钟前`;
  if (min < 24 * 60) return `${Math.floor(min / 60)} 小时前`;
  return queriedAt(value);
}

export function queriedAt(value?: string | null): string {
  if (!value) return "";
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return value;
  const sameDay = ymd(d) === ymd(new Date());
  const w = mdw(d);
  return (sameDay ? "" : `${w.month}/${w.day} `) + hm(d);
}

/** 能标记"去过了 / 吃过了"的安排：景点和吃饭 */
export function doneable(type: string) {
  return type === "SPOT" || type === "FOOD";
}

/** 这次行程里"已去 / 已吃"的文字：done 为 false 时是按钮上的"标记…"（和规划时的"以前去过，换一个"区分开） */
export function doneText(type: string, done: boolean) {
  const word = type === "FOOD" ? "已吃" : "已去";
  return done ? word : "标记" + word;
}

/** Markdown 转纯文本（复制回答用）：去掉加粗、标题井号、引用号、行内代码和代码围栏，链接写成"文字 网址"，列表统一成"- "。 */
export function markdownToPlain(md: string): string {
  return md
    .replace(/```[a-zA-Z]*\n?/g, "")
    .replace(/!\[([^\]]*)\]\([^)]*\)/g, "$1")
    .replace(/\[([^\]]+)\]\(([^)]+)\)/g, "$1 $2")
    .replace(/(\*\*|__)(.+?)\1/g, "$2")
    .replace(/^#{1,6}\s+/gm, "")
    .replace(/^>\s?/gm, "")
    .replace(/^(\s*)[*+]\s+/gm, "$1- ")
    .replace(/`([^`]+)`/g, "$1")
    .replace(/\n{3,}/g, "\n\n")
    .trim();
}
