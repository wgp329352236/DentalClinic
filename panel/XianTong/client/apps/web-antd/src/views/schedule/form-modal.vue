<script lang="ts" setup>
import { computed, ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import { message } from 'ant-design-vue';

import { useAdminForm } from '#/adapter/form';
import { getDoctors } from '#/api/doctor';
import { createSchedulesBatch, updateSchedule } from '#/api/schedule';

const emit = defineEmits<{ success: [] }>();

const mode = ref<'create' | 'edit'>('create');
const editingId = ref(0);
const slotHint = ref('');
const title = computed(() =>
  mode.value === 'create' ? '新建排班' : '编辑排班',
);

const weekdayOptions = [
  { label: '周一', value: 1 },
  { label: '周二', value: 2 },
  { label: '周三', value: 3 },
  { label: '周四', value: 4 },
  { label: '周五', value: 5 },
  { label: '周六', value: 6 },
  { label: '周日', value: 7 },
];

/** "HH:mm" → 当日分钟数，解析失败返回 null */
function toMinutes(value?: string): null | number {
  if (!value || !/^\d{2}:\d{2}$/.test(value)) return null;
  const parts = value.split(':');
  return Number(parts[0]) * 60 + Number(parts[1]);
}

/** 时间段变化时给出总时长与可约时段数，避免用户自己算 */
function updateSlotHint(values: Record<string, any>) {
  const [start, end] = (values.timeRange as string[]) || [];
  const duration = Number(values.slotDuration) || 0;
  const startAt = toMinutes(start);
  const endAt = toMinutes(end);
  if (startAt === null || endAt === null || endAt <= startAt || duration <= 0) {
    slotHint.value = '';
    return;
  }
  const total = endAt - startAt;
  slotHint.value = `共 ${total} 分钟，按每 ${duration} 分钟一个时段计算，可排 ${Math.floor(total / duration)} 个时段`;
}

const [Form, formApi] = useAdminForm({
  showDefaultActions: false,
  handleValuesChange: (values) => updateSlotHint(values),
  schema: [
    {
      component: 'Select',
      fieldName: 'doctorId',
      label: '医生',
      rules: 'selectRequired',
      componentProps: {
        options: [],
        optionFilterProp: 'label',
        placeholder: '请选择医生',
        showSearch: true,
      },
    },
    {
      component: 'Select',
      fieldName: 'days',
      label: '星期',
      rules: 'selectRequired',
      componentProps: {
        mode: 'multiple',
        options: weekdayOptions,
        placeholder: '可多选，如周一、周三、周五',
      },
    },
    {
      component: 'TimeRangePicker',
      fieldName: 'timeRange',
      label: '时间段',
      rules: 'required',
      componentProps: {
        format: 'HH:mm',
        valueFormat: 'HH:mm',
        minuteStep: 5,
        placeholder: ['开始时间', '结束时间'],
      },
    },
    {
      component: 'InputNumber',
      fieldName: 'maxAppointments',
      label: '最大预约数',
      defaultValue: 1,
      rules: 'required',
      componentProps: { min: 1, precision: 0 },
    },
    {
      component: 'InputNumber',
      fieldName: 'slotDuration',
      label: '时段时长(分钟)',
      defaultValue: 30,
      rules: 'required',
      componentProps: { min: 15, max: 120, precision: 0 },
    },
  ],
});

const [Modal, modalApi] = useVbenModal({
  async onOpenChange(isOpen) {
    if (isOpen) {
      const data = modalApi.getData<{
        clinicId?: number;
        doctorId?: number;
        row?: any;
      }>();
      const row = data?.row;
      mode.value = row ? 'edit' : 'create';
      editingId.value = row?.id ?? 0;
      slotHint.value = '';
      await formApi.resetForm();

      // 医生可选项收敛到当前选中的门诊，避免跨门诊排班误选
      const doctors = (await getDoctors()) as any[];
      const clinicId = data?.clinicId;
      const doctorOptions = (
        typeof clinicId === 'number'
          ? doctors.filter((d) => (d.clinicIds || []).includes(clinicId))
          : doctors
      ).map((d) => ({
        label: d.title ? `${d.name}（${d.title}）` : d.name,
        value: d.id,
      }));

      // 新建可多选星期批量生成；编辑针对已有单条记录，保持单选避免歧义
      formApi.updateSchema([
        {
          fieldName: 'doctorId',
          componentProps: { options: doctorOptions },
        },
        {
          fieldName: 'days',
          componentProps: {
            mode: row ? undefined : 'multiple',
            options: weekdayOptions,
            placeholder: row ? '请选择星期' : '可多选，如周一、周三、周五',
          },
        },
      ]);
      if (row) {
        formApi.setValues({
          days: [row.dayOfWeek],
          doctorId: row.doctorId,
          maxAppointments: row.maxAppointments,
          slotDuration: row.slotDuration,
          timeRange: [row.startTime, row.endTime],
        });
        updateSlotHint({
          timeRange: [row.startTime, row.endTime],
          slotDuration: row.slotDuration,
        });
      } else if (data?.doctorId) {
        formApi.setValues({ doctorId: data.doctorId });
      }
    }
  },
  async onConfirm() {
    const { valid } = await formApi.validate();
    if (!valid) return;
    const values = await formApi.getValues();
    const days = ((values.days as number[]) || []).filter(
      (day) => day >= 1 && day <= 7,
    );
    const [startTime, endTime] = (values.timeRange as string[]) || [];
    if (days.length === 0) {
      message.warning('请至少选择一个星期');
      return;
    }
    if (!startTime || !endTime || endTime <= startTime) {
      message.warning('结束时间必须晚于开始时间');
      return;
    }
    const payload = {
      doctorId: values.doctorId,
      startTime,
      endTime,
      maxAppointments: values.maxAppointments,
      slotDuration: values.slotDuration,
    };
    if (mode.value === 'create') {
      const ids = (await createSchedulesBatch({
        ...payload,
        days,
      })) as number[];
      message.success(`已创建 ${ids?.length || days.length} 条排班`);
    } else {
      await updateSchedule(editingId.value, {
        ...payload,
        dayOfWeek: days[0],
      });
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
    <div v-if="slotHint" class="text-muted-foreground mt-2 text-xs">
      {{ slotHint }}
    </div>
  </Modal>
</template>
