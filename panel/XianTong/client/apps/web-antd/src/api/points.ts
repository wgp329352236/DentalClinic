import { requestClient } from '#/api/request';

// ============================================================
// 积分规则
// ============================================================

// 积分规则列表
export async function getPointsRules() {
  return requestClient.get('/points/rules');
}

// 创建积分规则
export async function createPointsRule(data: any) {
  return requestClient.post('/points/rules', data);
}

// 更新积分规则
export async function updatePointsRule(id: number, data: any) {
  return requestClient.put(`/points/rules/${id}`, data);
}

// 删除积分规则（已被积分流水引用的规则会返回 409，应改为停用）
export async function deletePointsRule(id: number) {
  return requestClient.delete(`/points/rules/${id}`);
}

// ============================================================
// 积分记录
// ============================================================

// 积分记录（按客户聚合，分页以客户为单位）
export async function getPointsUsers(params?: any) {
  return requestClient.get('/points/users', { params });
}

// 积分记录（分页）
export async function getPointsRecords(params?: any) {
  return requestClient.get('/points/records', { params });
}

// ============================================================
// 积分商城（商品配置 + 核销台）
// ============================================================

// 商品列表（含下架商品）
export async function getMallGoods(params?: any) {
  return requestClient.get('/points-mall/goods', { params });
}

// 新增商品
export async function createMallGoods(data: any) {
  return requestClient.post('/points-mall/goods', data);
}

// 编辑商品
export async function updateMallGoods(id: number, data: any) {
  return requestClient.put(`/points-mall/goods/${id}`, data);
}

// 快捷上下架
export async function updateMallGoodsStatus(id: number, status: number) {
  return requestClient.put(`/points-mall/goods/${id}/status`, { status });
}

// 删除商品（已被兑换订单引用时后端返回 409，应改为下架）
export async function deleteMallGoods(id: number) {
  return requestClient.delete(`/points-mall/goods/${id}`);
}

// 待核销兑换订单（分页）
export async function getMallPendingOrders(params?: any) {
  return requestClient.get('/points-mall/pending-orders', { params });
}

// 核销兑换订单
export async function redeemMallOrder(redeemCode: string) {
  return requestClient.post('/points-mall/redeem', { redeemCode });
}
