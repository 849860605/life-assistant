/** 后端统一返回结构，code 为 0 表示成功。 */
export interface ApiResponse<T> {
  code: number;
  message: string;
  data: T;
}

export interface UserView {
  id: number;
  username: string;
  nickname: string;
  timezone: string;
  /** 绑定的邮箱，没绑为空 */
  email?: string | null;
}

/** 验证码用途：注册、找回密码、绑定邮箱 */
export type EmailCodePurpose = "REGISTER" | "RESET" | "BIND";

/** App 里可选的一个对话模型 */
export interface ModelChoice {
  id: number;
  name: string;
  description: string | null;
}

/** 模型选择：可选的、自己选的（没选为空）、默认的 */
export interface ModelChoices {
  models: ModelChoice[];
  selected: number | null;
  defaultId: number | null;
}

export interface Conversation {
  id: string;
  title: string | null;
  skillId: string | null;
  createdAt: string;
  updatedAt: string;
  /** 置顶时间，为空表示没置顶 */
  pinnedAt?: string | null;
}

export interface ChatMessage {
  id: number;
  role: "USER" | "ASSISTANT" | "SYSTEM" | "TOOL";
  content: string;
  /** JSON 字符串，助手消息上可能有 {"cards": [...]} */
  metadata: string | null;
  createdAt: string;
}

/** 工具结果卡片：kind 决定用哪个组件；offset 是卡片出现时回答已输出的字数。 */
export interface Card {
  kind: "restaurants" | "flights" | "hotels" | "trip" | "requirement" | string;
  data: any;
  summary?: string;
  offset?: number;
}

/** 对话流里的一个事件：route 选中技能，delta 增量文字，card 卡片，done 结束，error 出错。 */
export interface ChatEvent {
  type: "route" | "delta" | "card" | "progress" | "suggestions" | "done" | "error";
  skillId?: string;
  skillName?: string;
  text?: string;
  message?: string;
  card?: Card;
  /** 回答下面的快捷回复 */
  suggestions?: string[];
  /** 工具执行中的进度，同一个 id 的新进度覆盖旧的 */
  progress?: Progress;
}

/** 工具执行中的一条进度（比价查到第几家了），只在回答过程中显示 */
export interface Progress {
  id: string;
  title: string;
  detail?: string;
  done: boolean;
}

export interface Trip {
  id: number;
  title: string;
  tripType: "CITY" | "HIKING" | "MIXED";
  destination: string | null;
  /** 出发城市（规划时记下，查机票时预填），可空 */
  origin?: string | null;
  startDate: string | null;
  endDate: string | null;
  currentVer: number;
  status: "DRAFT" | "CONFIRMED" | "FINISHED";
  updatedAt: string;
  /** 出行人数、总预算（用户填，可空） */
  people?: number | null;
  budget?: number | null;
  budgetCurrency?: string;
}

/** 行程的一条预订：source 是来源（手动录入 / 凭证导入 / 平台同步），status 是用户标记的状态 */
export interface TripBooking {
  id: number;
  tripId: number;
  kind: "FLIGHT" | "HOTEL" | "TICKET" | "OTHER";
  title: string;
  platform?: string | null;
  startAt?: string | null;
  endAt?: string | null;
  people?: number | null;
  amount?: number | null;
  currency: string;
  bookingNo?: string | null;
  location?: string | null;
  status: "PLANNED" | "BOOKED" | "CANCELLED";
  source: "MANUAL" | "IMPORT" | "SYNC";
  note?: string | null;
  files: { id: string; name: string | null }[];
  /** 已经按这条预订记过的那笔支出 */
  expenseId?: number | null;
}

/** 行程的一笔实际支出 */
export interface TripExpense {
  id: number;
  tripId: number;
  category: "TRANSPORT" | "STAY" | "FOOD" | "TICKET" | "SHOPPING" | "OTHER";
  title: string;
  amount: number;
  currency: string;
  spentOn?: string | null;
  bookingId?: number | null;
  note?: string | null;
}

export interface BookingInput {
  kind: TripBooking["kind"];
  title: string;
  platform?: string | null;
  startAt?: string | null;
  endAt?: string | null;
  people?: number | null;
  amount?: string | null;
  currency: string;
  bookingNo?: string | null;
  location?: string | null;
  status: TripBooking["status"];
  source: "MANUAL" | "IMPORT";
  fileIds: string[];
  note?: string | null;
}

