// pages/referral/referral.ts
import {
  getReferralCode,
  getReferralQrCode,
  getReferralRecords
} from '../../utils/api'
import type { ReferralInfo, ReferralReward } from '../../types'
import { resolveFileUrl } from '../../utils/util'

function rewardPoints(value?: number | null) {
  return typeof value === 'number' && value > 0 ? value : undefined
}

function formatRewardDate(value?: string) {
  if (!value) return ''
  const normalized = value.replace(/-/g, '.').replace('T', ' ')
  return normalized.length > 16 ? normalized.slice(0, 16) : normalized
}

interface ReferralRewardView extends ReferralReward {
  typeText: string
  typeIcon: string
  rewardText: string
  statusText: string
  dateText: string
}

Page({
  data: {
    referralInfo: null as ReferralInfo | null,
    visibleRewards: [] as ReferralRewardView[],
    totalRewardCount: 0,
    showAllRewards: false,
    rulesExpanded: false,
    loading: false,
    loadError: false
  },

  onLoad() {
    this.loadReferralInfo()
  },

  onPullDownRefresh() {
    this.loadReferralInfo().finally(() => wx.stopPullDownRefresh())
  },

  // 加载推荐信息（GET /referral/code + GET /referral/records，映射后端字段）
  async loadReferralInfo() {
    this.setData({ loading: true, loadError: false })
    try {
      const [codeRes, recordsRes, qrRes] = await Promise.all([
        getReferralCode(),
        getReferralRecords(),
        getReferralQrCode().catch(() => null)
      ])

      if (codeRes.code !== 0 || !codeRes.data) {
        throw new Error(codeRes.message || '加载推荐信息失败')
      }

      const records = recordsRes.code === 0 && recordsRes.data ? recordsRes.data : null
      const rewards: ReferralRewardView[] = []
      const typeMeta: Record<string, { typeText: string; typeIcon: string }> = {
        registration: { typeText: '注册奖励', typeIcon: '🎁' },
        first_consumption: { typeText: '首消奖励', typeIcon: '💰' },
        ongoing: { typeText: '持续奖励', typeIcon: '📈' },
        tier: { typeText: '阶梯奖励', typeIcon: '🏆' }
      }
      const toView = (reward: any, person?: string): ReferralRewardView => {
        const meta = typeMeta[reward.type] || { typeText: '推荐奖励', typeIcon: '✨' }
        let rewardText = '奖励已到账'
        if (reward.rewardType === 'points') rewardText = `+${reward.rewardValue || 0} 积分`
        if (reward.rewardType === 'balance') rewardText = `+¥${reward.rewardValue || 0} 余额`
        if (reward.rewardType === 'points_balance') rewardText = '积分 + 余额已到账'
        return {
          id: reward.id,
          type: reward.type,
          rewardType: reward.rewardType,
          rewardValue: reward.rewardValue,
          points: reward.rewardType === 'points' ? rewardPoints(reward.rewardValue) : undefined,
          balance: reward.rewardType === 'balance' ? rewardPoints(reward.rewardValue) : undefined,
          status: reward.status,
          referredPerson: person,
          createdAt: reward.createdAt,
          ...meta,
          rewardText,
          statusText: reward.status === 'issued' ? '已到账' : '待发放',
          dateText: formatRewardDate(reward.createdAt)
        }
      }

      for (const record of records?.list || []) {
        for (const reward of record.rewards || []) {
          rewards.push(toView(reward, record.refereeName))
        }
      }
      for (const reward of records?.tierRewards || []) {
        rewards.push(toView(reward))
      }

      const referralInfo: ReferralInfo = {
        referralCode: codeRes.data.referralCode,
        referralLink: codeRes.data.shareLink,
        totalReferrals: records?.total || 0,
        monthlyReferrals: records?.monthlyCount || 0,
        pointsGranted: records?.summary?.pointsGranted || 0,
        balanceGranted: records?.summary?.balanceGranted || 0,
        pendingRewards: records?.summary?.pendingCount || 0,
        qrcodeImage:
          qrRes?.code === 0 && qrRes.data?.available
            ? qrRes.data.qrcodeImageBase64
            : undefined,
        qrcodeTip:
          qrRes?.code === 0 && qrRes.data?.available
            ? undefined
            : qrRes?.data?.message || '当前环境暂无法生成小程序码',
        rewards
      }
      this.setData({
        referralInfo,
        totalRewardCount: rewards.length,
        visibleRewards: rewards.slice(0, this.data.showAllRewards ? rewards.length : 4)
      })
    } catch (error) {
      console.error('加载推荐信息失败:', error)
      this.setData({ loadError: true })
      wx.showToast({ title: '加载推荐信息失败', icon: 'none' })
    } finally {
      this.setData({ loading: false })
    }
  },

  copyCode() {
    const code = this.data.referralInfo?.referralCode
    if (!code) return
    wx.setClipboardData({
      data: code,
      success: () => wx.showToast({ title: '推荐码已复制', icon: 'success' })
    })
  },

  // 复制链接
  copyLink() {
    const link = this.data.referralInfo?.referralLink
    if (!link) return
    wx.setClipboardData({
      data: link,
      success: () => wx.showToast({ title: '邀请链接已复制', icon: 'success' })
    })
  },

  toggleRules() {
    this.setData({ rulesExpanded: !this.data.rulesExpanded })
  },

  toggleRewards() {
    const rewards = (this.data.referralInfo?.rewards || []) as ReferralRewardView[]
    const showAllRewards = !this.data.showAllRewards
    this.setData({
      showAllRewards,
      visibleRewards: showAllRewards ? rewards : rewards.slice(0, 4)
    })
  },

  retryLoad() {
    this.loadReferralInfo()
  },

  // 分享小程序
  onShareAppMessage() {
    const referralCode = this.data.referralInfo?.referralCode
    return {
      title: '邀请你一起守护口腔健康，注册可领新人好礼',
      path: `/pages/index/index?ref=${referralCode || ''}`,
      imageUrl: resolveFileUrl('/api/v1/files/seed-banner-newcomer.jpg')
    }
  }
})
