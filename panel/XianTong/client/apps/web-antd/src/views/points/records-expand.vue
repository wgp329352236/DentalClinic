<script lang="ts" setup>
import { h, onMounted, ref } from 'vue';

import { Spin, Table } from 'ant-design-vue';

import { getPointsRecords } from '#/api/points';

const props = defineProps<{
  endDate?: string;
  sourceType?: string;
  startDate?: string;
  userId: number;
}>();

const loading = ref(true);
const records = ref<any[]>([]);
const total = ref(0);

const columns = [
  { dataIndex: 'createdAt', title: '变动时间', width: 160 },
  { dataIndex: 'sourceLabel', title: '来源', width: 140 },
  {
    dataIndex: 'changeAmount',
    title: '变动积分',
    width: 110,
    customRender: ({ record }: any) =>
      h(
        'span',
        { class: record.changeAmount >= 0 ? 'text-green-600' : 'text-red-500' },
        `${record.changeAmount >= 0 ? '+' : ''}${record.changeAmount}`,
      ),
  },
  { dataIndex: 'balanceAfter', title: '变动后余额', width: 110 },
  { dataIndex: 'description', title: '描述' },
];

onMounted(async () => {
  try {
    const res = await getPointsRecords({
      userId: props.userId,
      sourceType: props.sourceType || undefined,
      startDate: props.startDate,
      endDate: props.endDate,
      page: 1,
      pageSize: 50,
    });
    records.value = res.list ?? [];
    total.value = res.total ?? 0;
  } finally {
    loading.value = false;
  }
});
</script>

<template>
  <div class="px-4 py-3">
    <Spin :spinning="loading">
      <Table
        :columns="columns"
        :data-source="records"
        :pagination="false"
        row-key="id"
        size="small"
      />
      <div v-if="total > records.length" class="mt-1 text-xs text-gray-400">
        仅展示最近 {{ records.length }} 条，共 {{ total }} 条
      </div>
    </Spin>
  </div>
</template>