export interface ExpenseInput {
  category: TripExpense["category"];
  title: string;
  amount: string;
  currency: string;
  spentOn?: string | null;
  bookingId?: number | null;
  note?: string | null;
}

/** 行程里的一项安排；type 是 SPOT / FOOD / HOTEL / TRANSPORT / FREE。 */
export interface ItineraryItem {
  id: string;
  start?: string;
  end?: string;
  type: string;
  name: string;
  address?: string;
  note?: string;
  cost?: number;
  url?: string;
  locked?: boolean;
  /** 以下由后端按名称在高德补上 */
  poiId?: string;
  lng?: number;
  lat?: number;
  photo?: string;
  rating?: number;
}

/** 一段公交方案（高德，地铁优先）：minutes 为 0 表示查过、没有公交方案；fee 是每人票价 */
export interface LegTransit {
  minutes: number;
  fee?: number | null;
  walkKm?: number | null;
  lines?: string[];
}

/**
 * 相邻两项之间的路程：mode 是所选方式（WALK 步行、TRANSIT 地铁公交、DRIVE 打车），minutes、km 跟着所选方式。
 * 远的路段两种都查了：driveMinutes、driveKm、taxi 是打车的，transit 是地铁公交的，用来显示另一种方式。
 */
export interface ItineraryLeg {
  from: string;
  to: string;
  mode: "WALK" | "TRANSIT" | "DRIVE";
  minutes: number;
  km: number;
  /** 高德估的打车费（元），步行段没有 */
  taxi?: number | null;
  driveMinutes?: number | null;
  driveKm?: number | null;
  transit?: LegTransit | null;
}

export interface ItineraryDay {
  date: string;
  theme?: string;
  items: ItineraryItem[];
  legs?: ItineraryLeg[];
}

/** 一个平台的酒店报价（每晚） */
export interface StayQuote {
  platform: string;
  price: number;
  url?: string;
  basis?: string;
  matchedName?: string;
}

/** 比价时的另一家候选酒店 */
export interface StayOption {
  name: string;
  price?: number;
  platform?: string;
  url?: string;
  quotes?: StayQuote[];
}

/** 一段住宿：checkIn 当晚入住，checkOut 当天离店 */
export interface Stay {
  id: string;
  name: string;
  checkIn: string;
  checkOut: string;
  address?: string;
  /** 每晚最低价和所在平台 */
  price?: number;
  platform?: string;
  url?: string;
  queriedAt?: string;
  quotes?: StayQuote[];
  options?: StayOption[];
  poiId?: string;
  lng?: number;
  lat?: number;
  photo?: string;
  rating?: number;
}

export interface Itinerary {
  days: ItineraryDay[];
  stays?: Stay[];
  /** 用户标记"已预约"的安排和住宿的 id */
  booked?: string[];
  /** 点过预订链接的项（值 OPENED，"已跳转平台"，还不算订好）；已确认的看 booked */
  bookingStatus?: Record<string, string>;
  /** 用户标记"去过了 / 吃过了"的安排 id */
  done?: string[];
  tips?: string;
  /** 已经补过坐标和路程 */
  geo?: boolean;
  /** 整个行程默认怎么走：TRANSIT 地铁公交（空也按它）、DRIVE 打车 */
  transport?: "TRANSIT" | "DRIVE" | null;
  /** 单独改过的路段，键是"起点 id>终点 id" */
  legModes?: Record<string, "TRANSIT" | "DRIVE">;
  /** 后台正在补比价的酒店（"名称|入住日期"）和航班（"航班号|日期"），值是开始时间 */
  checking?: Record<string, string> | null;
}

/** 分享链接打开的只读行程（游客视角）：后端脱敏过，没有金额、预约标记和账号信息 */
export interface SharedTrip {
  title: string;
  tripType: Trip["tripType"];
  destination: string | null;
  startDate: string | null;
  endDate: string | null;
  people?: number | null;
  itinerary: Itinerary;
}

