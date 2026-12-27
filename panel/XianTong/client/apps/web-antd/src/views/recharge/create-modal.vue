<script lang="ts" setup>
import { useVbenModal } from '@vben/common-ui';

import { message } from 'ant-design-vue';

import { useAdminForm } from '#/adapter/form';
import { getClinics } from '#/api/clinic';
import { getCustomers } from '#/api/customer';
import { createRechargeRecord } from '#/api/recharge';

const emit = defineEmits<{ success: [any] }>();

const paymentMethodOptions = [
  { label: '现金', value: 'cash' },
  { label: '微信支付', value: 'wechat' },
  { label: '支付宝', value: 'alipay' },
  { label: '银行卡', value: 'bank' },
  { label: '其他', value: 'other' },
];

const [Form, formApi] = useAdminForm({
  showDefaultActions: false,
  schema: [
    {
      component: 'ApiSelect',
      fieldName: 'userId',
      label: '客户',
      rules: 'selectRequired',
      componentProps: {
        allowClear: true,
        api: getCustomers,
        labelFn: (item: any) =>
          `${item.realName || item.nickname || '客户'}（${item.phone || '无手机号'} · ID:${item.id}）`,
        optionFilterProp: 'label',
        placeholder: '请选择客户，可搜索姓名或手机号',
        resultField: 'list',
        showSearch: true,
        valueField: 'id',
      },
    },
    {
      component: 'ApiSelect',
      fieldName: 'clinicId',
      label: '充值门店',
      rules: 'selectRequired',
      componentProps: {
        allowClear: true,
        api: getClinics,
        labelField: 'name',
        placeholder: '请选择门店',
        valueField: 'id',
      },
    },
    {
      component: 'InputNumber',
      fieldName: 'amount',
      label: '充值金额',
      rules: 'required',
      help: '赠送金额按启用中的充值档位自动计算',
      componentProps: {
        min: 1,
        max: 100_000,
        precision: 2,
        placeholder: '请输入充值金额（元）',
        style: 'width: 100%',
      },
    },
    {
      component: 'Select',
      fieldName: 'paymentMethod',
      label: '支付方式',
      rules: 'selectRequired',
      defaultValue: 'cash',
      componentProps: {
        options: paymentMethodOptions,
        placeholder: '请选择线下收款方式',
        style: 'width: 100%',
      },
    },
  ],
});

const [Modal, modalApi] = useVbenModal({
  onOpenChange(isOpen) {
    if (isOpen) {
      formApi.resetForm();
    }
  },
  async onConfirm() {
    const { valid } = await formApi.validate();
    if (!valid) return;
    const values = await formApi.getValues();
    modalApi.setState({ confirmLoading: true });
    try {
      const result = await createRechargeRecord({
        userId: values.userId,
        clinicId: values.clinicId,
        amount: values.amount,
        paymentMethod: values.paymentMethod,
      });
      message.success(
        `充值成功，赠送 ¥${Number(result?.bonusAmount ?? 0).toFixed(2)}，获得 ${result?.pointsEarned ?? 0} 积分`,
      );
      emit('success', result);
      modalApi.close();
    } finally {
      modalApi.setState({ confirmLoading: false });
    }
  },
});
</script>

<template>
  <Modal title="账户充值">
    <Form />
  </Modal>
</template>
