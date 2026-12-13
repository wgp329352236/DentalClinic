// pages/points/points.ts
import { getPointsSummary, getPointsRecords, checkin } from '../../utils/api'
import { checkLogin } from '../../utils/auth'

interface PointsRecordView {
  id: number
  type: 'earn' | 'spend'
  source: string
  sourceName: string
  sourceIcon: string
  points: number
  relatedInfo?: string
  expireAt?: string
  createdAt: string
  createdAtText: string
  expireText?: string
}

const RECORD_PAGE_SIZE = 20

const GENERIC_RECORD_DESCRIPTIONS = new Set([
  '每日签到奖励',
  '完善个人信息奖励',
  '充值奖励',
  '推荐注册奖励',
  '推荐奖励'
])

const SOURCE_META: Record<string, { name: string; icon: string }> = {
  consumption: { name: '消费积分', icon: '🛒' },
  recharge: { name: '充值积分', icon: '💰' },
  referral_registration: { name: '推荐奖励', icon: '👥' },
  referral_manual_reward: { name: '推荐奖励', icon: '👥' },
  checkin: { name: '每日签到', icon: '📅' },
  profile_complete: { name: '完善资料', icon: '📝' },
  points_exchange: { name: '积分兑换', icon: '🎁' },
  points_deduct: { name: '历史积分抵扣', icon: '🧾' },
  admin_adjust: { name: '系统调整', icon: '⚙️' },
  points_expired: { name: '积分过期', icon: '⏳' }
}

function todayKey() {
  const now = new Date()
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  return `${now.getFullYear()}-${month}-${day}`
}

function formatDateTime(value?: string) {
  if (!value) return ''
  const normalized = value.replace(/-/g, '.').replace('T', ' ')
  return normalized.length > 16 ? normalized.slice(0, 16) : normalized
}

function formatExpireDate(value?: string) {
  if (!value) return ''
  return value.replace(/-/g, '.').slice(0, 10)
}

function mapRecord(raw: any, today: string): PointsRecordView {
  const source = String(raw.sourceType || '')
  const meta = SOURCE_META[source] || {
    name: source && /[\u4e00-\u9fa5]/.test(source) ? source : '积分变动',
    icon: raw.changeAmount >= 0 ? '✨' : '🎁'
  }
  const type: 'earn' | 'spend' = raw.changeAmount >= 0 ? 'earn' : 'spend'
  const description = String(raw.description || '').trim()
  return {
    id: Number(raw.id),
    type,
    source,
    sourceName: meta.name,
    sourceIcon: meta.icon,
    points: Math.abs(Number(raw.changeAmount) || 0),
    relatedInfo: GENERIC_RECORD_DESCRIPTIONS.has(description) ? '' : description,
    expireAt: raw.expiresAt || '',
    createdAt: raw.createdAt || '',
    createdAtText: formatDateTime(raw.createdAt),
    expireText: type === 'earn' && raw.expiresAt
      ? `有效期至 ${formatExpireDate(raw.expiresAt)}`
      : ''
  }
}

function hasCheckedInToday(rows: any[], today: string) {
  return rows.some(row =>
    row.sourceType === 'checkin' &&
    typeof row.createdAt === 'string' &&
    row.createdAt.startsWith(today)
  )
}