/** 高德地点 */
export interface Place {
  id: string;
  name: string;
  category: string;
  address: string | null;
  area: string | null;
  lng: number | null;
  lat: number | null;
  rating: number | null;
  cost: number | null;
  photo: string | null;
  photos: string[];
  tel: string | null;
  distance: number | null;
  /** 高德的特色标签，如"夜景""博物馆"，最多 3 个 */
  tags?: string[];
}

/** 一天路上的合计（全部来自高德）：分钟、公里、打车费、步行段数、打车段数、最后一项结束时间、地铁公交段数和票价（每人） */
export interface DayTotals {
  minutes: number;
  km: number;
  taxi: number | null;
  walks: number;
  drives: number;
  endsAt: string | null;
  transits?: number;
  fare?: number | null;
}

/** 改动预览（没保存）：第几天、改动前后的这一天和合计；changed 为 false 表示没必要改 */
export interface DayPreview {
  day: number;
  before: ItineraryDay;
  after: ItineraryDay;
  beforeTotals: DayTotals;
  afterTotals: DayTotals;
  changed: boolean;
  /** 按高德实际路程排下来，吃饭、交通等固定安排一共会晚开始多少分钟（路线优化才有） */
  lateBefore: number;
  lateAfter: number;
}

/** 路线优化目标：时间最短、距离最短、费用最低 */
export type OptimizeGoal = "TIME" | "DISTANCE" | "COST";

/** 在行程里换成或加入的地点 */
export interface PlacePick {
  name: string;
  poiId?: string | null;
  address?: string | null;
  lng?: number | null;
  lat?: number | null;
  photo?: string | null;
  rating?: number | null;
  cost?: number | null;
  type?: string;
  note?: string;
  /** 只有酒店有：各平台最低价、所在平台、预订链接和各平台报价 */
  price?: number | null;
  platform?: string | null;
  url?: string | null;
  quotes?: StayQuote[] | null;
}

export type ChangeReason = "VISITED" | "DISLIKE";

/** 预订状态：计划预订、已跳转平台（点过链接，不算订好）、已确认订单（用户自己确认） */
export type BookingState = "PLANNED" | "OPENED" | "CONFIRMED";

export interface TripVersion {
  tripId: number;
  version: number;
  content?: string;
  itinerary?: Itinerary | null;
  changeNote: string | null;
  createdBy: "USER" | "AI";
  createdAt: string;
}

export interface TripDetail {
  trip: Trip;
  version: TripVersion;
}

export interface ScheduleEvent {
  id: number;
  title: string;
  description: string | null;
  location: string | null;
  startAt: string;
  endAt: string | null;
  allDay: boolean;
  source: string;
}

export type MemoryCategory = "PROFILE" | "PREFERENCE" | "RELATION" | "HEALTH" | "FINANCE";

/** 一顿饭：早餐、午餐、晚餐 */
export type Meal = "BREAKFAST" | "LUNCH" | "DINNER";

/** 找餐厅的筛选条件（实际用的，助手回答时是从那句话拆出来的） */
export interface FoodQuery {
  near: string | null;
  meal: Meal;
  keyword: string | null;
  maxCost: number | null;
  radius: number | null;
  noSpicy: boolean;
  local: boolean;
}

/**
 * 一家候选餐厅：detourKm 是改道去这家多走的直线公里数；minutes、mode 是从上一项过去的路上时间（高德，只有助手回答的前几家有）；
 * local 是按"老字号/特色小吃"搜到的；reason 是按这些数据拼的推荐理由（不是 AI 写的）
 */
export interface FoodCandidate {
  place: Place;
  detourKm: number | null;
  minutes: number | null;
  mode: "WALK" | "DRIVE" | null;
  local: boolean;
  reason: string;
}

/** 某天某一顿顺路的餐厅：按哪里找的、这一顿前后的安排、这一顿现在安排的那家 */
export interface FoodResult {
  day: number;
  meal: Meal;
  anchor: string;
  anchorLng: number;
  anchorLat: number;
  prevName: string | null;
  nextName: string | null;
  currentName: string | null;
  query: FoodQuery;
  places: FoodCandidate[];
  /** 助手回答时的一句话说明 */
  summary: string | null;
}

/** 放进某一顿后比原来晚到的一项；fixed 是用户保留或已预约的 */
export interface MealImpact {
  id: string;
  name: string;
  minutes: number;
  fixed: boolean;
}

