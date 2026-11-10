import type { ItineraryDay, Stay } from "../api/types";
import { dayTravel } from "./place";

/**
 * 按天预算：把行程的总预算按"每天计划花费占全程的比例"拆到每一天，让客户在排计划和出行中
 * 都能看到每天大概能花多少、有没有超，避免最后一天才发现花超。
 * 计划花费是每人、人民币的估价（门票餐饮 + 市内交通 + 当晚住宿），只作参考；
 * 预算份额才是和总预算、已记支出同口径（预算币种、整趟）的数字。
 */

const round1 = (n: number) => Math.round(n * 10) / 10;
const round2 = (n: number) => Math.round(n * 100) / 100;

/** 本地日期格式化成 yyyy-MM-dd，不用 toISOString（会按 UTC 偏移一天） */
function ymdLocal(t: number): string {
  const d = new Date(t);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

/** 一段住宿覆盖的晚：入住当晚到离店前一晚的日期列表 */
export function stayNights(st: Stay): string[] {
  const a = new Date(`${st.checkIn}T00:00:00`).getTime();
  const b = new Date(`${st.checkOut}T00:00:00`).getTime();
  const out: string[] = [];
  if (!a || !b || b <= a) return out;
  for (let t = a; t < b; t += 86400000) out.push(ymdLocal(t));
  return out;
}

/**
 * 一天的计划花费（每人，人民币）：安排里的门票餐饮 + 市内交通（地铁公交按每人票价、打车整趟按人数摊）
 * + 当晚住宿（按 2 人一间，把每晚房价摊到每人）。住宿没查到价格时记 0。
 */
export function dayPlannedPerPerson(day: ItineraryDay, stays: Stay[], people: number): number {
  const p = Math.max(people || 1, 1);
  const t = dayTravel(day);
  const rooms = Math.max(1, Math.ceil(p / 2));
  const stay = stays.reduce((s, st) => (stayNights(st).includes(day.date) ? s + ((st.price || 0) * rooms) / p : s), 0);
  return round1(day.items.reduce((s, i) => s + (i.cost || 0), 0) + (t.fare || 0) + (t.taxi || 0) / p + stay);
}

/** 一天的预算拆分结果 */
export interface DayBudget {
  date: string;
  /** 计划花费（每人，人民币），只作参考 */
  planned: number;
  /** 占全程计划花费的比例 0~1 */
  share: number;
  /** 分到的预算份额（预算币种）；没设总预算时为 null */
  budget: number | null;
}

/**
 * 把总预算按每天计划花费的占比拆到每天；全程没有任何计划花费时按天均摊。
 * 份额保留两位小数，差额补给最后一天，保证加起来正好等于总预算。
 */
export function splitBudget(days: ItineraryDay[], stays: Stay[], budget: number | null | undefined, people: number): DayBudget[] {
  const planned = days.map((d) => dayPlannedPerPerson(d, stays, people));
  const total = planned.reduce((s, n) => s + n, 0);
  const n = days.length || 1;
  const share = planned.map((p) => (total > 0 ? p / total : 1 / n));
  let assigned = 0;
  return days.map((d, i) => {
    let b: number | null = null;
    if (budget != null && budget > 0) {
      b = i === days.length - 1 ? round2(budget - assigned) : round2(budget * share[i]);
      assigned += b;
    }
    return { date: d.date, planned: planned[i], share: share[i], budget: b };
  });
}
