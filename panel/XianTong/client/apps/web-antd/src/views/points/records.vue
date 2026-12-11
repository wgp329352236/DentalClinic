<script lang="ts" setup>
import { Page } from '@vben/common-ui';
import { formatDateTime } from '@vben/utils';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { getPointsRecords } from '#/api/points';

// 来源中文化选项：value 与后端积分流水 source_type 口径一致
const sourceOptions = [
  { label: '消费积分', value: 'consumption' },
  { label: '充值积分', value: 'recharge' },
  { label: '每日签到', value: 'checkin' },
  { label: '完善资料', value: 'profile_complete' },
  { label: '就诊评价', value: 'review' },
  { label: '推荐注册奖励', value: 'referral_registration' },
  { label: '手动发放推荐奖励', value: 'referral_manual_reward' },
  { label: '推荐奖励扣回', value: 'referral_revoke' },
  { label: '积分兑换', value: 'points_exchange' },
  { label: '积分抵扣', value: 'points_deduct' },
  { label: '积分抵扣返还', value: 'points_revoke' },
  { label: '消费撤销扣回', value: 'consumption_revoke' },
  { label: '积分过期', value: 'points_expired' },
  { label: '管理员调整', value: 'admin_adjust' },
  { label: '档案合并', value: 'merge' },
];

const [Grid] = useVbenVxeGrid({
  formOptions: {
    schema: [
      {
        component: 'Input',
        componentProps: {
          allowClear: true,
          placeholder: '姓名/手机号/用户ID',
        },
        fieldName: 'keyword',
        label: '用户',
      },
      {
        component: 'Select',
        componentProps: {
          allowClear: true,
          options: sourceOptions,
          placeholder: '全部来源',
        },
        fieldName: 'sourceType',
        label: '来源',
      },
      {
        component: 'RangePicker',
        componentProps: { style: 'width: 100%', valueFormat: 'YYYY-MM-DD' },
        fieldName: 'dateRange',
        label: '时间范围',
      },
    ],
    submitOnChange: true,
  },
  gridOptions: {
    columns: [
      { field: 'id', title: 'ID', width: 80 },
      {
        field: 'userName',
        title: '用户姓名',
        width: 110,
        formatter: ({ cellValue, row }: any) =>
          cellValue || `用户${row.userId}`,
      },
      {
        field: 'userPhone',
        title: '手机号',
        width: 130,
        formatter: ({ cellValue }: { cellValue: string }) => cellValue || '-',
      },
      {
        field: 'changeAmount',
        title: '变动积分',
        width: 100,
        slots: { default: 'change' },
      },
      { field: 'balanceAfter', title: '变动后余额', width: 110 },
      { field: 'sourceLabel', title: '来源', width: 150 },
      { field: 'description', title: '描述', minWidth: 160 },
      {
        field: 'expiresAt',
        title: '过期时间',
        minWidth: 170,
        formatter: ({ cellValue }: { cellValue: string }) =>
          formatDateTime(cellValue),
      },
      {
        field: 'createdAt',
        title: '创建时间',
        minWidth: 170,
        formatter: ({ cellValue }: { cellValue: string }) =>
          formatDateTime(cellValue),
      },
    ],
    height: 'auto',
    proxyConfig: {
      ajax: {
        query: async ({ page }: any, formValues: any) => {
          const [startDate, endDate] = formValues?.dateRange ?? [];
          const res = await getPointsRecords({
            page: page.currentPage,
            pageSize: page.pageSize,
            keyword: formValues?.keyword?.trim() || undefined,
            sourceType: formValues?.sourceType || undefined,
            startDate,
            endDate,
          });
          return { items: res.list, total: res.total };
        },
      },
    },
    pagerConfig: { enabled: true },
    toolbarConfig: { custom: true, refresh: true, search: true, zoom: true },
  },
});
</script>

<template>
  <Page auto-content-height>
    <Grid table-title="积分记录">
      <template #change="{ row }">
        <span
          :class="row.changeAmount >= 0 ? 'text-green-600' : 'text-red-500'"
        >
          {{ row.changeAmount >= 0 ? '+' : '' }}{{ row.changeAmount }}
        </span>
      </template>
    </Grid>
  </Page>
</template>