/** 把餐厅放进某一顿的预览（没保存） */
export interface MealPreview {
  preview: DayPreview;
  meal: Meal;
  itemId: string;
  start: string;
  end: string;
  replacesId: string | null;
  replacesName: string | null;
  prevName: string | null;
  nextName: string | null;
  foodBefore: number;
  foodAfter: number;
  impacts: MealImpact[];
  /** 路程合计没覆盖到、需要自己确认的地方 */
  notes: string[];
}

/** 某航班在一个平台的价格和预订链接 */
export interface PlatformPrice {
  price: number | null;
  url: string | null;
  /** 另付的税费（只有途牛单独给） */
  tax?: number | null;
}

/** 途牛上某航班的一个舱位：condition 是购买条件（如"青年特惠"），limits 是限制说明 */
export interface TuniuCabin {
  price: number | null;
  tax: number | null;
  condition: string | null;
  limits: string[];
  baggage: string | null;
  meal: string | null;
  refund: string | null;
  seats: string | null;
  cabinClass: string | null;
}

/** 三个平台按航班号合并后的一个航班 */
export interface Flight {
  flightNo: string;
  airline: string;
  depTime: string;
  arrTime: string;
  depAirport: string;
  arrAirport: string;
  note: string | null;
  prices: Record<string, PlatformPrice>;
  lowest: number | null;
  lowestPlatform: string | null;
  /** 全程分钟，平台没给为空 */
  minutes: number | null;
  aircraft: string | null;
  transfer: boolean;
  nextDay: boolean;
  /** 机场三字码、中转城市（飞猪给的，别的平台没有为空） */
  depCode: string | null;
  arrCode: string | null;
  via: string | null;
}

/** 机票比价结果：platforms 是各平台状态（"OK，16 个航班" 或失败原因） */
export interface FlightSearch {
  origin: string;
  destination: string;
  date: string;
  platforms: Record<string, string>;
  flights: Flight[];
  queriedAt: string;
  error?: string;
  /** 一班都没查到时的说明（日期太远还没开售、额度用完等） */
  notice?: string;
}

/** 携程问道给的行李额、退改签说明（一般规则，以购票页面为准） */
export interface FlightRules {
  flightNo: string;
  date: string;
  items: Record<string, string>;
  summary: string;
  source: string;
  queriedAt: string;
}

/** 写进行程的航班 */
export interface FlightPick {
  flightNo: string;
  airline: string | null;
  depTime: string;
  arrTime: string;
  depAirport: string | null;
  arrAirport: string | null;
  price: number | null;
  platform: string | null;
  url: string | null;
}

/** 把航班写进某天的预览：换掉原来的航班（replacesId）或新加；conflicts 是时间对不上的安排 */
export interface FlightPreview {
  day: number;
  item: ItineraryItem;
  replacesId: string | null;
  replacesName: string | null;
  replacesTime: string | null;
  conflicts: { id: string; name: string; problem: string; fixed: boolean }[];
  notes: string[];
}

/** 换交通的一个候选班次：tone、summary 是换上之后当天其他安排怎么动（ok 不用动、warn 要挪、bad 有排不下或冲突） */
export interface TransportOption {
  kind: "TRAIN" | "FLIGHT";
  no: string;
  carrier?: string | null;
  depTime: string;
  arrTime: string;
  depStation?: string | null;
  arrStation?: string | null;
  minutes?: number | null;
  price?: number | null;
  seat?: string | null;
  left?: number | null;
  platform?: string | null;
  url?: string | null;
  transfer: boolean;
  via?: string | null;
  nextDay: boolean;
  tone: "ok" | "warn" | "bad";
  summary: string;
  current: boolean;
  recommended: boolean;
}

/** 换交通的候选列表：第几天、日期、从哪到哪、查的哪种交通、按出发时间排的班次 */
export interface TransportOptions {
  day: number;
  date: string;
  from: string;
  to: string;
  kind: "TRAIN" | "FLIGHT";
  options: TransportOption[];
  note?: string | null;
}

