import { request, upload } from "./http";
import { solveChallenge } from "../utils/pow";
import { sealPassword, type LoginKey } from "../utils/rsa";
import type {
  Brief,
  TodayAgenda,
  BriefSettings,
  DayReminderSettings,
  FlightWatch, FlightWatchPrice,
  UploadView,
  BookingState, ChangeReason, ChatMessage, Conversation, DayPreview, FlightPick, FlightPreview, FlightRules, FlightSearch, FoodResult, DayTickets, HotelComparison, HotelSearchResult, SpotDetail, SpotRules, TicketProduct, TuniuTicket, TicketSpot, TuniuCabin, StayPick, StayPreview, Meal, MealPreview, MemoryCategory, MemoryItem, OptimizeGoal, Place, PlacePick,
  ScheduleEvent, TokenView, PayOrder, PayQuery, MembershipView, MembershipLog,
  TripDetail, TripVersion, Trip, UserView, EmailCodePurpose, TransportOption, TransportOptions, TransportPreview,
  WeatherBoard, WeatherToday, TripForecast, SwapPreview, TripBooking, TripExpense, BookingInput, ExpenseInput, Favorite, UserAddress, FlightStatusResult, FlightStatusInfo, CreditView, CreditEntry, SharedTrip } from "./types";

/** 拼查询串，跳过空值。 */
function qs(params: Record<string, string | number | boolean | null | undefined>): string {
  const parts = Object.entries(params)
    .filter(([, v]) => v !== null && v !== undefined && v !== "")
    .map(([k, v]) => `${k}=${encodeURIComponent(String(v))}`);
  return parts.length ? "?" + parts.join("&") : "";
}

/** 提交密码前领一次公钥和服务器时间，返回把密码加密的函数（请求里不出现明文密码，见 utils/rsa）。 */
async function sealer(): Promise<(password: string) => string> {
  const key = await request<LoginKey>("GET", "/api/v1/auth/login-key");
  return (password) => sealPassword(password, key);
}

