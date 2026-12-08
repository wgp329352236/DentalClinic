// 用户相关类型
export interface UserInfo {
  id: number
  name: string
  phone: string
  gender: 'male' | 'female'
  age: number
  avatar: string
  memberLevel: MemberLevel
  registerSource: 'self' | 'referral' | 'store'
  totalSpent?: number // 累计消费金额
  balance?: number // 钱包余额
  bonusBalance?: number // 赠送余额
  nickname?: string
}

export interface MemberLevel {
  level: number
  name: string
  discount: number // 折扣，如 0.95 表示 9.5折
  benefits: string[]
  /** 距升级还需消费金额；已是最高等级时为 null，前端据此隐藏进度条 */
  nextLevelCost: number | null
}

// 就诊记录相关类型（对应后端 /medical-records）
export interface MedicalRecord {
  /** 就诊记录以预约为载体，此 id 即预约 id */
  id: number
  appointmentDate: string
  startTime?: string
  endTime?: string
  clinicName: string
  doctorName: string
  doctorTitle?: string
  departmentName?: string
  diagnosis?: string
  remark?: string
  consumptionAmount: number
  completedAt?: string
}

export interface ConsumptionDetail {
  id: number
  amount: number
  balanceUsed: number
  principalUsed?: number
  bonusUsed?: number
  wechatPaid: number
  pointsEarned: number
  pointsUsed?: number
  pointsDeduct?: number
  description?: string
  createdAt: string
}

export interface MedicalRecordDetail extends MedicalRecord {
  clinicAddress?: string
  doctorIntroduction?: string
  status: string
  treatmentPlan?: string
  arrivedAt?: string
  totalAmount: number
  consumptionDetails: ConsumptionDetail[]
}

// 首页内容（管理端「内容管理」下发）
export type ContentLinkType = 'none' | 'page' | 'webview'

export interface Banner {
  id: number
  title: string
  imageUrl: string
  /** 关联活动 ID：一张轮播图对应一个活动，点击进入活动详情页 */
  activityId: number
  /** 历史字段，仅 activityId 缺失时兜底 */
  linkType: ContentLinkType
  linkTarget?: string
}

/** 活动详情（首页轮播图落地页） */
export interface ActivityDetail {
  id: number
  title: string
  coverImage?: string
  summary?: string
  /** 纯文本详情，按换行分段渲染 */
  content?: string
  startAt?: string
  endAt?: string
}

export interface Notice {
  id: number
  content: string
  linkType: ContentLinkType
  linkTarget?: string
}

// 门店相关类型
export interface Clinic {
  id: number
  name: string
  address: string
  phone: string
  businessHours: string
  businessDays: string
  latitude?: number | null
  longitude?: number | null
  distance?: number
  distanceText?: string
  businessDayText?: string
  openStatusText?: string
  image: string
  /** 后端门店表字段名，首页/预约页会兼容读取 */
  coverImage?: string
}

export interface Department {
  id: number
  name: string
  description: string
}

export interface Doctor {
  id: number
  name: string
  title: string
  clinicIds: number[]
  specialties: string[]
  introduction: string
  avatar: string
}

export interface TimeSlot {
  date: string // YYYY-MM-DD
  startTime: string // 如 "09:00"
  endTime: string // 如 "09:30"
  available: boolean
}

// 预约相关类型
export interface Appointment {
  id: number
  clinicId: number
  clinicName: string
  doctorId: number
  doctorName: string
  departmentId: number
  departmentName: string
  appointmentDate: string // YYYY-MM-DD
  startTime: string // HH:mm
  endTime?: string | null
  status: 'pending' | 'confirmed' | 'arrived' | 'completed' | 'cancelled' | 'no_show'
  remark?: string | null
  cancelRequestStatus?: 'pending' | 'approved' | 'rejected' | null
  cancelRequestReason?: string | null
  cancelRequestedAt?: string | null
  createdAt: string
  couponCode?: string | null
  couponName?: string | null
  couponFaceValue?: number | null
}

// 钱包相关类型
export interface Wallet {
  balance: number
  giftedBalance: number
  totalBalance: number
  monthlySpent: number | null
  totalSpent: number | null
}

export interface RechargeRecord {
  id: number
  amount: number
  giftedAmount: number
  payMethod: 'wechat' | 'balance'
  status: 'success' | 'pending' | 'failed'
  createdAt: string
}

export interface ConsumptionRecord {
  id: number
  amount: number
  description: string
  clinicName: string
  createdAt: string
}

// 积分相关类型
export interface PointsInfo {
  balance: number
  monthlyEarned: number
  monthlySpent: number
}

export interface PointsRecord {
  id: number
  type: 'earn' | 'spend'
  source: string // 如 "消费积分"、"充值积分"、"签到"
  points: number
  relatedInfo?: string
  expireAt: string
  createdAt: string
}

// 推荐相关类型
export interface ReferralInfo {
  referralCode: string
  referralLink: string
  totalReferrals: number
  monthlyReferrals: number
  pointsGranted: number
  balanceGranted: number
  pendingRewards: number
  qrcodeImage?: string
  qrcodeTip?: string
  rewards: ReferralReward[]
}

export interface ReferralReward {
  id: number
  type: 'registration' | 'first_consumption' | 'tier' | 'ongoing'
  rewardType?: 'points' | 'balance' | 'points_balance' | null
  rewardValue?: number | null
  points?: number
  balance?: number
  couponAmount?: number
  status: 'pending' | 'issued'
  referredPerson?: string // 脱敏姓名
  createdAt: string
}

// 优惠券相关类型
export interface Coupon {
  id: number
  couponCode: string
  name: string
  amount: number
  minAmount: number
  scope: string // 适用范围
  validFrom: string
  validTo: string
  status: 'unused' | 'used' | 'expired'
  usedAt?: string | null
}

// 积分商城商品
export interface PointsGoods {
  id: number
  name: string
  goodsType: 'service' | 'item' | string
  pointsPrice: number
  coverImage?: string | null
  description?: string | null
  remainingStock: number
  sortOrder: number
}

// 积分兑换订单
export interface ExchangeOrder {
  id: number
  goodsId: number
  goodsName: string
  pointsCost: number
  redeemCode: string
  status: 'unused' | 'used' | string
  redeemedAt?: string | null
  createdAt: string
}

// 消息相关类型
export interface Message {
  id: number
  type: 'system' | 'consumption' | 'activity'
  title: string
  content: string
  isRead: boolean
  createdAt: string
}

// API 响应类型
export interface ApiResponse<T = any> {
  code: number
  message: string
  data: T
}

export interface PageResponse<T = any> {
  list: T[]
  total: number
  page: number
  pageSize: number
}
