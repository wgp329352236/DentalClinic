import type { Coupon } from '../types'

/** 兼容后端模板字段与旧版页面字段，所有优惠券页面统一走此映射。 */
export interface CouponApiRecord {
  id?: number | string
  couponCode?: string
  templateName?: string
  name?: string
  faceValue?: number | string
  amount?: number | string
  minConsumption?: number | string
  minAmount?: number | string
  couponType?: string
  scope?: string
  validFrom?: string
  validTo?: string
  status?: string
}

export interface CouponView extends Coupon {
  amountText: string
  thresholdText: string
  scopeText: string
  validToText: string
  statusText: string
  statusCls: string
}

function toNumber(value: number | string | undefined): number {
  const result = Number(value)
  return Number.isFinite(result) ? result : 0
}

export function formatCouponMoney(value: number | string | undefined): string {
  const amount = toNumber(value)
  return Number.isInteger(amount)
    ? String(amount)
    : amount.toFixed(2).replace(/0$/, '')
}

function normalizeStatus(value: string | undefined): Coupon['status'] {
  if (value === 'used') return 'used'
  if (value === 'expired') return 'expired'
  return 'unused'
}

export function toCouponView(raw: CouponApiRecord): CouponView {
  const amount = toNumber(raw.faceValue ?? raw.amount)
  const minAmount = toNumber(raw.minConsumption ?? raw.minAmount)
  const scope = raw.couponType || raw.scope || '全项目通用'
  const status = normalizeStatus(raw.status)
  const statusText = status === 'unused' ? '未使用' : status === 'used' ? '已使用' : '已过期'
  const statusCls = status === 'unused' ? 'badge-success' : status === 'used' ? 'badge-default' : 'badge-danger'

  return {
    id: toNumber(raw.id),
    couponCode: raw.couponCode || '',
    name: raw.templateName || raw.name || '优惠券',
    amount,
    minAmount,
    scope,
    validFrom: raw.validFrom || '',
    validTo: raw.validTo || '',
    status,
    amountText: formatCouponMoney(amount),
    thresholdText: minAmount > 0 ? `满 ¥${formatCouponMoney(minAmount)} 可用` : '无门槛',
    scopeText: `适用范围：${scope}`,
    validToText: raw.validTo ? `有效期至 ${raw.validTo}` : '长期有效',
    statusText,
    statusCls
  }
}
