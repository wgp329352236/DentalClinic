// pages/wallet/wallet.ts
import {
  getWalletDetails,
  getConsumptionStatistics,
  getConsumptionRecords
} from '../../utils/api'
import { checkLogin } from '../../utils/auth'
import type { Wallet, RechargeRecord } from '../../types'
import type { ConsumptionRecord } from '../../utils/api'

/** 兼容 iOS：带空格的日期字符串转成可排序时间戳 */
const toTimestamp = (value: string): number => {
  const normalized = value.includes('T') ? value : value.replace(/-/g, '/')
  const timestamp = new Date(normalized).getTime()
  return Number.isFinite(timestamp) ? timestamp : 0
}

Page({
  data: {
    wallet: null as Wallet | null,
    rechargeRecords: [] as RechargeRecord[],
    consumptionRecords: [] as ConsumptionRecord[],
    activeTab: 'recharge', // recharge | consumption
    loading: false,
    loadedOnce: false,
    loadError: false,
    loadErrorMessage: '钱包信息加载失败，请稍后重试',
    skeletonRows: [1, 2, 3]
  },

  onLoad() {
    if (!this.checkLogin()) return
  },

  onShow() {
    // 每次回到钱包页都刷新，确保充值、消费记录及余额均为最新状态
    if (!this.checkLogin()) return
    this.loadWallet()
  },

  // 校验登录态：未登录时回首页引导登录（避免请求未认证接口触发 MiniProgramError）
  checkLogin(): boolean {
    return checkLogin()
  },

  // 并行加载钱包详情、消费统计和消费记录（充值与消费均由门店在管理端录入）
  async loadWallet() {
    if (this.data.loading) return
    this.setData({ loading: true, loadError: false })

    try {
      const [walletResult, statsResult, recordsResult] = await Promise.all([
        getWalletDetails(),
        getConsumptionStatistics().catch((error: any) => {
          console.warn('[Wallet] 加载消费统计失败:', error?.errMsg || error?.message || error)
          return null
        }),
        getConsumptionRecords({ page: 1, pageSize: 20 }).catch((error: any) => {
          console.warn('[Wallet] 加载消费记录失败:', error?.errMsg || error?.message || error)
          return null
        })
      ])

      if (walletResult.code !== 0 || !walletResult.data) {
        this.setData({
          loadError: true,
          loadErrorMessage: walletResult.message || '钱包信息加载失败，请稍后重试'
        })
        return
      }

      const detail = walletResult.data
      const stats = statsResult?.code === 0 ? statsResult.data : null

      // 充值记录按时间倒序展示；后端返回顺序不保证时也能稳定看到最新记录。
      const rechargeRecords = (detail.rechargeHistory || [])
        .map((r: any) => ({
          id: r.id,
          amount: r.amount,
          giftedAmount: r.bonusAmount,
          payMethod: (r.paymentMethod || 'wechat') as RechargeRecord['payMethod'],
          status: r.status,
          createdAt: r.createdAt
        }))
        .sort((left: RechargeRecord, right: RechargeRecord) => {
          return toTimestamp(right.createdAt) - toTimestamp(left.createdAt) || right.id - left.id
        })

      const totalBalance = detail.totalBalance ?? (detail.balance + detail.bonusBalance)

      this.setData({
        wallet: {
          balance: detail.balance,
          giftedBalance: detail.bonusBalance,
          totalBalance,
          monthlySpent: stats?.monthAmount ?? this.data.wallet?.monthlySpent ?? null,
          totalSpent: stats?.totalAmount ?? this.data.wallet?.totalSpent ?? null
        },
        rechargeRecords,
        consumptionRecords: recordsResult?.code === 0 && recordsResult.data
          ? recordsResult.data.list || []
          : this.data.consumptionRecords,
        loadedOnce: true,
        loadError: false
      })
    } catch (error: any) {
      // 未登录/过期等认证错误由 request.ts 统一处理（跳回首页），这里兜底避免未捕获异常
      console.warn('[Wallet] 加载钱包失败:', error?.errMsg || error?.message || error)
      this.setData({ loadError: true, loadErrorMessage: '钱包信息加载失败，请稍后重试' })
    } finally {
      this.setData({ loading: false })
    }
  },

  onTabChange(e: any) {
    const tab = String(e.currentTarget.dataset.tab || '')
    if (tab === 'recharge' || tab === 'consumption') {
      this.setData({ activeTab: tab })
    }
  }
})
