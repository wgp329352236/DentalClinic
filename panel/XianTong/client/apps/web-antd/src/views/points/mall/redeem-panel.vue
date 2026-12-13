<script lang="ts" setup>
import { ref } from 'vue';

import { formatDateTime } from '@vben/utils';

import { Button, Input, message } from 'ant-design-vue';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { getMallPendingOrders, redeemMallOrder } from '#/api/points';

const redeemCode = ref('');
const redeeming = ref(false);

const [Grid, gridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: [
      { field: 'id', title: '订单ID', width: 90 },
      { field: 'userId', title: '用户ID', width: 100 },
      { field: 'goodsName', title: '兑换商品', minWidth: 160 },
      { field: 'pointsCost', title: '消耗积分', width: 100 },
      { field: 'redeemCode', title: '核销码', minWidth: 150 },
      {
        field: 'createdAt',
        title: '兑换时间',
        minWidth: 170,
        formatter: ({ cellValue }: { cellValue: string }) =>
          formatDateTime(cellValue),
      },
      {
        field: 'action',
        title: '操作',
        width: 100,
        fixed: 'right',
        slots: { default: 'action' },
      },
    ],
    height: 'auto',
    proxyConfig: {
      ajax: {
        query: async ({ page }: any) => {
          const res = await getMallPendingOrders({
            page: page.currentPage,
            pageSize: page.pageSize,
          });
          return { items: res.list, total: res.total };
        },
      },
    },
    pagerConfig: { enabled: true },
    toolbarConfig: { custom: true, refresh: true, zoom: true },
  },
});

async function onRedeem() {
  const code = redeemCode.value.trim();
  if (!code) {
    message.warning('请输入或填入核销码');
    return;
  }
  redeeming.value = true;
  try {
    const result = await redeemMallOrder(code);
    message.success(
      `核销成功：${result.goodsName}（消耗 ${result.pointsCost} 积分）`,
    );
    redeemCode.value = '';
    gridApi.query();
  } finally {
    redeeming.value = false;
  }
}

function onFill(row: any) {
  redeemCode.value = row.redeemCode;
}
</script>

<template>
  <div class="flex h-full flex-col gap-3">
    <div class="flex items-center gap-2">
      <Input
        v-model:value="redeemCode"
        allow-clear
        placeholder="扫码枪扫描或手动输入核销码（PE 开头）"
        style="max-width: 360px"
        @press-enter="onRedeem"
      />
      <Button :loading="redeeming" type="primary" @click="onRedeem">
        核销
      </Button>
    </div>
    <div class="min-h-0 flex-1">
      <Grid table-title="待核销兑换订单">
        <template #action="{ row }">
          <Button type="link" size="small" @click="onFill(row)">填入</Button>
        </template>
      </Grid>
    </div>
  </div>
</template>