/** 换上某一班的预览：version 保存时带回去；moved 挪了时间的、dropped 排不下的、conflicts 保留或已预约但对不上的 */
export interface TransportPreview {
  day: number;
  version: number;
  item: ItineraryItem;
  oldName: string;
  oldTime: string;
  moved: { id: string; name: string; from: string; to: string }[];
  dropped: { id: string; name: string; reason: string }[];
  conflicts: { id: string; name: string; problem: string }[];
  notes: string[];
}

/** 酒店比价页的一家候选（飞猪）：price 是这几天每晚最低价，star 是档次，renovated 是装修年份，distance 是离地标的直线米数 */
export interface HotelOption {
  id: string | null;
  name: string;
  address: string | null;
  lng: number | null;
  lat: number | null;
  photo: string | null;
  price: number | null;
  rating: number | null;
  star: string | null;
  renovated: string | null;
  near: string | null;
  url: string | null;
  distance: number | null;
}

export interface HotelSearchResult {
  city: string;
  near: string | null;
  anchorLng: number | null;
  anchorLat: number | null;
  radius: number;
  checkIn: string;
  checkOut: string;
  hotels: HotelOption[];
  queriedAt: string;
  note: string | null;
}

/** 一个平台对一家酒店的报价：status OK / NO_PRICE / FAILED；basis 是价格口径；matchedName 是平台上实际匹配到的名字 */
export interface HotelPlatformQuote {
  platform: string;
  status: string;
  price: number | null;
  basis: string | null;
  url: string | null;
  matchedName: string | null;
  rooms: string[];
  note: string | null;
}

export interface HotelComparison {
  city: string;
  checkIn: string;
  checkOut: string;
  queriedAt: string;
  hotels: { hotel: string; quotes: HotelPlatformQuote[] }[];
}

/** 换进行程的酒店 */
export interface StayPick {
  name: string;
  address: string | null;
  lng: number | null;
  lat: number | null;
  photo: string | null;
  rating: number | null;
  price: number | null;
  platform: string | null;
  url: string | null;
  quotes: StayQuote[] | null;
}

/** 换酒店的预览：每天路程前后对比（高德） */
export interface StayPreview {
  stay: Stay;
  replacesId: string | null;
  replacesName: string | null;
  oldPrice: number | null;
  nights: number;
  days: { day: number; date: string; before: DayTotals; after: DayTotals }[];
  notes: string[];
}

/** 飞猪上的一个景点：level 是 A 级，rank 是榜单说明，free 为 true 是免费景点（是否要预约另说） */
export interface TicketSpot {
  id: string | null;
  name: string;
  category: string | null;
  address: string | null;
  description: string | null;
  lng: number | null;
  lat: number | null;
  photo: string | null;
  level: number | null;
  rank: string | null;
  free: boolean | null;
  url: string | null;
}

/** 景点详情：spot 是飞猪上对上的景点（对不上为空），intro 是两三句简介（写不出来为空），aiWritten 表示简介是 AI 根据资料整理的 */
export interface SpotDetail {
  name: string;
  spot: TicketSpot | null;
  intro: string | null;
  aiWritten: boolean;
}

/** 票种：type 是成人、儿童、学生、老人、优待，看不出来为空 */
export interface TicketSku {
  name: string;
  price: number | null;
  type: string | null;
}

/** 门票商品：bundle 是含讲解、一日游、套餐；adult、child 是票种名称里能看出来的成人价、儿童价 */
export interface TicketProduct {
  title: string;
  price: number | null;
  adult: number | null;
  child: number | null;
  bundle: boolean;
  skus: TicketSku[];
  url: string | null;
}

/** 携程问道给的预约规则：reservation 是 NEED 要预约、NO_NEED 不用、UNKNOWN 看不出来 */
export interface SpotRules {
  spot: string;
  items: Record<string, string>;
  summary: string;
  reservation: "NEED" | "NO_NEED" | "UNKNOWN";
  source: string;
  queriedAt: string;
}

/** 行程某天每个景点的门票 */
export interface DayTickets {
  day: number;
  date: string;
  spots: { itemId: string; name: string; start: string | null; spot: TicketSpot | null; free: boolean | null; product: TicketProduct | null; error: string | null }[];
  queriedAt: string;
}

