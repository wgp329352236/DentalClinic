import { requestClient } from '#/api/request';

export interface CouponTemplate {
  id: number;
  name: string;
  couponType: 'cash' | 'discount' | 'service' | string;
  faceValue: number;
  minConsumption: number;
  applicableDepartments?: null | string;
  validFrom: string;
  validTo: string;
  totalQuantity: number;
  issuedQuantity: number;
  usedQuantity: number;
  version: number;
  status: number;
}

export interface CouponIssueRule {
  id: number;
  scene: string;
  templateId: number;
  templateName: string;
  beneficiaryType: 'event_user' | 'referrer' | string;
  triggerType: 'event' | 'schedule' | string;
  repeatType: 'annual' | 'event' | 'rolling' | string;
  advanceDays: number;
  minMemberLevelCode?: null | number;
  inactivityDays?: null | number;
  couponValidDays?: null | number;
  quantity: number;
  perUserLimit: number;
  enabled: number;
  validFrom?: null | string;
  validTo?: null | string;
  version: number;
}

export interface CouponStatistics {
  totalTemplates: number;
  totalIssued: number;
  totalUsed: number;
  totalRemaining: number;
  usageRate: number;
}

// ============================================================
// 优惠券模板管理
// ============================================================
export async function getCouponTemplates() {
  return requestClient.get<CouponTemplate[]>('/coupons/templates');
}

export async function createCouponTemplate(data: any) {
  return requestClient.post('/coupons/templates', data);
}

export async function updateCouponTemplate(id: number, data: any) {
  return requestClient.put(`/coupons/templates/${id}`, data);
}

export async function deleteCouponTemplate(id: number) {
  return requestClient.delete(`/coupons/templates/${id}`);
}

// ============================================================
// 自动发券规则
// ============================================================
export async function getCouponIssueRules() {
  return requestClient.get<CouponIssueRule[]>('/coupons/issue-rules');
}

export async function getCouponMemberLevels() {
  return requestClient.get<{ levelCode: number; levelName: string }[]>(
    '/coupons/member-levels',
  );
}

export async function createCouponIssueRule(data: any) {
  return requestClient.post('/coupons/issue-rules', data);
}

export async function updateCouponIssueRule(id: number, data: any) {
  return requestClient.put(`/coupons/issue-rules/${id}`, data);
}

export async function deleteCouponIssueRule(id: number) {
  return requestClient.delete(`/coupons/issue-rules/${id}`);
}

/**
 * 获取推广二维码。
 *
 * mode=miniprogram_code：微信小程序码（图片 base64，扫码直达小程序）；
 * mode=plain_text：未配置微信凭证，payload 为 promo=<templateId>，前端 qrcode 生成普通二维码。
 */
export async function getCouponPromoQr(id: number) {
  return requestClient.get<{
    faceValue: number;
    hint: string;
    imageBase64?: string;
    mode: 'miniprogram_code' | 'plain_text';
    name: string;
    payload?: string;
  }>(`/coupons/${id}/promo-qr`);
}

// ============================================================
// 优惠券发放与核销
// ============================================================
export async function grantCoupons(data: any) {
  return requestClient.post<{ failedUsers?: number[]; successCount: number }>(
    '/coupons/grant',
    data,
  );
}

export async function scanRedeemCoupon(data: any) {
  return requestClient.post<{ couponName: string; faceValue: number }>(
    '/coupons/scan-redeem',
    data,
  );
}

/**
 * 撤销一张未使用的已发放优惠券。
 *
 * 后端会同步回退模板的已发放数量；已核销的券不允许撤销（需走消费撤销）。
 */
export async function revokeCouponRecord(id: number) {
  return requestClient.post(`/coupons/user-coupons/${id}/revoke`);
}

// ============================================================
// 优惠券记录与统计
// ============================================================
export async function getCouponRecords(params: any) {
  return requestClient.get('/coupons/records', { params });
}

export async function getCouponStatistics(params?: any) {
  return requestClient.get<CouponStatistics>('/coupons/statistics', { params });
}
