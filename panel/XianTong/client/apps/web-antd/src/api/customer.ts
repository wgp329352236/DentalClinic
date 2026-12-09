import { requestClient } from '#/api/request';

// ============================================================
// 客户管理
// ============================================================

// 客户列表（传 page/pageSize 则分页，不传返回全量供下拉选择器使用）
export async function getCustomers(params?: any) {
  return requestClient.get('/customers', { params });
}

// 客户详情（含钱包与会员等级）
export async function getCustomerDetail(id: number) {
  return requestClient.get(`/customers/${id}`);
}

// 更新客户备注
export async function updateCustomerRemark(id: number, remark: string) {
  return requestClient.put(`/customers/${id}/remark`, { remark });
}

// 门店前台为到店客户建档（openid 由服务端占位，客户日后用同手机号登录会自动认领该档案）
export async function createCustomer(data: any) {
  return requestClient.post('/customers', data);
}

// 编辑客户资料（phone 传空串表示清除手机号，不传表示不修改）
export async function updateCustomerProfile(id: number, data: any) {
  return requestClient.put(`/customers/${id}/profile`, data);
}

// 调整余额（reason 必填，后端写入资金流水；返回调整后的余额与版本号）
export async function adjustWallet(id: number, data: any) {
  return requestClient.put(`/customers/${id}/wallet`, data);
}

// 调整会员等级
export async function adjustLevel(id: number, data: any) {
  return requestClient.put(`/customers/${id}/level`, data);
}

// 调整积分
export async function adjustPoints(id: number, data: any) {
  return requestClient.put(`/customers/${id}/points`, data);
}

// 合并客户档案：把 sourceId 的档案并入 id（保留档案）后删除它，不可撤销
export async function mergeCustomers(id: number, data: any) {
  return requestClient.post(`/customers/${id}/merge`, data);
}

// 删除客户：空档案物理删除，有业务记录的逻辑删除（余额/积分/预约/券未清时后端会拒绝）
export async function deleteCustomer(id: number) {
  return requestClient.delete(`/customers/${id}`);
}
