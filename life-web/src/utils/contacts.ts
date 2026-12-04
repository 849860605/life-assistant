import { reactive } from "vue";
import { api } from "../api";

// 按高德 id 记住查过的电话：查过没电话的记成空数组，同一页面里来回切换天数不重复查
const tels = reactive<Record<string, string[]>>({});

/** 这个地点的电话（高德给的，可能有几个），没查过或没有电话返回空数组。 */
export function telsOf(poiId?: string | null): string[] {
  return (poiId && tels[poiId]) || [];
}

/** 查这些地点的电话（行程里每项都存了高德 id），查过的跳过；查失败就当没电话，不打扰用户。 */
export async function loadContacts(ids: (string | null | undefined)[]) {
  const want = [...new Set(ids.filter((id): id is string => !!id && !(id in tels)))];
  if (!want.length) return;
  want.forEach((id) => (tels[id] = []));
  try {
    const found = await api.placeContacts(want);
    Object.entries(found).forEach(([id, list]) => (tels[id] = list));
  } catch {
    // 没电话就不显示电话按钮
  }
}

/** 高德地点自带的电话字段（多个号码用分号隔开）拆成列表。 */
export function splitTels(tel?: string | null): string[] {
  return [...new Set((tel || "").split(/[;；,，、]+/).map((t) => t.trim()).filter((t) => /^[0-9+\-()（）转 ]{5,}$/.test(t)))];
}

/** 打电话：一个号码直接拨，几个号码先让用户选。 */
export function call(numbers: string[]) {
  const dial = (n: string) => uni.makePhoneCall({ phoneNumber: n.replace(/[^0-9+]/g, "") });
  if (numbers.length === 1) return dial(numbers[0]);
  if (numbers.length > 1) uni.showActionSheet({ itemList: numbers, success: (r) => dial(numbers[r.tapIndex]) });
}

/** 一个预订渠道：显示的名字（带价格）和链接。 */
export interface Channel {
  label: string;
  url: string;
}

/** 选一个渠道打开：只有一个直接打开，几个先让用户选。 */
export function pickChannel(channels: Channel[], open: (url: string) => void) {
  if (channels.length === 1) return open(channels[0].url);
  if (channels.length > 1) uni.showActionSheet({ itemList: channels.map((c) => c.label), success: (r) => open(channels[r.tapIndex].url) });
}
