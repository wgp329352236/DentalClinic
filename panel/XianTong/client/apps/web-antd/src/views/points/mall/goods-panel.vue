<script lang="ts" setup>
import { useVbenModal } from '@vben/common-ui';
import { Plus } from '@vben/icons';
import { formatDateTime } from '@vben/utils';

import { Button, Image, message, Modal, Tag } from 'ant-design-vue';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import {
  deleteMallGoods,
  getMallGoods,
  updateMallGoodsStatus,
} from '#/api/points';

import GoodsModal from './goods-modal.vue';

const goodsTypeMap: Record<string, { color: string; text: string }> = {
  service: { color: 'blue', text: '服务' },
  item: { color: 'gold', text: '实物' },
};

const [GoodsFormModal, goodsModalApi] = useVbenModal({
  connectedComponent: GoodsModal,
  destroyOnClose: true,
});

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: {
    schema: [
      {
        component: 'Input',
        componentProps: { allowClear: true, placeholder: '商品名称' },
        fieldName: 'keyword',
        label: '商品',
      },
      {
        component: 'Select',
        componentProps: {
          allowClear: true,
          options: [
            { label: '上架', value: 1 },
            { label: '下架', value: 0 },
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
      { field: 'id', title: 'ID', width: 70 },
      {
        field: 'coverImage',
        title: '封面',
        width: 90,
        slots: { default: 'cover' },
      },
      { field: 'name', title: '商品名称', minWidth: 160 },
      {
        field: 'goodsType',
        title: '类型',
        width: 90,
        slots: { default: 'goodsType' },
      },
      { field: 'pointsPrice', title: '所需积分', width: 100 },
      {
        field: 'totalStock',
        title: '库存',
        width: 170,
        slots: { default: 'stock' },
      },
      { field: 'exchangedCount', title: '已兑换', width: 90 },
      { field: 'sortOrder', title: '排序', width: 80 },
      {
        field: 'status',
        title: '状态',
        width: 90,
        slots: { default: 'status' },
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
        width: 190,
        fixed: 'right',
        slots: { default: 'action' },
      },
    ],
    height: 'auto',
    proxyConfig: {
      ajax: {
        query: async (_params: any, formValues: any) => {
          const data = await getMallGoods({
            keyword: formValues?.keyword?.trim() || undefined,
            status: formValues?.status ?? undefined,
          });
          return { items: data, total: data.length };
        },
      },
    },
    toolbarConfig: { custom: true, refresh: true, search: true, zoom: true },
  },
});

function onCreate() {
  goodsModalApi.setData({ mode: 'create' }).open();
}

// 封面加载失败时的灰色占位，避免列表出现浏览器裂图图标
const IMAGE_FALLBACK = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(
  '<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"><rect width="40" height="40" fill="#f0f0f0"/></svg>',
)}`;

function onEdit(row: any) {
  goodsModalApi.setData({ mode: 'edit', row }).open();
}

async function onToggleStatus(row: any) {
  const nextStatus = row.status === 1 ? 0 : 1;
  await updateMallGoodsStatus(row.id, nextStatus);
  message.success(nextStatus === 1 ? '已上架' : '已下架');
  gridApi.query();
}

// 已被兑换订单引用的商品后端返回 409，提示改为下架
function onDelete(row: any) {
  Modal.confirm({
    title: '删除商品',
    content: `确定删除「${row.name}」？删除后不可恢复；若该商品已有兑换订单，请改为下架。`,
    okType: 'danger',
    async onOk() {
      await deleteMallGoods(row.id);
      message.success('删除成功');
      gridApi.query();
    },
  });
}
</script>

<template>
  <div class="h-full">
    <GoodsFormModal @success="gridApi.query()" />
    <Grid table-title="商城商品">
      <template #toolbar-tools>
        <Button type="primary" @click="onCreate">
          <Plus class="size-5" />
          新增商品
        </Button>
      </template>
      <template #cover="{ row }">
        <Image
          v-if="row.coverImage"
          :fallback="IMAGE_FALLBACK"
          :height="40"
          :src="row.coverImage"
          :width="40"
          class="rounded object-cover"
        />
        <span v-else class="text-gray-400">-</span>
      </template>
      <template #goodsType="{ row }">
        <Tag :color="goodsTypeMap[row.goodsType]?.color || 'default'">
          {{ goodsTypeMap[row.goodsType]?.text || row.goodsType }}
        </Tag>
      </template>
      <template #stock="{ row }">
        <span v-if="row.totalStock === -1">不限量</span>
        <span v-else>
          {{ row.exchangedCount }} / {{ row.totalStock }}
          <span class="text-gray-400">（剩余 {{ row.remainingStock }}）</span>
        </span>
      </template>
      <template #status="{ row }">
        <Tag :color="row.status === 1 ? 'green' : 'default'">
          {{ row.status === 1 ? '上架' : '下架' }}
        </Tag>
      </template>
      <template #action="{ row }">
        <Button type="link" size="small" @click="onEdit(row)">编辑</Button>
        <Button type="link" size="small" @click="onToggleStatus(row)">
          {{ row.status === 1 ? '下架' : '上架' }}
        </Button>
        <Button type="link" size="small" danger @click="onDelete(row)">
          删除
        </Button>
      </template>
    </Grid>
  </div>
</template>