/** 天气页：实况（拿不到为空） */
export interface WeatherNow {
  text: string;
  temp: number | null;
  feelsLike: number | null;
  humidity: number | null;
  windDir: string | null;
  windScale: string | null;
  obsTime: string | null;
}

/** 空气质量（和风才有） */
export interface AirQuality {
  aqi: number | null;
  category: string | null;
  pm2p5: string | null;
  pm10: string | null;
  so2: string | null;
  no2: string | null;
  o3: string | null;
  co: string | null;
}

export interface DailyWeather {
  date: string;
  textDay: string;
  textNight: string;
  tempMin: number;
  tempMax: number;
  windScaleDay: string;
  precipMm: number;
  uvIndex: string;
  sunrise: string;
  sunset: string;
}

export interface HourlyWeather {
  time: string;
  text: string;
  temp: number;
  windScale: string;
  pop: number;
  precipMm: number;
}

/** 天气页数据：missing 是缺了哪些数据和原因；tips 是按天气数据规则算的出行建议 */
export interface WeatherBoard {
  source: string;
  city: string;
  adm: string;
  lon: number;
  lat: number;
  now: WeatherNow | null;
  air: AirQuality | null;
  hourly: HourlyWeather[];
  daily: DailyWeather[];
  warnings: { title: string; level: string; type: string; text: string }[];
  nearby: { name: string; text: string; tempMin: number; tempMax: number }[];
  tips: { kind: string; text: string }[];
  missing: string[];
  queriedAt: string;
}

/** 首页顶栏的一行天气：temp 优先是实况温度，数据源没有实况时是当天最高温；verdict 是一句结论 */
export interface WeatherToday {
  city: string;
  text: string;
  temp: number;
  tempMin: number;
  tempMax: number;
  verdict: string;
}

/** 行程每天的天气和下雨天的对调建议 */
export interface TripForecast {
  tripId: number;
  city: string;
  days: { day: number; date: string; forecast: DailyWeather | null; rainy: boolean }[];
  suggestion: { rainDay: number; outdoorId: string; outdoorName: string; dryDay: number; indoorId: string; indoorName: string; text: string } | null;
  note: string | null;
}

/** 跨天对调两个景点的预览 */
export interface SwapPreview {
  first: DayPreview;
  second: DayPreview;
  impacts: MealImpact[];
  note: string;
}

export interface MemoryItem {
  id: number;
  category: MemoryCategory;
  memKey: string;
  content: string;
  source: string;
  sensitive: boolean;
  expireAt: string | null;
  updatedAt: string;
}

export interface TokenView {
  id: number;
  name: string;
  scope: string;
  prefix: string;
  plainKey: string | null;
}

/** 途牛上的一个票种：price 是起价（可售日期里的最低价），没有预订链接 */
export interface TuniuTicket {
  name: string;
  type: string | null;
  category: string | null;
  price: number | null;
  refund: string | null;
  enter: string | null;
  advance: string | null;
  open: string | null;
  saleFrom: string | null;
  saleTo: string | null;
}

/** 上传的文件和识别结果：识别失败时 error 有值 */
export interface UploadView {
  id: string;
  name: string;
  kind: "IMAGE" | "PDF" | "WORD" | "EXCEL" | "TEXT";
  size: number;
  pages?: number | null;
  chars: number;
  preview: string;
  error?: string | null;
}

/** 每日简报的设置：city 为空时 suggestedCity 是从记忆里猜的常住城市 */
/** 出门提醒和前一晚推明天的设置；leaveLead 是出门前几分钟推，eveningTime 是 HH:mm */
export interface DayReminderSettings {
  leaveEnabled: boolean;
  leaveLead: number;
  eveningEnabled: boolean;
  eveningTime: string;
  hasChannel: boolean;
}

export interface BriefSettings {
  enabled: boolean;
  sendTime: string;
  city?: string | null;
  suggestedCity?: string | null;
  hasChannel: boolean;
}

/** 一份每日简报：几段，每段几行字 */
export interface Brief {
  date: string;
  title: string;
  sections: { key: string; title: string; lines: string[]; url?: string }[];
}

