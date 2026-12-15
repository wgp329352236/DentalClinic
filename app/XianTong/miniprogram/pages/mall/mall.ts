// pages/mall/mall.ts
import { exchangePointsGoods, getMyExchangeOrders, getPointsBalance, getPointsGoods } from '../../utils/api'
import { checkLogin } from '../../utils/auth'
import { resolveFileUrl } from '../../utils/util'
import type { ExchangeOrder, PointsGoods } from '../../types'

type GoodsFilter = 'all' | 'service' | 'item'
type MallTab = 'goods' | 'orders'

interface GoodsView extends PointsGoods {
  coverImageResolved: string
  typeText: string
  stockText: string
  canAfford: boolean
  isSoldOut: boolean
  actionText: string
}

interface OrderView extends ExchangeOrder {
  statusText: string
  statusClass: string
  createdAtText: string
}

interface FilterOption {
  key: GoodsFilter
  name: string
  count: number
}

function formatDateTime(value?: string) {
  if (!value) return ''
  const normalized = value.replace(/-/g, '.').replace('T', ' ')
  return normalized.length > 16 ? normalized.slice(0, 16) : normalized
}

function mapGoods(rawGoods: any[], pointsBalance: number): GoodsView[] {
  return rawGoods.map((g: any) => {
    const pointsPrice = Number(g.pointsPrice) || 0
    const parsedStock = Number(g.remainingStock)
    const remainingStock = Number.isFinite(parsedStock) ? parsedStock : -1
    const isSoldOut = remainingStock === 0
    const canAfford = pointsBalance >= pointsPrice
    return {
      id: Number(g.id),
      name: g.name,
      goodsType: g.goodsType,
      pointsPrice,
      coverImage: g.coverImage,
      coverImageResolved: resolveFileUrl(g.coverImage || ''),
      description: g.description,
      remainingStock,
      sortOrder: g.sortOrder,
      typeText: g.goodsType === 'service' ? '到店服务' : '实物自提',
      stockText: remainingStock < 0 ? '库存充足' : isSoldOut ? '已售罄' : `仅剩 ${remainingStock} 件`,
      canAfford,
      isSoldOut,
      actionText: isSoldOut ? '已售罄' : canAfford ? '立即兑换' : '积分不足'
    }
  })
}

function filterGoods(goods: GoodsView[], filter: GoodsFilter) {
  if (filter === 'all') return goods
  return goods.filter(item => item.goodsType === filter)
}

