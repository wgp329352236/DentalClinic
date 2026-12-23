import { requestClient } from '#/api/request';

// ============================================================
// 医生排班
// ============================================================

// 排班列表（后端要求必须带 doctorId）
export async function getSchedules(params: { doctorId: number }) {
  return requestClient.get('/schedules', { params });
}

// 排班总览：范围内全部在职医生（含医生信息）及其排班
export async function getScheduleOverview() {
  return requestClient.get('/schedules/overview');
}

// 创建排班
export async function createSchedule(data: any) {
  return requestClient.post('/schedules', data);
}

// 批量创建排班：一次为多个星期写入同一时间段（后端单事务，冲突整体回滚）
export async function createSchedulesBatch(data: any) {
  return requestClient.post('/schedules/batch', data);
}

// 编辑排班
export async function updateSchedule(id: number, data: any) {
  return requestClient.put(`/schedules/${id}`, data);
}

// 删除排班
export async function deleteSchedule(id: number) {
  return requestClient.delete(`/schedules/${id}`);
}