/**
 * 今日安排的一项：kind 是 EVENT（日程）或 TRIP（行程里的一项）；time、end 是 HH:mm（全天为"全天"）；
 * lng、lat 有值才能导航；minutes、taxi 是从 from 过去的路程和打车费估算，mode 是这段路怎么走，leaveAt 是建议出发时间；
 * late 是上一件事结束再走会晚到几分钟（赶得上为空）；past 是已经结束（按结束时间算），ongoing 是开始了还没结束。
 */
export interface AgendaEntry {
  kind: "EVENT" | "TRIP";
  id: string;
  time: string;
  end?: string | null;
  title: string;
  place?: string | null;
  note?: string | null;
  type?: string | null;
  lng?: number | null;
  lat?: number | null;
  minutes?: number | null;
  taxi?: number | null;
  from?: string | null;
  mode?: "DRIVE" | "WALK" | "TRANSIT" | null;
  leaveAt?: string | null;
  past: boolean;
  tripId?: number | null;
  late?: number | null;
  ongoing?: boolean;
}

/** 首页的今日安排：今天的各项、进行中的旅行（第几天）、算出发时间用的家庭地址 */
export interface TodayAgenda {
  date: string;
  entries: AgendaEntry[];
  trip: { id: number; title: string; dayNo: number; totalDays: number } | null;
  home: string | null;
}

/** 支付宝退款请求：status 为 PENDING（结果待确认）/ SUCCESS / FAILED；金额是两位小数的字符串 */
export interface PayRefund {
  outRequestNo: string;
  outTradeNo: string;
  refundAmount: string;
  status: "PENDING" | "SUCCESS" | "FAILED";
  message?: string | null;
  createdAt?: string | null;
}

/** 支付宝网页支付订单：status 为 WAIT_PAY / PAID / CLOSED；refundedAmount 是已确认成功的退款合计 */
export interface PayOrder {
  outTradeNo: string;
  subject: string;
  totalAmount: string;
  status: "WAIT_PAY" | "PAID" | "CLOSED";
  tradeNo?: string | null;
  paidAt?: string | null;
  createdAt?: string | null;
  refundedAmount: string;
  refunds: PayRefund[];
}

/**
 * 会员状态：active 现在是不是会员，expiresAt 到期时间，price 每 days 天的价格，payReady 收款配好了没有；
 * todayUsed / dailyLimit 今天的对话次数和上限，freeDaily / memberDaily 免费用户和会员每天各多少次
 */
export interface MembershipView {
  active: boolean;
  expiresAt?: string | null;
  price: string;
  days: number;
  payReady: boolean;
  todayUsed: number;
  dailyLimit: number;
  freeDaily: number;
  memberDaily: number;
}

/** 一条会员记录：source 为 PAY 付费开通 / ADMIN 星络赠送或调整，days 为负是扣减 */
export interface MembershipLog {
  days: number;
  source: "PAY" | "ADMIN";
  /** 付费记录对应的订单号 */
  outTradeNo?: string | null;
  /** 这次变动前的到期时间；为空或早于记录时间说明是开通，否则是续费 */
  expiresBefore?: string | null;
  expiresAfter: string;
  createdAt: string;
}

/** 主动查询结果：state 为 PAID / PENDING_PAYMENT / CLOSED / UNKNOWN */
export interface PayQuery {
  state: "PAID" | "PENDING_PAYMENT" | "CLOSED" | "UNKNOWN";
  message?: string | null;
  order: PayOrder;
}

/** 一条收藏：kind 是 PLAN 方案 / HOTEL 酒店 / FOOD 美食 / SPOT 景点；refKey 用来判断是不是同一样东西 */
export interface Favorite {
  id: number;
  kind: "PLAN" | "HOTEL" | "FOOD" | "SPOT";
  refKey: string;
  title: string;
  subtitle?: string | null;
  city?: string | null;
  url?: string | null;
  photo?: string | null;
  createdAt: string;
}

/** 常用地址：isDefault 的是出发默认地址（首页今日安排按它算几点出发） */
export interface UserAddress {
  id: number;
  label: string;
  address: string;
  isDefault: boolean;
}

