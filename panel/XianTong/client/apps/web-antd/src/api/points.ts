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
