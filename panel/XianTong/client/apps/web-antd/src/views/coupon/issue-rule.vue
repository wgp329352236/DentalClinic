<script lang="ts" setup>
import { Page, useVbenModal } from '@vben/common-ui';
import { Plus } from '@vben/icons';

import { Button, message, Modal, Tag } from 'ant-design-vue';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { deleteCouponIssueRule, getCouponIssueRules } from '#/api/coupon';

import IssueRuleModal from './issue-rule-modal.vue';

const sceneMap: Record<string, string> = {
  referral_referee_first_consumption: '被推荐人首消新人券',
  referral_referrer_first_consumption: '推荐人首消奖励券',
};

const beneficiaryMap: Record<string, string> = {
  event_user: '被推荐人',
  referrer: '推荐人',
};

const [RuleModal, ruleModalApi] = useVbenModal({
  connectedComponent: IssueRuleModal,
  destroyOnClose: true,
});

const [Grid, gridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: [
      { field: 'id', title: 'ID', width: 70 },
      {
        field: 'scene',
        title: '发券场景',
        minWidth: 190,
        slots: { default: 'scene' },
      },
      { field: 'templateName', title: '优惠券模板', minWidth: 160 },
      {
        field: 'beneficiaryType',
        title: '收券人',
        width: 100,
        slots: { default: 'beneficiary' },
      },
      { field: 'quantity', title: '每次张数', width: 100 },
      { field: 'perUserLimit', title: '每人限领', width: 100 },
      { field: 'validFrom', title: '开始日期', width: 120 },
      { field: 'validTo', title: '结束日期', width: 120 },
      { field: 'version', title: '规则版本', width: 100 },
      {
        field: 'enabled',
        title: '状态',
        width: 90,
        slots: { default: 'status' },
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
        query: async () => {
          const data = await getCouponIssueRules();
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

function onDelete(row: any) {
  Modal.confirm({
    title: '删除自动发券规则',
    content: `确定删除「${sceneMap[row.scene] || row.scene}」？已发放过券的规则只能停用，不能删除。`,
    okType: 'danger',
    async onOk() {
      await deleteCouponIssueRule(row.id);
      message.success('删除成功');
      gridApi.query();
    },
  });
}
</script>

<template>
  <Page auto-content-height>
    <RuleModal @success="gridApi.query()" />
    <Grid table-title="自动发券规则">
      <template #toolbar-tools>
        <Button type="primary" @click="onCreate">
          <Plus class="size-5" />
          新建规则
        </Button>
      </template>
      <template #scene="{ row }">
        {{ sceneMap[row.scene] || row.scene }}
      </template>
      <template #beneficiary="{ row }">
        {{ beneficiaryMap[row.beneficiaryType] || row.beneficiaryType }}
      </template>
      <template #status="{ row }">
        <Tag :color="row.enabled === 1 ? 'green' : 'default'">
          {{ row.enabled === 1 ? '启用' : '停用' }}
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
