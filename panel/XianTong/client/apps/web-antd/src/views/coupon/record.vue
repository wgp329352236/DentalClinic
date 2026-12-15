<script lang="ts" setup>
import { Page, useVbenModal } from '@vben/common-ui';
import { formatDateTime } from '@vben/utils';

import { Button, message, Modal, Tag } from 'ant-design-vue';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { getCouponRecords, revokeCouponRecord } from '#/api/coupon';

import RedeemModal from './redeem-modal.vue';

const statusMap: Record<string, { color: string; text: string }> = {
  expired: { color: 'default', text: '已过期' },
  unused: { color: 'green', text: '未使用' },
  used: { color: 'blue', text: '已使用' },
};

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: {
    schema: [
      {
        component: 'Input',
        componentProps: { placeholder: '用户ID' },
        fieldName: 'userId',
        label: '用户ID',
      },
      {
        component: 'Input',
        componentProps: { placeholder: '模板ID' },
        fieldName: 'templateId',
        label: '模板ID',
      },
      {
        component: 'Select',
        componentProps: {
          allowClear: true,
          style: 'width: 100%',
          options: [
            { label: '未使用', value: 'unused' },
            { label: '已使用', value: 'used' },
            { label: '已过期', value: 'expired' },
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
      {
        field: 'userName',
        title: '客户姓名',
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
      { field: 'couponName', title: '券名称', minWidth: 150 },
      { field: 'couponCode', title: '券码', minWidth: 180 },
      {
        field: 'status',
        title: '状态',
        width: 100,
        slots: { default: 'status' },
      },
      {
        field: 'usedAt',
        title: '使用时间',
        minWidth: 170,
        formatter: ({ cellValue }: { cellValue: string }) =>
          formatDateTime(cellValue),
      },
      {
        field: 'createdAt',
        title: '发放时间',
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
          const res = await getCouponRecords({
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

const [RedeemCouponModal, redeemCouponModalApi] = useVbenModal({
  connectedComponent: RedeemModal,
  destroyOnClose: true,
});

// 仅未使用的券可撤销；已核销的券需通过消费撤销回收
function onRevoke(row: any) {
  Modal.confirm({
    title: '撤销优惠券发放',
    content: `确定撤销「${row.couponName}」（券码 ${row.couponCode}）的发放？撤销后该券将从客户账户移除且不可恢复。`,
    okType: 'danger',
    async onOk() {
      await revokeCouponRecord(row.id);
      message.success('撤销成功');
      gridApi.query();
    },
  });
}
</script>

<template>
  <Page auto-content-height>
    <RedeemCouponModal @success="gridApi.query()" />
    <Grid table-title="优惠券发放记录">
      <template #toolbar-tools>
        <Button @click="redeemCouponModalApi.open()">扫码核销</Button>
      </template>
      <template #status="{ row }">
        <Tag :color="statusMap[row.status]?.color || 'default'">
          {{ statusMap[row.status]?.text || row.status }}
        </Tag>
      </template>
      <template #action="{ row }">
        <Button
          v-if="row.status === 'unused'"
          type="link"
          size="small"
          danger
          @click="onRevoke(row)"
        >
          撤销
        </Button>
        <span v-else class="opacity-40">-</span>
      </template>
    </Grid>
  </Page>
</template>
