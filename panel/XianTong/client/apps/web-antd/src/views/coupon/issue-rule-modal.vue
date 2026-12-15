<script lang="ts" setup>
import { computed, ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import { Alert, message } from 'ant-design-vue';

import { useVbenForm } from '#/adapter/form';
import {
  createCouponIssueRule,
  getCouponMemberLevels,
  getCouponTemplates,
  updateCouponIssueRule,
} from '#/api/coupon';

const emit = defineEmits<{ success: [] }>();

const mode = ref<'create' | 'edit'>('create');
const editingId = ref(0);
const title = computed(() =>
  mode.value === 'create' ? '新建自动发券规则' : '编辑自动发券规则',
);

const scenePolicies: Record<
  string,
  { repeatType: string; triggerType: string }
> = {
  registration_new_user: { triggerType: 'event', repeatType: 'event' },
  member_level_upgrade: { triggerType: 'event', repeatType: 'rolling' },
  birthday_annual: { triggerType: 'schedule', repeatType: 'annual' },
  inactive_winback: { triggerType: 'schedule', repeatType: 'rolling' },
  referral_referee_first_consumption: {
    triggerType: 'event',
    repeatType: 'event',
  },
  referral_referrer_first_consumption: {
    triggerType: 'event',
    repeatType: 'event',
  },
};

const [Form, formApi] = useVbenForm({
  commonConfig: {
    labelWidth: 130,
    labelClass: 'whitespace-nowrap',
  },
  showDefaultActions: false,
  schema: [
    {
      component: 'Select',
      fieldName: 'scene',
      label: '发券场景',
      rules: 'selectRequired',
      componentProps: {
        style: 'width: 100%',
        options: [
          { label: '新用户注册', value: 'registration_new_user' },
          {
            label: '会员等级升级',
            value: 'member_level_upgrade',
          },
          { label: '生日券（每年）', value: 'birthday_annual' },
          { label: '沉睡客户召回', value: 'inactive_winback' },
          {
            label: '被推荐人首次消费后发新人券',
            value: 'referral_referee_first_consumption',
          },
          {
            label: '推荐人首消后发推荐奖励券',
            value: 'referral_referrer_first_consumption',
          },
        ],
        onChange: (value: string) => {
          const policy = scenePolicies[value];
          if (policy) formApi.setValues(policy);
        },
      },
    },
    {
      component: 'Select',
      fieldName: 'triggerType',
      label: '触发方式',
      defaultValue: 'event',
      rules: 'selectRequired',
      help: 'event=业务事件即时触发；schedule=每日定时扫描。',
      componentProps: {
        style: 'width: 100%',
        options: [
          { label: '业务事件', value: 'event' },
          { label: '定时扫描', value: 'schedule' },
        ],
      },
    },
    {
      component: 'Select',
      fieldName: 'repeatType',
      label: '重复方式',
      defaultValue: 'event',
      rules: 'selectRequired',
      help: 'event=规则版本内一次；annual=每年一次；rolling=每个业务周期一次。',
      componentProps: {
        style: 'width: 100%',
        options: [
          { label: '事件一次', value: 'event' },
          { label: '每年一次', value: 'annual' },
          { label: '按业务周期', value: 'rolling' },
        ],
      },
    },
    {
      component: 'ApiSelect',
      fieldName: 'templateId',
      label: '优惠券模板',
      rules: 'selectRequired',
      help: '每次修改规则版本后，新发券使用当前模板快照；历史券不受影响。',
      componentProps: {
        afterFetch: (res: any) => res ?? [],
        api: getCouponTemplates,
        labelFn: (item: any) =>
          `${item.name}（${item.status === 1 ? '启用' : '停用'}，剩余 ${Math.max(0, Number(item.totalQuantity) - Number(item.issuedQuantity))} 张）`,
        placeholder: '请选择优惠券模板',
        style: 'width: 100%',
        valueField: 'id',
      },
    },
    {
      component: 'InputNumber',
      fieldName: 'quantity',
      label: '每次发放数量',
      defaultValue: 1,
      rules: 'required',
      componentProps: { min: 1, precision: 0, style: 'width: 100%' },
    },
    {
      component: 'InputNumber',
      fieldName: 'advanceDays',
      label: '提前天数',
      defaultValue: 0,
      help: '生日券可提前 N 天发放，0 表示生日当天。',
      componentProps: { min: 0, precision: 0, style: 'width: 100%' },
    },
    {
      component: 'InputNumber',
      fieldName: 'inactivityDays',
      label: '未到店天数',
      help: '仅沉睡召回规则需要，例如 90 表示 90 天未到店后发券。',
      componentProps: { min: 1, precision: 0, style: 'width: 100%' },
    },
    {
      component: 'InputNumber',
      fieldName: 'couponValidDays',
      label: '券有效期（天）',
      help: '选填；例如生日券填 30，表示发券后 30 天内有效。留空则使用优惠券模板有效期。',
      componentProps: { min: 1, precision: 0, style: 'width: 100%' },
    },
    {
      component: 'ApiSelect',
      fieldName: 'minMemberLevelCode',
      label: '最低会员等级',
      help: '选填；仅达到该等级的收券人可发放。',
      componentProps: {
        allowClear: true,
        api: getCouponMemberLevels,
        labelFn: (item: any) => `${item.levelName}（Lv${item.levelCode}）`,
        placeholder: '不限等级',
        style: 'width: 100%',
        valueField: 'levelCode',
      },
    },
    {
      component: 'InputNumber',
      fieldName: 'perUserLimit',
      label: '每人限领数量',
      defaultValue: 1,
      rules: 'required',
      help: '按当前规则版本统计，0 表示当前版本不限。',
      componentProps: { min: 0, precision: 0, style: 'width: 100%' },
    },
    {
      component: 'DatePicker',
      fieldName: 'validFrom',
      label: '规则开始日期',
      componentProps: { style: 'width: 100%', valueFormat: 'YYYY-MM-DD' },
    },
    {
      component: 'DatePicker',
      fieldName: 'validTo',
      label: '规则结束日期',
      componentProps: { style: 'width: 100%', valueFormat: 'YYYY-MM-DD' },
    },
    {
      component: 'Select',
      fieldName: 'enabled',
      label: '状态',
      defaultValue: 0,
      componentProps: {
        style: 'width: 100%',
        options: [
          { label: '启用', value: 1 },
          { label: '停用', value: 0 },
        ],
      },
    },
  ],
});

const [Modal, modalApi] = useVbenModal({
  onOpenChange(isOpen) {
    if (!isOpen) return;
    const data = modalApi.getData<{ mode?: string; row?: any }>();
    mode.value = data?.mode === 'edit' ? 'edit' : 'create';
    formApi.resetForm();
    if (mode.value === 'edit' && data?.row) {
      editingId.value = Number(data.row.id);
      formApi.setValues({ ...data.row });
    } else {
      editingId.value = 0;
    }
  },
  async onConfirm() {
    const { valid } = await formApi.validate();
    if (!valid) return;
    const values = await formApi.getValues();
    const payload = {
      scene: values.scene,
      templateId: Number(values.templateId),
      triggerType: values.triggerType,
      repeatType: values.repeatType,
      advanceDays: Number(values.advanceDays ?? 0),
      inactivityDays: values.inactivityDays
        ? Number(values.inactivityDays)
        : null,
      couponValidDays: values.couponValidDays
        ? Number(values.couponValidDays)
        : null,
      minMemberLevelCode: values.minMemberLevelCode
        ? Number(values.minMemberLevelCode)
        : null,
      quantity: Number(values.quantity),
      perUserLimit: Number(values.perUserLimit),
      enabled: Number(values.enabled ?? 0),
      validFrom: values.validFrom || null,
      validTo: values.validTo || null,
    };
    if (mode.value === 'create') {
      await createCouponIssueRule(payload);
      message.success('创建成功');
    } else {
      await updateCouponIssueRule(editingId.value, payload);
      message.success('更新成功，新版本立即对后续发券生效');
    }
    emit('success');
    modalApi.close();
  },
});
</script>

<template>
  <Modal :title="title" class="w-[600px]">
    <div class="mb-4">
      <Alert
        message="自动发券按场景读取固定规则；修改模板或规则后只影响之后的新券，已发出的券按发券快照核销。"
        show-icon
        type="info"
      />
    </div>
    <Form />
  </Modal>
</template>
