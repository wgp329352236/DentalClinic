<script lang="ts" setup>
import { Page, useVbenModal } from '@vben/common-ui';
import { Plus } from '@vben/icons';
import { formatDateTime } from '@vben/utils';

import { Button, message, Modal, Tag } from 'ant-design-vue';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { getClinics } from '#/api/clinic';
import { getConsumptions, revokeConsumption } from '#/api/consumption';

import ConsumptionCreateModal from './create-modal.vue';
import ConsumptionDetailModal from './detail-modal.vue';
import ConsumptionResultModal from './result-modal.vue';

const statusMap: Record<string, { color: string; text: string }> = {
  failed: { color: 'red', text: '失败' },
  refunded: { color: 'orange', text: '已退款' },
  revoked: { color: 'default', text: '已撤销' },
  success: { color: 'green', text: '已完成' },
};

const [CreateModal, createModalApi] = useVbenModal({
  connectedComponent: ConsumptionCreateModal,
  destroyOnClose: true,
});

const [ResultModal, resultModalApi] = useVbenModal({
  connectedComponent: ConsumptionResultModal,
  destroyOnClose: true,
});

const [DetailModal, detailModalApi] = useVbenModal({
  connectedComponent: ConsumptionDetailModal,
  destroyOnClose: true,
});

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: {
    schema: [
      {
        component: 'Input',
        componentProps: { allowClear: true, placeholder: '客户ID' },
        fieldName: 'userId',
        label: '客户ID',
      },
      {
        component: 'ApiSelect',
        componentProps: {
          allowClear: true,
          api: getClinics,
          labelField: 'name',
          placeholder: '全部门诊',
          style: 'width: 100%',
          valueField: 'id',
        },
        fieldName: 'clinicId',
        label: '门诊',
      },
      {
        component: 'RangePicker',
        componentProps: { style: 'width: 100%', valueFormat: 'YYYY-MM-DD' },
        fieldName: 'dateRange',
        label: '消费日期',
      },
    ],
    submitOnChange: true,
  },
  gridOptions: {
    columns: [
      { field: 'id', title: 'ID', width: 70 },
      {
        field: 'customerName',
        title: '客户',
        minWidth: 130,
        slots: { default: 'customer' },
      },
      { field: 'clinicName', title: '门诊', minWidth: 110 },
      { field: 'originalAmount', title: '原价', width: 90 },
      {
        field: 'discountAmount',
        title: '等级折扣',
        width: 95,
        slots: { default: 'deduction' },
      },
      { field: 'amount', title: '折后金额', width: 100 },
      {
        field: 'couponDeduct',
        title: '券抵扣',
        width: 90,
        slots: { default: 'deduction' },
      },
      {
        field: 'pointsDeduct',
        title: '积分抵扣',
        width: 95,
        slots: { default: 'deduction' },
      },
      { field: 'payAmount', title: '实付', width: 90 },
      { field: 'balanceUsed', title: '余额合计', width: 100 },
      { field: 'bonusUsed', title: '赠送余额支付', width: 115 },
      { field: 'wechatPaid', title: '微信支付', width: 100 },
      {
        field: 'pointsEarned',
        title: '获得积分',
        width: 95,
        slots: { default: 'points' },
      },
      {
        field: 'status',
        title: '状态',
        width: 90,
        slots: { default: 'status' },
      },
      { field: 'operatorName', title: '录入人', width: 100 },
      {
        field: 'createdAt',
        title: '消费时间',
        minWidth: 170,
        formatter: ({ cellValue }: { cellValue: string }) => formatDateTime(cellValue),
      },
      {
        field: 'action',
        title: '操作',
        width: 130,
        fixed: 'right',
        slots: { default: 'action' },
      },
    ],
    height: 'auto',
    proxyConfig: {
      ajax: {
        query: async ({ page }: any, formValues: any) => {
          const [startDate, endDate] = formValues?.dateRange ?? [];
          const res = await getConsumptions({
            page: page.currentPage,
            pageSize: page.pageSize,
            userId: formValues?.userId || undefined,
            clinicId: formValues?.clinicId || undefined,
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

function onCreate() {
  createModalApi.open();
}

// 录入成功后先刷新流水，再展示本次结算明细（折扣/券/支付拆分/积分/升级/推荐奖励）
function onCreateSuccess(settlement: any) {
  gridApi.query();
  resultModalApi.setData({ settlement }).open();
}

function onDetail(row: any) {
  detailModalApi.setData({ row }).open();
}

// 撤销消费：后端在同一事务内反向回滚余额、积分、券、预约与累计消费
function onRevoke(row: any) {
  Modal.confirm({
    title: '撤销消费',
    content:
      `确定撤销消费单 #${row.id}（实付 ${Number(row.payAmount).toFixed(2)} 元）？` +
      '将退还余额、返还/扣回积分、恢复优惠券与预约状态，且不可恢复。',
    okType: 'danger',
    async onOk() {
      const result = await revokeConsumption(row.id);
      const parts = [
        `退还本金 ${result.refundedPrincipal.toFixed(2)} 元`,
        `赠送余额 ${result.refundedBonus.toFixed(2)} 元`,
        `返还积分 ${result.pointsReturned}`,
        `扣回积分 ${result.pointsDeducted}`,
      ];
      if (result.couponRestored) parts.push('优惠券已恢复');
      if (result.appointmentRestored) parts.push('预约已退回已确认');
      message.success(`撤销成功：${parts.join('，')}`);
      gridApi.query();
    },
  });
}
</script>

<template>
  <Page auto-content-height>
    <CreateModal @success="onCreateSuccess" />
    <ResultModal />
    <DetailModal />
    <Grid table-title="消费流水">
      <template #toolbar-tools>
        <Button type="primary" @click="onCreate">
          <Plus class="size-5" />
          录入消费
        </Button>
      </template>
      <template #customer="{ row }">
        <div>{{ row.customerName || '-' }}</div>
        <div class="text-xs opacity-60">
          {{ row.phone || '无手机号' }} · ID:{{ row.userId }}
        </div>
      </template>
      <template #deduction="{ row, column }">
        <span v-if="Number(row[column.field]) > 0" class="text-red-500">
          -{{ Number(row[column.field]).toFixed(2) }}
        </span>
        <span v-else class="opacity-40">0.00</span>
      </template>
      <template #points="{ row }">
        <span v-if="row.pointsEarned > 0" class="text-green-600">
          +{{ row.pointsEarned }}
        </span>
        <span v-else class="opacity-40">0</span>
      </template>
      <template #status="{ row }">
        <Tag :color="statusMap[row.status]?.color || 'default'">
          {{ statusMap[row.status]?.text || row.status }}
        </Tag>
      </template>
      <template #action="{ row }">
        <Button type="link" size="small" @click="onDetail(row)">详情</Button>
        <Button
          v-if="row.status === 'success' && row.paymentStatus === 'success'"
          type="link"
          size="small"
          danger
          @click="onRevoke(row)"
        >
          撤销
        </Button>
      </template>
    </Grid>
  </Page>
</template>
