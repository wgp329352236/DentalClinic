<script lang="ts" setup>
import { Page } from '@vben/common-ui';
import { formatDateTime } from '@vben/utils';

import { Button, message, Modal, Tag } from 'ant-design-vue';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { deleteReferralReward, getReferralRewards } from '#/api/referral';

const rewardTypeMap: Record<string, string> = {
  balance: '余额',
  coupon: '优惠券',
  points: '积分',
};

const stageMap: Record<string, string> = {
  first_consumption: '首次消费',
  manual: '手动发放',
  registration: '注册',
  tier: '阶梯奖励',
};

const statusMap: Record<string, { color: string; text: string }> = {
  granted: { color: 'green', text: '已发放' },
  pending: { color: 'orange', text: '待发放' },
};

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: {
    schema: [
      {
        component: 'Input',
        componentProps: { placeholder: '姓名/手机号/推荐码' },
        fieldName: 'keyword',
        label: '推荐人',
      },
      {
        component: 'Select',
        componentProps: {
          allowClear: true,
          style: 'width: 100%',
          options: [
            { label: '注册', value: 'registration' },
            { label: '首次消费', value: 'first_consumption' },
            { label: '阶梯奖励', value: 'tier' },
            { label: '手动发放', value: 'manual' },
          ],
        },
        fieldName: 'stage',
        label: '发放阶段',
      },
      {
        component: 'Select',
        componentProps: {
          allowClear: true,
          style: 'width: 100%',
          options: [
            { label: '待发放', value: 'pending' },
            { label: '已发放', value: 'granted' },
          ],
        },
        fieldName: 'status',
        label: '状态',
      },
    ],
    submitOnChange: true,
  },
  gridOptions: {
    columns: [
      { field: 'id', title: 'ID', width: 80 },
      { field: 'relationId', title: '关系ID', width: 90 },
      { field: 'referrerName', title: '推荐人', minWidth: 120 },
      { field: 'refereeName', title: '被推荐人', minWidth: 120 },
      {
        field: 'rewardType',
        title: '奖励类型',
        width: 100,
        slots: { default: 'rewardType' },
      },
      { field: 'rewardValue', title: '奖励值', width: 100 },
      {
        field: 'stage',
        title: '发放阶段',
        width: 110,
        slots: { default: 'stage' },
      },
      {
        field: 'status',
        title: '状态',
        width: 100,
        slots: { default: 'status' },
      },
      {
        field: 'grantedAt',
        title: '发放时间',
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
      {
        field: 'action',
        title: '操作',
        width: 90,
        fixed: 'right',
        slots: { default: 'action' },
      },
    ],
    height: 'auto',
    proxyConfig: {
      ajax: {
        query: async ({ page }: any, formValues: any) => {
          const res = await getReferralRewards({
            page: page.currentPage,
            pageSize: page.pageSize,
            ...formValues,
          });
          return { items: res.list, total: res.total };
        },
      },
    },
    pagerConfig: { enabled: true },
    toolbarConfig: { custom: true, refresh: true, search: true, zoom: true },
  },
});

// 仅未发放的记录可删除；已发放的需通过消费撤销或积分/余额调整回收
function onDelete(row: any) {
  Modal.confirm({
    title: '删除推荐奖励记录',
    content: `确定删除该条待发放奖励（推荐人：${row.referrerName}，奖励值：${row.rewardValue}）？`,
    okType: 'danger',
    async onOk() {
      await deleteReferralReward(row.id);
      message.success('删除成功');
      gridApi.query();
    },
  });
}
</script>

<template>
  <Page auto-content-height>
    <Grid table-title="推荐奖励记录">
      <template #rewardType="{ row }">
        {{ rewardTypeMap[row.rewardType] || row.rewardType }}
      </template>
      <template #stage="{ row }">
        {{ stageMap[row.stage] || row.stage }}
      </template>
      <template #status="{ row }">
        <Tag :color="statusMap[row.status]?.color || 'default'">
          {{ statusMap[row.status]?.text || row.status }}
        </Tag>
      </template>
      <template #action="{ row }">
        <Button
          v-if="row.status === 'pending'"
          type="link"
          size="small"
          danger
          @click="onDelete(row)"
        >
          删除
        </Button>
        <span v-else class="opacity-40">-</span>
      </template>
    </Grid>
  </Page>
</template>