Page({
  data: {
    activeTab: 'goods' as MallTab,
    pointsBalance: 0,
    balanceLoaded: false,
    goods: [] as GoodsView[],
    visibleGoods: [] as GoodsView[],
    orders: [] as OrderView[],
    filterOptions: [
      { key: 'all', name: '全部', count: 0 },
      { key: 'service', name: '到店服务', count: 0 },
      { key: 'item', name: '实物商品', count: 0 }
    ] as FilterOption[],
    activeFilter: 'all' as GoodsFilter,
    goodsCount: 0,
    ordersCount: 0,
    loading: false,
    loadError: false,
    exchangingId: null as number | null,
    loadedOnce: false
  },

  onLoad() {
    if (!checkLogin()) return
    this.loadGoodsPage()
  },

  onShow() {
    if (!this.data.loadedOnce || !getApp<IAppOption>().globalData.token) return
    if (this.data.activeTab === 'orders') this.loadOrders()
    else this.loadGoodsPage()
  },

  onPullDownRefresh() {
    const task = this.data.activeTab === 'orders' ? this.loadOrders() : this.loadGoodsPage()
    task.finally(() => wx.stopPullDownRefresh())
  },

  onTabChange(e: any) {
    const tab: MallTab = e.currentTarget.dataset.tab === 'orders' ? 'orders' : 'goods'
    if (tab === this.data.activeTab) return
    this.setData({ activeTab: tab, loadError: false })
    if (tab === 'goods') this.loadGoodsPage()
    else this.loadOrders()
  },

  onFilterChange(e: any) {
    const key: GoodsFilter = e.currentTarget.dataset.filter
    if (!key || key === this.data.activeFilter) return
    this.setData({
      activeFilter: key,
      visibleGoods: filterGoods(this.data.goods, key)
    })
  },

  async loadBalance() {
    try {
      const result = await getPointsBalance()
      if (result.code === 0 && result.data) {
        const pointsBalance = Number(result.data.totalBalance) || 0
        this.setData({ pointsBalance, balanceLoaded: true })
        return pointsBalance
      }
    } catch (error) {
      console.warn('[Mall] 加载积分余额失败:', error)
    }
    return this.data.pointsBalance
  },

  async loadGoodsPage() {
    this.setData({ loading: true, loadError: false })
    try {
      const pointsBalance = await this.loadBalance()
      const result = await getPointsGoods()
      if (result.code !== 0 || !Array.isArray(result.data)) {
        throw new Error(result.message || '加载积分商品失败')
      }
      const goods = mapGoods(result.data, pointsBalance)
      const filterOptions: FilterOption[] = [
        { key: 'all', name: '全部', count: goods.length },
        { key: 'service', name: '到店服务', count: goods.filter(item => item.goodsType === 'service').length },
        { key: 'item', name: '实物商品', count: goods.filter(item => item.goodsType === 'item').length }
      ]
      this.setData({
        goods,
        goodsCount: goods.length,
        visibleGoods: filterGoods(goods, this.data.activeFilter),
        filterOptions,
        loadedOnce: true
      })
    } catch (error) {
      console.warn('[Mall] 加载商品失败:', error)
      this.setData({ loadError: true })
      wx.showToast({ title: '积分商品加载失败', icon: 'none' })
    } finally {
      this.setData({ loading: false })
    }
  },

  async loadOrders() {
    this.setData({ loading: true, loadError: false })
    try {
      const result = await getMyExchangeOrders()
      if (result.code !== 0 || !Array.isArray(result.data)) {
        throw new Error(result.message || '加载兑换记录失败')
      }
      const orders: OrderView[] = result.data.map((o: any) => ({
        id: Number(o.id),
        goodsId: Number(o.goodsId),
        goodsName: o.goodsName,
        pointsCost: Number(o.pointsCost) || 0,
        redeemCode: o.redeemCode,
        status: o.status,
        statusText: o.status === 'unused' ? '待核销' : '已核销',
        statusClass: o.status === 'unused' ? 'unused' : 'used',
        redeemedAt: o.redeemedAt,
        createdAt: o.createdAt,
        createdAtText: formatDateTime(o.redeemedAt || o.createdAt)
      }))
      this.setData({ orders, ordersCount: orders.length, loadedOnce: true })
    } catch (error) {
      console.warn('[Mall] 加载兑换记录失败:', error)
      this.setData({ loadError: true })
      wx.showToast({ title: '兑换记录加载失败', icon: 'none' })
    } finally {
      this.setData({ loading: false })
    }
  },

  // 兑换商品
  onExchange(e: any) {
    if (this.data.exchangingId) return
    const goodsId = Number(e.currentTarget.dataset.id)
    const goods = this.data.goods.find(item => item.id === goodsId)
    if (!goods) return
    if (goods.isSoldOut) {
      wx.showToast({ title: '该商品已售罄', icon: 'none' })
      return
    }
    if (!goods.canAfford) {
      wx.showToast({ title: `还差 ${goods.pointsPrice - this.data.pointsBalance} 积分`, icon: 'none' })
      return
    }
    wx.showModal({
      title: '确认兑换',
      content: `将使用 ${goods.pointsPrice} 积分兑换「${goods.name}」\n兑换后请凭核销码到店使用`,
      confirmText: '确认兑换',
      success: async (res) => {
        if (!res.confirm) return
        this.setData({ exchangingId: goodsId })
        try {
          const result = await exchangePointsGoods(goodsId)
          if (result.code === 0 && result.data) {
            const code = result.data.redeemCode
            wx.showModal({
              title: '兑换成功',
              content: `核销码：${code}\n请凭此码到店使用，可在「兑换记录」中再次查看`,
              confirmText: '复制核销码',
              cancelText: '查看记录',
              success: (modalRes) => {
                if (modalRes.confirm) {
                  wx.setClipboardData({ data: code })
                } else if (modalRes.cancel) {
                  this.setData({ activeTab: 'orders' })
                  this.loadOrders()
                }
              }
            })
            this.loadGoodsPage()
          } else {
            wx.showToast({ title: result.message || '兑换失败', icon: 'none' })
          }
        } catch (error: any) {
          const msg = error?.message || error?.errMsg || '兑换失败'
          wx.showToast({ title: msg, icon: 'none' })
        } finally {
          this.setData({ exchangingId: null })
        }
      }
    })
  },

  copyRedeemCode(e: any) {
    const code = String(e.currentTarget.dataset.code || '')
    if (!code) return
    wx.setClipboardData({
      data: code,
      success: () => wx.showToast({ title: '核销码已复制', icon: 'success' })
    })
  },

  // 封面加载失败（图片被删、域名未配置或网络异常）时回落类型图标，避免卡片整块裂图
  onCoverError(e: any) {
    const id = Number(e.currentTarget.dataset.id)
    if (!Number.isFinite(id)) return
    const goods = this.data.goods.map(item =>
      item.id === id ? { ...item, coverImage: '', coverImageResolved: '' } : item
    )
    this.setData({
      goods,
      visibleGoods: filterGoods(goods, this.data.activeFilter)
    })
  },

  goToPoints() {
    wx.navigateTo({ url: '/pages/points/points' })
  },

  goToReferral() {
    wx.navigateTo({ url: '/pages/referral/referral' })
  },

  retryLoad() {
    if (this.data.activeTab === 'orders') this.loadOrders()
    else this.loadGoodsPage()
  }
})
