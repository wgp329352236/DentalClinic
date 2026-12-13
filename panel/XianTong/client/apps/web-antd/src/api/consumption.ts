import { requestClient } from '#/api/request';

// ============================================================
// 消费管理
// ============================================================

// 消费流水（分页，支持按客户/门店/日期区间筛选）
export async function getConsumptions(params?: any) {
  return requestClient.get('/consumptions', { params });
}

/**
 * 录入消费并完成结算。
 *
 * 后端在同一事务内处理：会员折扣 → 券核销 → 扣钱包余额 → 发消费积分 →
 * 累计消费触发等级升级 → 推荐人首消/持续奖励 → 站内消息，返回值为结算明细。
 */
export async function createConsumption(data: any) {
  return requestClient.post('/consumptions', data);
}

/**
 * 撤销一笔已结算的消费。
 *
 * 后端在同一事务内反向回滚：退还本金/赠送余额、返还历史积分抵扣、扣回消费积分与推荐奖励、
 * 恢复优惠券、预约从「已完成」退回「已确认」、递减累计消费。
 */
export async function revokeConsumption(id: number) {
  return requestClient.post<{
    appointmentRestored: boolean;
    couponRestored: boolean;
    pointsDeducted: number;
    pointsReturned: number;
    recordId: number;
    referralBonusRevoked: number;
    referralPointsRevoked: number;
    refundedBonus: number;
    refundedPrincipal: number;
  }>(`/consumptions/${id}/revoke`);
}
