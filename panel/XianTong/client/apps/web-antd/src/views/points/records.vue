<script lang="ts" setup>
import { ref } from 'vue';

import { Page } from '@vben/common-ui';
import { formatDateTime } from '@vben/utils';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { getPointsUsers } from '#/api/points';

import PointsRecordsExpand from './records-expand.vue';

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

// 展开明细与主表汇总用同一套筛选条件，筛选变化时通过 key 重新加载
const activeFilters = ref<{
  endDate?: string;
  sourceType?: string;
  startDate?: string;
}>({});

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
      { type: 'expand', width: 50, slots: { content: 'expand' } },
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
      { field: 'currentBalance', title: '当前积分余额', width: 120 },
      {
        field: 'totalEarned',
        title: '累计获得',
        width: 100,
        slots: { default: 'earned' },
      },
      {
        field: 'totalSpent',
        title: '累计消耗',
        width: 100,
        slots: { default: 'spent' },
      },
      { field: 'recordCount', title: '流水条数', width: 100 },
      {
        field: 'lastChangeAt',
        title: '最近变动',
        minWidth: 170,
        formatter: ({ cellValue }: { cellValue: string }) =>
          cellValue ? formatDateTime(cellValue) : '-',
      },
    ],
    height: 'auto',
    rowConfig: { keyField: 'userId' },
    proxyConfig: {
      ajax: {
        query: async ({ page }: any, formValues: any) => {
          const [startDate, endDate] = formValues?.dateRange ?? [];
          const sourceType = formValues?.sourceType || undefined;
          // 展开明细复用这组条件，保证汇总条数与明细一致
          activeFilters.value = { startDate, endDate, sourceType };
          const res = await getPointsUsers({
            page: page.currentPage,
            pageSize: page.pageSize,
            keyword: formValues?.keyword?.trim() || undefined,
            sourceType,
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
      <template #earned="{ row }">
        <span v-if="row.totalEarned > 0" class="text-green-600">
          +{{ row.totalEarned }}
        </span>
        <span v-else class="text-gray-400">0</span>
      </template>
      <template #spent="{ row }">
        <span v-if="row.totalSpent > 0" class="text-red-500">
          -{{ row.totalSpent }}
        </span>
        <span v-else class="text-gray-400">0</span>
      </template>
      <template #expand="{ row }">
        <PointsRecordsExpand
          :key="`${row.userId}-${activeFilters.sourceType}-${activeFilters.startDate}-${activeFilters.endDate}`"
          :user-id="row.userId"
          :source-type="activeFilters.sourceType"
          :start-date="activeFilters.startDate"
          :end-date="activeFilters.endDate"
        />
      </template>
    </Grid>
  </Page>
</template>
