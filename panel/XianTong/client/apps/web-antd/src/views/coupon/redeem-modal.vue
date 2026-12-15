<script lang="ts" setup>
import { useVbenModal } from '@vben/common-ui';

import { Alert, message } from 'ant-design-vue';

import { useVbenForm } from '#/adapter/form';
import { scanRedeemCoupon } from '#/api/coupon';

const emit = defineEmits<{ success: [] }>();

const [Form, formApi] = useVbenForm({
  showDefaultActions: false,
  schema: [
    {
      component: 'Textarea',
      fieldName: 'qrData',
      label: '优惠券二维码',
      rules: 'required',
      componentProps: {
        autofocus: true,
        placeholder: '请扫码，或粘贴券码数据：couponCode|userId|couponId',
        rows: 3,
        style: 'width: 100%',
      },
    },
    {
      component: 'InputNumber',
      fieldName: 'orderAmount',
      label: '本次订单金额',
      help: '现金券必填；有使用门槛的券必须提供未扣券前金额。纯服务券可留空。',
      componentProps: {
        min: 0,
        precision: 2,
        style: 'width: 100%',
        placeholder: '未扣券前订单金额',
      },
    },
    {
      component: 'InputNumber',
      fieldName: 'appointmentId',
      label: '关联预约 ID',
      help: '券限定适用科室时必须关联对应客户和科室的预约。',
      componentProps: {
        min: 1,
        precision: 0,
        style: 'width: 100%',
        placeholder: '选填',
      },
    },
  ],
});

const [Modal, modalApi] = useVbenModal({
  onOpenChange(isOpen) {
    if (isOpen) formApi.resetForm();
  },
  async onConfirm() {
    const { valid } = await formApi.validate();
    if (!valid) return;

    const { qrData, orderAmount, appointmentId } = await formApi.getValues();
    const result = await scanRedeemCoupon({
      qrData: String(qrData).trim(),
      orderAmount:
        orderAmount === undefined || orderAmount === null
          ? null
          : Number(orderAmount),
      appointmentId: appointmentId ? Number(appointmentId) : null,
    });
    message.success(
      `核销成功：${result.couponName}，优惠金额 ¥${result.faceValue}`,
    );
    emit('success');
    modalApi.close();
  },
});
</script>

<template>
  <Modal title="扫码核销优惠券" class="w-[520px]">
    <div class="mb-4">
      <Alert
        message="使用扫码枪扫描客户小程序券码，或将扫码结果粘贴到下方输入框。"
        show-icon
        type="info"
      />
    </div>
    <Form />
  </Modal>
</template>
