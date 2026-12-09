<script lang="ts" setup>
import { Page, useVbenModal } from '@vben/common-ui';
import { Plus } from '@vben/icons';

import { Button, message, Modal, Tag } from 'ant-design-vue';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { deletePointsRule, getPointsRules } from '#/api/points';

import PointsRuleModal from './rule-modal.vue';

const ruleTypeMap: Record<string, string> = {
  earn: '获取',
  consume: '消耗',
  deduct: '扣减',
};

const [RuleModal, ruleModalApi] = useVbenModal({
  connectedComponent: PointsRuleModal,
  destroyOnClose: true,
});

const [Grid, gridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: [
      { field: 'id', title: 'ID', width: 70 },
      { field: 'ruleName', title: '规则名称', minWidth: 120 },
      {
        field: 'ruleType',
        title: '类型',
        width: 90,
        slots: { default: 'ruleType' },
      },
      { field: 'actionType', title: '动作', width: 140 },
      { field: 'pointsPerUnit', title: '单位积分', width: 100 },
      { field: 'unitDescription', title: '说明', minWidth: 140 },
      { field: 'dailyLimit', title: '每日上限', width: 90 },
      { field: 'monthlyLimit', title: '每月上限', width: 90 },
      { field: 'validityMonths', title: '有效期(月)', width: 100 },
      {
        field: 'status',
        title: '状态',
        width: 90,
        slots: { default: 'status' },
      },
      {
        field: 'action',
        title: '操作',
        width: 140,
        fixed: 'right',
        slots: { default: 'action' },
      },
    ],
    height: 'auto',
    proxyConfig: {
      ajax: {
        query: async () => {
          const data = await getPointsRules();
          return { items: data, total: data.length };
        },
      },
    },
    toolbarConfig: { custom: true, refresh: true, zoom: true },
  },
});

function onCreate() {
  ruleModalApi.setData({ mode: 'create' }).open();
}

function onEdit(row: any) {
  ruleModalApi.setData({ mode: 'edit', row }).open();
}

// 已被积分流水引用的规则后端会返回 409，提示改为停用
function onDelete(row: any) {
  Modal.confirm({
    title: '删除积分规则',
    content: `确定删除规则「${row.ruleName}」（${row.actionType}）？删除后不可恢复；若该规则已产生积分流水，请改为停用。`,
    okType: 'danger',
    async onOk() {
      await deletePointsRule(row.id);
      message.success('删除成功');
      gridApi.query();
    },
  });
}
</script>

<template>
  <Page auto-content-height>
    <RuleModal @success="gridApi.query()" />
    <Grid table-title="积分规则">
      <template #toolbar-tools>
        <Button type="primary" @click="onCreate">
          <Plus class="size-5" />
          新建规则
        </Button>
      </template>
      <template #ruleType="{ row }">
        <Tag color="blue">{{ ruleTypeMap[row.ruleType] || row.ruleType }}</Tag>
      </template>
      <template #status="{ row }">
        <Tag :color="row.status === 1 ? 'green' : 'default'">
          {{ row.status === 1 ? '启用' : '停用' }}
        </Tag>
      </template>
      <template #action="{ row }">
        <Button type="link" size="small" @click="onEdit(row)">编辑</Button>
        <Button type="link" size="small" danger @click="onDelete(row)">
          删除
        </Button>
      </template>
    </Grid>
  </Page>
</template>