/** 航班实时动态（飞常准）。时间是"yyyy-MM-dd HH:mm"当地时间：plan 计划、estimate 预计、actual 实际；没有的为空 */
export interface FlightStatus {
  flightNo: string;
  airline?: string | null;
  state?: string | null;
  depCity?: string | null;
  arrCity?: string | null;
  depAirport?: string | null;
  arrAirport?: string | null;
  depTerminal?: string | null;
  arrTerminal?: string | null;
  planDep?: string | null;
  planArr?: string | null;
  estimateDep?: string | null;
  estimateArr?: string | null;
  actualDep?: string | null;
  actualArr?: string | null;
  checkinCounters?: string | null;
  securityGate?: string | null;
  boardGate?: string | null;
  boardStart?: string | null;
  boardEnd?: string | null;
  lastCheckin?: string | null;
  baggage?: string | null;
  onTimeRate?: string | null;
  aircraft?: string | null;
  delayReason?: string | null;
  exitMinutes?: string | null;
  queriedAt?: string | null;
}

/** 航班动态能不能查、查一次多少积分、是不是会员（会员到期前不扣） */
export interface FlightStatusInfo {
  available: boolean;
  price: number;
  member: boolean;
}

/** 查一次航班动态的结果：cached 为 true 表示 5 分钟内查过、没扣积分；spent 是这次扣了多少积分 */
export interface FlightStatusResult {
  status: FlightStatus;
  cached: boolean;
  spent: number;
}

/** 一个积分包：code 下单用，yuan 是两位小数的金额，bonusPercent 是比最小包多送几成 */
export interface CreditPack {
  code: string;
  yuan: string | number;
  credits: number;
  bonusPercent: number;
}

/** 我的积分：balance 余额（可为负，表示透支）；dailyLeft 今天赠送还剩多少；member 为 true 时老会员到期前不扣 */
export interface CreditView {
  view: {
    balance: number;
    dailyLeft: number;
    daily: number;
    member: boolean;
    memberExpiresAt?: string | null;
    plan: { prices: Record<string, number>; signup: number; daily: number; packs: CreditPack[] };
  };
  /** 计费项的中文名 */
  features: Record<string, string>;
}

/** 一条积分明细：kind 为 SIGNUP / PURCHASE / SPEND / RETURN / ADMIN / REFUND，amount 正加负扣 */
export interface CreditEntry {
  id: number;
  kind: "SIGNUP" | "PURCHASE" | "SPEND" | "RETURN" | "ADMIN" | "REFUND";
  feature?: string | null;
  amount: number;
  fromDaily: number;
  balanceAfter: number;
  ref?: string | null;
  note?: string | null;
  createdAt: string;
}

/** 一条机票盯价：lastPrice 是最近查到的各平台最低价，prevPrice 上一次的，lowestPrice 开始盯以来最低。 */
export interface FlightWatch {
  id: number;
  origin: string;
  destination: string;
  depDate: string;
  cabin: "ECONOMY" | "BUSINESS" | "FIRST";
  /** 一起盯的附近出发城市，逗号隔开 */
  extraOrigins?: string | null;
  directOnly?: boolean | null;
  targetPrice?: number | null;
  status: "ACTIVE" | "PAUSED" | "DONE";
  lastPrice?: number | null;
  /** 最低价从哪个城市出发 */
  lastOrigin?: string | null;
  lastPlatform?: string | null;
  lastFlightNo?: string | null;
  lastUrl?: string | null;
  prevPrice?: number | null;
  lowestPrice?: number | null;
  lowestAt?: string | null;
  lastCheckedAt?: string | null;
  lastError?: string | null;
  /** 各出发地这次的最低价 JSON，如 {"深圳":2206,"广州":1622} */
  originPrices?: string | null;
  /** 这次查到的航班列表 JSON（FlightWatchFlight[]），直飞在前、再按价格 */
  topFlights?: string | null;
  createdAt: string;
}

/** 盯价存下来的一班航班 */
export interface FlightWatchFlight {
  origin?: string | null;
  flightNo: string;
  airline?: string | null;
  dep: string;
  arr: string;
  nextDay: boolean;
  minutes?: number | null;
  transfer: boolean;
  via?: string | null;
  price: number;
  platform?: string | null;
  url?: string | null;
}

/** 盯价的一个价格点 */
export interface FlightWatchPrice {
  id: number;
  price: number;
  origin?: string | null;
  platform?: string | null;
  flightNo?: string | null;
  checkedAt: string;
}
