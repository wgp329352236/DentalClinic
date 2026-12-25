<script lang="ts" setup>
import { computed, ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import { message, Tag } from 'ant-design-vue';

import { useAdminForm } from '#/adapter/form';
import {
  createCustomerTag,
  customerTagColorOptions,
  updateCustomerTag,
} from '#/api/customerTag';

const emit = defineEmits<{ success: [] }>();

const mode = ref<'create' | 'edit'>('create');
const editingId = ref<number>(0);

// 推荐标签：与后端 DataSeedService.seedCustomerTags 的默认标签保持一致
const recommendedTags = [
  { tagName: '高价值客户', color: 'gold', remark: '客单价高、消费能力强' },
  { tagName: '种植意向', color: 'orange', remark: '咨询或待成交种植' },
  { tagName: '正畸意向', color: 'cyan', remark: '咨询或待成交正畸' },
  { tagName: '洁牙保健', color: 'green', remark: '定期洁牙/保健客户' },
  {
    tagName: '儿童口腔',
    color: 'blue',
    remark: '儿牙、涂氟、窝沟封闭',
  },
  { tagName: '复诊待回访', color: 'purple', remark: '治疗后需回访' },
  { tagName: '价格敏感', color: 'magenta', remark: '关注优惠、对价格敏感' },
  { tagName: '流失风险', color: 'red', remark: '长期未到店需唤醒' },
];

function applyRecommended(tag: (typeof recommendedTags)[number]) {
  formApi.setValues({
    tagName: tag.tagName,
    color: tag.color,
    remark: tag.remark,
  });
}

const title = computed(() =>
  mode.value === 'create' ? '新建客户标签' : '编辑客户标签',
);

const [Form, formApi] = useAdminForm({
  showDefaultActions: false,
  schema: [
    {
      component: 'Input',
      fieldName: 'tagName',
      label: '标签名',
      rules: 'required',
      componentProps: { placeholder: '如：高价值客户 / 种植意向' },
    },
    {
      component: 'Select',
      fieldName: 'color',
      label: '颜色',
      defaultValue: 'blue',
      componentProps: { options: customerTagColorOptions },
    },
    {
      component: 'Textarea',
      fieldName: 'remark',
      label: '备注',
      componentProps: { rows: 2, placeholder: '标签用途说明（可选）' },
    },
  ],
});

const [Modal, modalApi] = useVbenModal({
  async onOpenChange(isOpen) {
    if (isOpen) {
      const data = modalApi.getData<{ mode: string; row?: any }>();
      mode.value = (data?.mode as any) || 'create';
      if (mode.value === 'edit' && data?.row) {
        editingId.value = data.row.id;
        formApi.setValues({
          tagName: data.row.tagName,
          color: data.row.color,
          remark: data.row.remark,
        });
      } else {
        editingId.value = 0;
        formApi.resetForm();
      }
    }
  },
  async onConfirm() {
    const { valid } = await formApi.validate();
    if (!valid) return;
    const values = await formApi.getValues();
    if (mode.value === 'create') {
      await createCustomerTag(values as any);
      message.success('创建成功');
    } else {
      await updateCustomerTag(editingId.value, values as any);
      message.success('更新成功');
    }
    emit('success');
    modalApi.close();
  },
});
</script>

<template>
  <Modal :title="title">
    <Form />
    <div class="flex flex-wrap items-center gap-y-1 pl-[130px]">
      <span class="mr-1 text-xs text-gray-400">推荐标签：</span>
      <Tag
        v-for="item in recommendedTags"
        :key="item.tagName"
        :color="item.color"
        class="cursor-pointer"
        @click="applyRecommended(item)"
      >
        {{ item.tagName }}
      </Tag>
    </div>
  </Modal>
</template>