Page({
  data: {
    pointsInfo: null as { balance: number; monthlyEarned: number; monthlySpent: number } | null,
    expiryGroups: [] as { expireMonth: string; points: number }[],
    pointsRecords: [] as PointsRecordView[],
    totalRecords: 0,
    recordsPage: 0,
    hasMoreRecords: false,
    loading: false,
    loadingMoreRecords: false,
    loadedOnce: false,
    loadError: false,
    checkedIn: false,
    checkinLoading: false,
    rulesExpanded: false
  },

  onLoad() {
    if (!checkLogin()) return
    this.loadPointsPage()
  },

  onShow() {
    if (!this.data.loadedOnce || !getApp<IAppOption>().globalData.token) return
    this.loadPointsPage()
  },

  onPullDownRefresh() {
    this.loadPointsPage().finally(() => wx.stopPullDownRefresh())
  },

  onReachBottom() {
    if (this.data.hasMoreRecords) this.loadMoreRecords()
  },

  async loadPointsPage() {
    this.setData({ loading: true, loadError: false })
    try {
      const [summaryResult, recordsResult] = await Promise.all([
        getPointsSummary(),
        getPointsRecords(1, RECORD_PAGE_SIZE)
      ])

      if (summaryResult.code !== 0 || !summaryResult.data) {
        throw new Error(summaryResult.message || '积分汇总加载失败')
      }
      if (recordsResult.code !== 0 || !recordsResult.data) {
        throw new Error(recordsResult.message || '积分明细加载失败')
      }

      const rows = recordsResult.data.list || []
      const pointsRecords = rows.map((row: any) => mapRecord(row, todayKey()))
      const totalRecords = Number(recordsResult.data.total) || pointsRecords.length

      this.setData({
        pointsInfo: {
          balance: Number(summaryResult.data.totalBalance) || 0,
          monthlyEarned: Number(summaryResult.data.monthlyEarned) || 0,
          monthlySpent: Number(summaryResult.data.monthlySpent) || 0
        },
        expiryGroups: summaryResult.data.expiryGroups || [],
        pointsRecords,
        totalRecords,
        recordsPage: 1,
        hasMoreRecords: pointsRecords.length < totalRecords,
        checkedIn: hasCheckedInToday(rows, todayKey()),
        loadedOnce: true
      })
    } catch (error: any) {
      console.error('[Points] 加载积分页面失败:', error)
      this.setData({ loadError: true })
      wx.showToast({ title: error?.message || '积分数据加载失败', icon: 'none' })
    } finally {
      this.setData({ loading: false })
    }
  },

  async loadMoreRecords() {
    if (this.data.loadingMoreRecords || !this.data.hasMoreRecords) return
    const nextPage = this.data.recordsPage + 1
    this.setData({ loadingMoreRecords: true })
    try {
      const result = await getPointsRecords(nextPage, RECORD_PAGE_SIZE)
      if (result.code !== 0 || !result.data) {
        throw new Error(result.message || '积分明细加载失败')
      }
      const nextRecords = (result.data.list || []).map((row: any) => mapRecord(row, todayKey()))
      const merged = [...this.data.pointsRecords, ...nextRecords]
        .filter((record, index, list) => list.findIndex(item => item.id === record.id) === index)
      const totalRecords = Number(result.data.total) || merged.length
      this.setData({
        pointsRecords: merged,
        totalRecords,
        recordsPage: nextPage,
        hasMoreRecords: merged.length < totalRecords
      })
    } catch (error: any) {
      console.error('[Points] 加载更多积分明细失败:', error)
      wx.showToast({ title: error?.message || '加载更多失败', icon: 'none' })
    } finally {
      this.setData({ loadingMoreRecords: false })
    }
  },

  async handleCheckin() {
    if (this.data.checkedIn || this.data.checkinLoading) {
      wx.showToast({ title: '今日已签到', icon: 'none' })
      return
    }

    this.setData({ checkinLoading: true })
    try {
      const result = await checkin()
      if (result.code === 0 && result.data) {
        wx.showToast({ title: `签到成功 +${result.data.pointsEarned}积分`, icon: 'success' })
        this.setData({ checkedIn: true })
        await this.loadPointsPage()
      }
    } catch (error: any) {
      const message = error?.message || '签到失败'
      if (message.includes('已签到')) this.setData({ checkedIn: true })
      wx.showToast({ title: message, icon: 'none' })
    } finally {
      this.setData({ checkinLoading: false })
    }
  },

  toggleRules() {
    this.setData({ rulesExpanded: !this.data.rulesExpanded })
  },

  goToMall() {
    wx.navigateTo({ url: '/pages/mall/mall' })
  },

  goToReferral() {
    wx.navigateTo({ url: '/pages/referral/referral' })
  },

  retryLoad() {
    this.loadPointsPage()
  }
})
