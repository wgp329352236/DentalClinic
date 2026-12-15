<script lang="ts" setup>
import { computed, ref } from 'vue';

import { useVbenModal, z } from '@vben/common-ui';

import { message } from 'ant-design-vue';

import { useVbenForm } from '#/adapter/form';
import { getClinics } from '#/api/clinic';
import {
  createCustomer,
  getCustomerDetail,
  updateCustomerProfile,
} from '#/api/customer';
import { getCustomerTags } from '#/api/customerTag';

const emit = defineEmits<{ success: [] }>();

const mode = ref<'create' | 'edit'>('create');
const editingId = ref<number>(0);

const title = computed(() =>
  mode.value === 'create' ? '新增客户' : '编辑客户资料',
);

const [Form, formApi] = useVbenForm({
  commonConfig: {
    labelWidth: 130,
    labelClass: 'whitespace-nowrap',
  },
  showDefaultActions: false,
  schema: [
    {
      component: 'Input',
      fieldName: 'realName',
      label: '姓名',
      rules: 'required',
      componentProps: { maxlength: 50, placeholder: '客户姓名' },
    },
    {
      component: 'Input',
      fieldName: 'phone',
      label: '手机号',
      rules: z
        .string()
        .trim()
        .min(1, { message: '请填写手机号' })
        .regex(/^1[3-9]\d{9}$/, { message: '请填写正确的手机号' }),
      componentProps: { maxlength: 11, placeholder: '请输入11位手机号' },
      help: '必填，用于客户身份识别和手机号搜索；同一手机号只能建档一次',
    },
    {
      component: 'Select',
      fieldName: 'gender',
      label: '性别',
      componentProps: {
        allowClear: true,
        options: [
          { label: '男', value: 1 },
          { label: '女', value: 2 },
        ],
        placeholder: '选填',
        style: 'width: 100%',
      },
    },
    {
      component: 'InputNumber',
      fieldName: 'age',
      label: '年龄',
      componentProps: {
        max: 150,
        min: 0,
        placeholder: '选填',
        precision: 0,
        style: 'width: 100%',
      },
    },
    {
      component: 'DatePicker',
      fieldName: 'birthDate',
      label: '出生日期',
      help: '用于生日券自动发放；留空则不参与生日券活动。',
      componentProps: {
        style: 'width: 100%',
        valueFormat: 'YYYY-MM-DD',
      },
    },
    {
      component: 'ApiSelect',
      fieldName: 'clinicId',
      label: '首次就诊门店',
      rules: 'selectRequired',
      componentProps: {
        api: getClinics,
        labelField: 'name',
        placeholder: '客户首次到店的门店',
        style: 'width: 100%',
        valueField: 'id',
      },
      help: '决定该客户出现在哪些门店的客户列表中',
    },
    {
      component: 'ApiSelect',
      fieldName: 'tagIds',
      label: '客户标签',
      componentProps: {
        allowClear: true,
        api: getCustomerTags,
        labelField: 'tagName',
        mode: 'multiple',
        placeholder: '选填',
        style: 'width: 100%',
        valueField: 'id',
      },
    },
    {
      component: 'Textarea',
      fieldName: 'remark',
      label: '备注',
      componentProps: {
        maxlength: 500,
        placeholder: '选填，可记录过敏史、就诊偏好等',
        rows: 3,
      },
    },
  ],
});

const [Modal, modalApi] = useVbenModal({
  async onOpenChange(isOpen) {
    if (!isOpen) return;
    const data = modalApi.getData<{ mode?: string; row?: any }>();
    mode.value = data?.mode === 'edit' ? 'edit' : 'create';
    // 建档门店只在新增时可填：客户与门店的关系由业务事实产生，事后不可改
    formApi.updateSchema([
      { fieldName: 'clinicId', hide: mode.value === 'edit' },
    ]);

    if (mode.value === 'edit' && data?.row) {
      editingId.value = data.row.id;
      // 列表不返回备注与标签明细，编辑需用详情接口补齐
      const detail = await getCustomerDetail(data.row.id);
      const user = detail.user ?? {};
      formApi.setValues({
        realName: user.realName ?? '',
        phone: user.phone ?? '',
        gender: user.gender ?? undefined,
        age: user.age ?? undefined,
        birthDate: user.birthDate || undefined,
        remark: user.remark ?? '',
        tagIds: (user.tags ?? []).map((tag: any) => tag.id),
      });
    } else {
      editingId.value = 0;
      formApi.resetForm();
    }
  },
  async onConfirm() {
    const { valid } = await formApi.validate();
    if (!valid) return;
    const values = await formApi.getValues();
    const phone = values.phone ? String(values.phone).trim() : '';

    if (mode.value === 'create') {
      await createCustomer({
        realName: values.realName,
        phone,
        gender: values.gender ?? null,
        age: values.age ?? null,
        birthDate: values.birthDate || null,
        remark: values.remark || null,
        clinicId: values.clinicId,
        tagIds: values.tagIds || [],
      });
      message.success('客户建档成功');
    } else {
      await updateCustomerProfile(editingId.value, {
        realName: values.realName,
        // 手机号必填且不可清空，编辑时同样重新校验并加密写回
        phone,
        gender: values.gender ?? null,
        age: values.age ?? null,
        birthDate: values.birthDate || '',
        remark: values.remark || null,
        tagIds: values.tagIds || [],
      });
      message.success('客户资料已更新');
    }
    emit('success');
    modalApi.close();
  },
});
</script>

<template>
  <Modal :title="title" class="w-[600px]">
    <Form />
  </Modal>
</template>