/** 所有后端接口，路径和后端 /api/v1 一一对应。 */
export const api = {
  /** 改自己的密码；改完其他设备上的登录会下线 */
  changePassword: async (oldPassword: string, newPassword: string) => {
    const seal = await sealer();
    return request<void>("POST", "/api/v1/auth/password", { oldPassword: seal(oldPassword), newPassword: seal(newPassword) });
  },
  /** 注册是否开放、能不能发邮件 */
  registerOptions: () => request<{ open: boolean; mailReady: boolean }>("GET", "/api/v1/auth/register-options"),
  /**
   * 给邮箱发 6 位验证码（10 分钟有效），cooldown 秒后才能再要。
   * 先领一道真人检查的题、在浏览器里算出答案（一般一两秒，按钮这时显示"发送中…"），再一起交上去
   */
  sendEmailCode: async (email: string, purpose: EmailCodePurpose) => {
    const challenge = await request<{ token: string; difficulty: number }>("GET", "/api/v1/auth/challenge");
    const nonce = await solveChallenge(challenge.token, challenge.difficulty);
    return request<{ cooldown: number }>("POST", "/api/v1/auth/email-code", { email, purpose, challenge: challenge.token, nonce });
  },
  /** 邮箱注册，成功直接登录 */
  register: async (email: string, code: string, password: string, nickname: string) => {
    const seal = await sealer();
    return request<{ token: string; user: UserView }>("POST", "/api/v1/auth/register", { email, code, password: seal(password), nickname, device: "web" });
  },
  /** 邮箱验证码重置密码，成功后所有设备的登录下线 */
  resetPassword: async (email: string, code: string, newPassword: string) => {
    const seal = await sealer();
    return request<void>("POST", "/api/v1/auth/password/reset", { email, code, newPassword: seal(newPassword) });
  },
  /** 注销自己的账号（要当前密码）：内容全部删除，所有设备下线 */
  deleteAccount: async (password: string) => {
    const seal = await sealer();
    return request<void>("POST", "/api/v1/auth/account/delete", { password: seal(password) });
  },
  /** 用户协议、隐私政策里的联系邮箱（不用登录），没配时为空 */
  contact: () => request<{ email: string | null }>("GET", "/api/v1/legal/contact"),
  /** 已登录用户绑定邮箱 */
  bindEmail: (email: string, code: string) => request<UserView>("POST", "/api/v1/auth/email/bind", { email, code }),
  /** 登录：密码加密后提交；输错几次以后要带上图形验证码（没带时报 428，见 captcha） */
  login: async (username: string, password: string, captcha?: { id: string; code: string }) => {
    const seal = await sealer();
    return request<{ token: string; user: UserView }>("POST", "/api/v1/auth/login",
      { username, password: seal(password), device: "web", captchaId: captcha?.id, captchaCode: captcha?.code });
  },
  /** 领一张登录用的图形验证码，image 是 data:image/png 地址 */
  captcha: () => request<{ id: string; image: string }>("GET", "/api/v1/auth/captcha"),
  logout: () => request<void>("POST", "/api/v1/auth/logout"),
  me: () => request<UserView>("GET", "/api/v1/auth/me"),

  conversations: (q?: string) => request<Conversation[]>("GET", "/api/v1/conversations" + qs({ limit: 50, q: q || undefined })),
  pinConversation: (id: string, pinned: boolean) => request<Conversation>("POST", `/api/v1/conversations/${id}/pin`, { pinned }),
  renameConversation: (id: string, title: string) => request<Conversation>("PUT", `/api/v1/conversations/${id}`, { title }),
  createConversation: () => request<Conversation>("POST", "/api/v1/conversations"),
  deleteConversation: (id: string) => request<void>("DELETE", `/api/v1/conversations/${id}`),
  /** 星络以为现在在聊什么：正在做的事和已知条件（输入框上方的"正在聊"标签） */
  conversationState: (id: string) =>
    request<{ task: string | null; items: { key: string; label: string; value: string }[] }>("GET", `/api/v1/conversations/${id}/state`),
  /** 清掉当前话题，下一句当新话题 */
  clearConversationState: (id: string) => request<void>("DELETE", `/api/v1/conversations/${id}/state`),
  brief: () => request<Brief>("GET", "/api/v1/brief"),
  today: (city: string, date?: string) => request<TodayAgenda>("GET", "/api/v1/home/today" + qs({ city, date })),
  homeAddress: () => request<{ address: string | null }>("GET", "/api/v1/home/address"),
  saveHomeAddress: (address: string) => request<{ address: string | null }>("PUT", "/api/v1/home/address", { address }),
  briefSettings: () => request<BriefSettings>("GET", "/api/v1/brief/settings"),
  saveBriefSettings: (s: { enabled: boolean; sendTime: string; city?: string | null }) =>
    request<BriefSettings>("PUT", "/api/v1/brief/settings", s),
  pushBrief: () => request<Brief>("POST", "/api/v1/brief/push"),
  dayReminders: () => request<DayReminderSettings>("GET", "/api/v1/day-reminders"),
  saveDayReminders: (s: Omit<DayReminderSettings, "hasChannel">) => request<DayReminderSettings>("PUT", "/api/v1/day-reminders", s),
  pushTomorrow: () => request<{ title: string; body: string }>("POST", "/api/v1/day-reminders/tomorrow"),
  /** 上传文件并识别，图片和扫描件要十几秒 */
  transcribe: (file: File) => upload<{ text: string }>("/api/v1/speech/transcribe", { path: URL.createObjectURL(file), name: file.name, file }),
  uploadFile: (file: { path: string; name?: string; file?: File }) => upload<UploadView>("/api/v1/files", file),
  messages: (id: string) => request<ChatMessage[]>("GET", `/api/v1/conversations/${id}/messages?limit=200`),
  /** 回答还没结束时补充一句；accepted 为 false 表示没有正在进行的回答，要正常发送 */
  interject: (conversationId: string, id: string, content: string) =>
    request<{ accepted: boolean }>("POST", `/api/v1/conversations/${conversationId}/interject`, { id, content }),

  trips: () => request<Trip[]>("GET", "/api/v1/trips"),
  trip: (id: number, version?: number) =>
    request<TripDetail>("GET", `/api/v1/trips/${id}` + (version ? `?version=${version}` : "")),
  tripVersions: (id: number) => request<TripVersion[]>("GET", `/api/v1/trips/${id}/versions`),
  tripEvents: (id: number) => request<ScheduleEvent[]>("GET", `/api/v1/trips/${id}/events`),
  confirmTrip: (id: number) => request<Trip>("POST", `/api/v1/trips/${id}/confirm`),
  deleteTrip: (id: number) => request<void>("DELETE", `/api/v1/trips/${id}`),
  // 行程分享：拿到 token 拼成页面地址发给别人，游客打开是只读行程；关闭后链接立即失效
  tripShareStatus: (id: number) => request<{ token: string | null }>("GET", `/api/v1/trips/${id}/share`),
  openTripShare: (id: number) => request<{ token: string }>("POST", `/api/v1/trips/${id}/share`),
  closeTripShare: (id: number) => request<void>("DELETE", `/api/v1/trips/${id}/share`),
  sharedTrip: (token: string) => request<SharedTrip>("GET", `/api/v1/share/${token}`),
  updateTripInfo: (id: number, body: { title: string; people: number | null; budget: string | null; budgetCurrency: string; origin?: string }) =>
    request<Trip>("PUT", `/api/v1/trips/${id}/info`, body),
  tripBookings: (id: number) => request<TripBooking[]>("GET", `/api/v1/trips/${id}/bookings`),
  createBooking: (id: number, body: BookingInput) => request<TripBooking>("POST", `/api/v1/trips/${id}/bookings`, body),
  updateBooking: (id: number, bookingId: number, body: BookingInput) =>
    request<TripBooking>("PUT", `/api/v1/trips/${id}/bookings/${bookingId}`, body),
  deleteBooking: (id: number, bookingId: number) => request<void>("DELETE", `/api/v1/trips/${id}/bookings/${bookingId}`),
  tripExpenses: (id: number) => request<TripExpense[]>("GET", `/api/v1/trips/${id}/expenses`),
  createExpense: (id: number, body: ExpenseInput) => request<TripExpense>("POST", `/api/v1/trips/${id}/expenses`, body),
  updateExpense: (id: number, expenseId: number, body: ExpenseInput) =>
    request<TripExpense>("PUT", `/api/v1/trips/${id}/expenses/${expenseId}`, body),
  deleteExpense: (id: number, expenseId: number) => request<void>("DELETE", `/api/v1/trips/${id}/expenses/${expenseId}`),
  copyTrip: (id: number, start?: string) => request<TripDetail>("POST", `/api/v1/trips/${id}/copy` + qs({ start })),
  deleteTripVersion: (id: number, version: number) => request<void>("DELETE", `/api/v1/trips/${id}/versions/${version}`),
  restoreVersion: (id: number, version: number) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/versions/${version}/restore`),
  setBooking: (id: number, targetId: string, status: BookingState) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/booking/${targetId}` + qs({ status })),
  setDone: (id: number, itemId: string, done: boolean) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/done/${itemId}?done=${done}`),
  setTransport: (id: number, mode: "TRANSIT" | "DRIVE") =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/transport?mode=${mode}`),
  setLegMode: (id: number, from: string, to: string, mode: "TRANSIT" | "DRIVE") =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/legs/${from}/${to}?mode=${mode}`),
  tripGeo: (id: number) => request<TripDetail>("POST", `/api/v1/trips/${id}/geo`),
  alternatives: (id: number, itemId: string, keyword?: string) =>
    request<Place[]>("GET", `/api/v1/trips/${id}/items/${itemId}/alternatives` + qs({ keyword })),
  replaceItem: (id: number, itemId: string, place: PlacePick, reason?: ChangeReason | null) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/items/${itemId}/replace`, { place, reason: reason || null }),
  removeItem: (id: number, itemId: string, reason?: ChangeReason | null) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/items/${itemId}/remove`, { reason: reason || null }),
  lockItem: (id: number, itemId: string, locked: boolean) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/items/${itemId}/lock?locked=${locked}`),
  markBooked: (id: number, targetId: string, booked: boolean) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/booked/${targetId}?booked=${booked}`),
  previewReplace: (id: number, itemId: string, place: PlacePick) =>
    request<DayPreview>("POST", `/api/v1/trips/${id}/items/${itemId}/replace/preview`, place),
  previewOptimize: (id: number, day: number, goal: OptimizeGoal) =>
    request<DayPreview>("GET", `/api/v1/trips/${id}/days/${day}/optimize` + qs({ goal })),
  optimizeDay: (id: number, day: number, goal: OptimizeGoal, ids: string[]) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/days/${day}/optimize` + qs({ goal }), { ids }),
  reorderDay: (id: number, day: number, ids: string[]) =>
    request<TripDetail>("PUT", `/api/v1/trips/${id}/days/${day}/order`, { ids }),
  switchStay: (id: number, stayId: string, name: string) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/stays/${stayId}/switch`, { name }),
  requoteStay: (id: number, stayId: string) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/stays/${stayId}/requote`),
  tripFood: (id: number, day: number, q: { meal: Meal; keyword?: string; maxCost?: number; radius?: number; noSpicy?: boolean; local?: boolean; near?: string }) =>
    request<FoodResult>("GET", `/api/v1/trips/${id}/days/${day}/food` + qs(q)),
  askFood: (id: number, day: number, meal: Meal, text: string) =>
    request<FoodResult>("POST", `/api/v1/trips/${id}/days/${day}/food/ask` + qs({ meal }), { text }),
  previewMeal: (id: number, day: number, meal: Meal, place: PlacePick) =>
    request<MealPreview>("POST", `/api/v1/trips/${id}/days/${day}/meals/${meal}/preview`, place),
  saveMeal: (id: number, day: number, meal: Meal, place: PlacePick, replaces: string | null) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/days/${day}/meals/${meal}` + qs({ replaces: replaces || undefined }), place),
  addItem: (id: number, day: number, place: PlacePick) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/days/${day}/items`, place),

  resolveLocation: (lng: number, lat: number) =>
    request<{ lng: number; lat: number; city: string; district: string | null; address: string | null }>(
      "GET", "/api/v1/location/resolve" + qs({ lng, lat })),
  /** 按高德 id 查电话：id → 号码列表，没电话的不在结果里 */
  placeContacts: (ids: string[]) => request<Record<string, string[]>>("GET", "/api/v1/places/contacts" + qs({ ids: ids.join(",") })),
  places: (p: { kind?: "spot" | "food" | "hotel"; city?: string; keyword?: string; lng?: number; lat?: number; radius?: number; size?: number }) =>
    request<Place[]>("GET", "/api/v1/places" + qs(p)),
  searchFlights: (origin: string, destination: string, date: string, cabin?: string, refresh?: boolean) =>
    request<FlightSearch>("GET", "/api/v1/search/flights" + qs({ origin, destination, date, cabin, refresh: refresh || undefined })),
  tuniuCabins: (origin: string, destination: string, date: string, flightNo: string, refresh?: boolean) =>
    request<TuniuCabin[]>("GET", "/api/v1/search/flights/tuniu-cabins" + qs({ origin, destination, date, flightNo, refresh: refresh || undefined })),
  flightCalendar: (origin: string, destination: string, date: string, refresh?: boolean) =>
    request<{ date: string; price: number | null; flightNo: string | null; depTime: string | null }[]>("GET", "/api/v1/search/flights/calendar" + qs({ origin, destination, date, refresh: refresh || undefined })),
  hotelCandidates: (q: { city: string; near?: string; checkIn: string; checkOut: string; type?: string; stars?: string; maxPrice?: number; radius?: number; refresh?: boolean }) =>
    request<HotelSearchResult>("GET", "/api/v1/search/hotels/candidates" + qs(q)),
  hotelQuote: (name: string, city: string, checkIn: string, checkOut: string, refresh?: boolean) =>
    request<HotelComparison>("GET", "/api/v1/search/hotels/quote" + qs({ name, city, checkIn, checkOut, refresh: refresh || undefined })),
  previewStay: (id: number, stayId: string | null, hotel: StayPick) =>
    request<StayPreview>("POST", `/api/v1/trips/${id}/stays/preview` + qs({ stayId: stayId || undefined }), hotel),
  applyStay: (id: number, stayId: string | null, hotel: StayPick, replaces: string | null) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/stays/apply` + qs({ stayId: stayId || undefined, replaces: replaces || undefined }), hotel),
  spots: (city: string, keyword?: string, category?: string, refresh?: boolean) =>
    request<TicketSpot[]>("GET", "/api/v1/search/spots" + qs({ city, keyword, category, refresh: refresh || undefined })),
  spotDetail: (city: string, spot: string) =>
    request<SpotDetail>("GET", "/api/v1/search/spots/detail" + qs({ city, spot })),
  spotTickets: (city: string, spot: string, refresh?: boolean) =>
    request<TicketProduct[]>("GET", "/api/v1/search/spots/tickets" + qs({ city, spot, refresh: refresh || undefined })),
  tuniuTickets: (spot: string, date?: string | null, refresh?: boolean) =>
    request<TuniuTicket[]>("GET", "/api/v1/search/spots/tuniu-tickets" + qs({ spot, date: date || undefined, refresh: refresh || undefined })),
  spotRules: (city: string, spot: string, refresh?: boolean) =>
    request<SpotRules>("GET", "/api/v1/search/spots/rules" + qs({ city, spot, refresh: refresh || undefined })),
  tripTickets: (id: number, day: number, refresh?: boolean) =>
    request<DayTickets>("GET", `/api/v1/trips/${id}/days/${day}/tickets` + qs({ refresh: refresh || undefined })),
  mapJsConfig: () => request<{ key: string }>("GET", "/api/v1/maps/js-config"),
  mapPath: (stops: number[][]) =>
    request<number[][][]>("GET", "/api/v1/maps/path" + qs({ stops: stops.map((p) => `${p[0].toFixed(6)},${p[1].toFixed(6)}`).join(";") })),
  flightRules: (flightNo: string, origin: string, destination: string, date: string, refresh?: boolean) =>
    request<FlightRules>("GET", "/api/v1/search/flights/rules" + qs({ flightNo, origin, destination, date, refresh: refresh || undefined })),
  previewFlight: (id: number, day: number, flight: FlightPick) =>
    request<FlightPreview>("POST", `/api/v1/trips/${id}/days/${day}/flight/preview`, flight),
  saveFlight: (id: number, day: number, flight: FlightPick, replaces: string | null) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/days/${day}/flight` + qs({ replaces: replaces || undefined }), flight),
  searchHotels: (p: { city: string; place?: string; checkIn: string; checkOut: string; maxPrice?: number }) =>
    request<Record<string, any>>("GET", "/api/v1/search/hotels" + qs(p)),
  searchRestaurants: (p: { city: string; near?: string; cuisine?: string; maxPrice?: number }) =>
    request<Record<string, any>>("GET", "/api/v1/search/restaurants" + qs(p)),

  events: (from: string, to: string) => request<ScheduleEvent[]>("GET", `/api/v1/events?from=${from}&to=${to}`),
  createEvent: (body: { title: string; startAt: string; location?: string; remindMinutesBefore?: number | null }) =>
    request<ScheduleEvent>("POST", "/api/v1/events", body),
  deleteEvent: (id: number) => request<void>("DELETE", `/api/v1/events/${id}`),

  memories: () => request<MemoryItem[]>("GET", "/api/v1/memories"),
  saveMemory: (body: { category: MemoryCategory; key: string; content: string }) =>
    request<void>("PUT", "/api/v1/memories", body),
  deleteMemory: (id: number) => request<void>("DELETE", `/api/v1/memories/${id}`),

  weatherBoard: (city: string, refresh?: boolean) =>
    request<WeatherBoard>("GET", "/api/v1/weather/board" + qs({ city, refresh: refresh || undefined })),
  tripWeather: (id: number, refresh?: boolean) =>
    request<TripForecast>("GET", `/api/v1/weather/trip/${id}` + qs({ refresh: refresh || undefined })),
  transportOptions: (id: number, itemId: string, kind: "TRAIN" | "FLIGHT") =>
    request<TransportOptions>("GET", `/api/v1/trips/${id}/items/${itemId}/transport/options` + qs({ kind })),
  previewTransport: (id: number, itemId: string, pick: TransportOption) =>
    request<TransportPreview>("POST", `/api/v1/trips/${id}/items/${itemId}/transport/preview`, pick),
  saveTransport: (id: number, itemId: string, version: number, pick: TransportOption) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/items/${itemId}/transport?version=${version}`, pick),
  previewSwap: (id: number, a: string, b: string) => request<SwapPreview>("POST", `/api/v1/trips/${id}/swap/preview`, { a, b }),
  saveSwap: (id: number, a: string, b: string, aName: string, bName: string) =>
    request<TripDetail>("POST", `/api/v1/trips/${id}/swap`, { a, b, aName, bName }),
  weatherToday: (city: string, refresh?: boolean) =>
    request<WeatherToday>("GET", "/api/v1/weather/today" + qs({ city, refresh: refresh || undefined })),

  configureBark: (deviceKey: string) => request<void>("PUT", "/api/v1/notify/bark", { deviceKey }),
  testNotify: () => request<void>("POST", "/api/v1/notify/test"),

  tokens: () => request<TokenView[]>("GET", "/api/v1/tokens"),
  createToken: (name: string, scope: string) => request<TokenView>("POST", "/api/v1/tokens", { name, scope }),
  revokeToken: (id: number) => request<void>("DELETE", `/api/v1/tokens/${id}`),

  /** 会员状态、价格，能不能付款 */
  addresses: () => request<UserAddress[]>("GET", "/api/v1/addresses"),
  createAddress: (body: { label: string; address: string; isDefault: boolean }) => request<UserAddress[]>("POST", "/api/v1/addresses", body),
  updateAddress: (id: number, body: { label: string; address: string; isDefault: boolean }) => request<UserAddress[]>("PUT", `/api/v1/addresses/${id}`, body),
  deleteAddress: (id: number) => request<UserAddress[]>("DELETE", `/api/v1/addresses/${id}`),
  defaultAddress: (id: number) => request<UserAddress[]>("POST", `/api/v1/addresses/${id}/default`),
  favorites: (kind?: string, q?: string) => request<Favorite[]>("GET", "/api/v1/favorites" + qs({ kind, q })),
  addFavorite: (body: Omit<Favorite, "id" | "createdAt">) => request<Favorite>("POST", "/api/v1/favorites", body),
  removeFavorite: (id: number) => request<void>("DELETE", `/api/v1/favorites/${id}`),
  /** 机票盯价：每小时查一次各平台最低价，汇总推送 */
  flightWatches: () => request<{ watches: FlightWatch[]; hasChannel: boolean }>("GET", "/api/v1/flight-watches"),
  addFlightWatch: (body: { origin: string; destination: string; date: string; cabin?: string; targetPrice?: number | null; nearby?: boolean; directOnly?: boolean }) =>
    request<FlightWatch>("POST", "/api/v1/flight-watches", body),
  pauseFlightWatch: (id: number, paused: boolean) => request<FlightWatch>("PUT", `/api/v1/flight-watches/${id}/${paused ? "pause" : "resume"}`),
  setFlightWatchTarget: (id: number, targetPrice: number | null) => request<FlightWatch>("PUT", `/api/v1/flight-watches/${id}/target`, { targetPrice }),
  checkFlightWatch: (id: number) => request<FlightWatch>("POST", `/api/v1/flight-watches/${id}/check`),
  flightWatchPrices: (id: number) => request<FlightWatchPrice[]>("GET", `/api/v1/flight-watches/${id}/prices`),
  removeFlightWatch: (id: number) => request<void>("DELETE", `/api/v1/flight-watches/${id}`),
  membership: () => request<MembershipView>("GET", "/api/v1/membership"),
  /** 航班实时动态：免费用户扣试查次数，会员不限；date 不填是今天 */
  flightStatus: (no: string, date?: string) => request<FlightStatusResult>("GET", "/api/v1/flights/status" + qs({ no, date })),
  flightStatusInfo: () => request<FlightStatusInfo>("GET", "/api/v1/flights/status/info"),
  /** 我的积分、价格表和积分包 */
  credits: () => request<CreditView>("GET", "/api/v1/credits"),
  creditLedger: (limit = 50) => request<CreditEntry[]>("GET", "/api/v1/credits/ledger" + qs({ limit })),
  /** 买积分包：返回订单号和支付表单 HTML（要渲染后自动提交，不能当链接跳转） */
  createCreditOrder: (pack: string) => request<{ outTradeNo: string; formHtml: string }>("POST", "/api/v1/pay/alipay/orders", { pack }),
  /** 我的会员记录：付费开通、星络赠送或调整 */
  membershipLogs: () => request<MembershipLog[]>("GET", "/api/v1/membership/logs"),
  /** 买一个月会员：返回订单号和支付表单 HTML（要渲染后自动提交，不能当链接跳转） */
  createMemberOrder: () => request<{ outTradeNo: string; formHtml: string }>("POST", "/api/v1/pay/alipay/orders"),
  alipayOrders: () => request<PayOrder[]>("GET", "/api/v1/pay/alipay/orders"),
  /** 向支付宝查询并同步订单状态 */
  queryAlipayOrder: (outTradeNo: string) => request<PayQuery>("POST", `/api/v1/pay/alipay/orders/${outTradeNo}/query`),
  closeAlipayOrder: (outTradeNo: string) => request<PayOrder>("POST", `/api/v1/pay/alipay/orders/${outTradeNo}/close`),
};
