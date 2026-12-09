<script lang="ts" setup>
import { ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import { Alert, message } from 'ant-design-vue';

import { useVbenForm } from '#/adapter/form';
import { getCustomers, mergeCustomers } from '#/api/customer';

const emit = defineEmits<{ success: [] }>();

// 当前行是保留档案，被合并的那份由本弹窗选择
const targetId = ref(0);
const targetLabel = ref('');

/** 候选人下拉：排除当前行，标签里带上 ID 与手机号，避免同名客户选错 */
async function fetchCandidates() {
  const res = await getCustomers();
  const list = (res?.list ?? res ?? []) as any[];
  return list
    .filter((item) => item.id !== targetId.value)
    .map((item) => ({
      label: `#${item.id} ${item.realName || item.nickname || '未命名'} ${
        item.phone || ''
      }`,
      value: item.id,
    }));
}

const [Form, formApi] = useVbenForm({
  showDefaultActions: false,
  schema: [
    {
      component: 'ApiSelect',
      fieldName: 'sourceId',
      label: '被合并客户',
      rules: 'selectRequired',
      componentProps: {
        api: fetchCandidates,
        filterOption: true,
        placeholder: '这些客户的数据会并入当前客户',
        showSearch: true,
        style: 'width: 100%',
      },
      help: '被合并客户的预约、消费、充值、钱包、积分、优惠券、标签都会转到当前客户名下',
    },
    {
      component: 'Textarea',
      fieldName: 'reason',
      label: '合并原因',
      rules: 'required',
      componentProps: {
        maxlength: 200,
        placeholder: '例如：两处手机号重复，确认为同一患者',
        rows: 2,
      },
      help: '会写入资金流水与审计日志，便于事后追溯',
    },
  ],
});

const [Modal, modalApi] = useVbenModal({
  async onOpenChange(isOpen) {
    if (!isOpen) return;
    const data = modalApi.getData<{ row?: any }>();
    targetId.value = data?.row?.id ?? 0;
    targetLabel.value = `#${targetId.value} ${
      data?.row?.realName || data?.row?.nickname || ''
    } ${data?.row?.phone || ''}`.trim();
    formApi.resetForm();
  },
  async onConfirm() {
    const { valid } = await formApi.validate();
    if (!valid) return;
    const values = await formApi.getValues();
    modalApi.lock();
    try {
      await mergeCustomers(targetId.value, {
        sourceId: values.sourceId,
        reason: String(values.reason).trim(),
      });
      message.success('客户档案已合并');
      emit('success');
      modalApi.close();
    } finally {
      modalApi.unlock();
    }
  },
});
</script>

<template>
  <Modal :title="`合并客户档案：保留 ${targetLabel}`">
    <div class="mb-3">
      <Alert
        message="合并后不可撤销：被合并的客户档案会被删除，业务数据全部转到保留档案。"
        show-icon
        type="warning"
      />
    </div>
    <Form />
  </Modal>
</template>
