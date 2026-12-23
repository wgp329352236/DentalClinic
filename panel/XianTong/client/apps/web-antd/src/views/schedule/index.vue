<script lang="ts" setup>
import { computed, onMounted, ref } from 'vue';

import { Page, useVbenModal } from '@vben/common-ui';
import { Plus } from '@vben/icons';

import {
  Avatar,
  Button,
  Collapse,
  CollapsePanel,
  Empty,
  Input,
  message,
  Modal,
  Spin,
  Table,
  Tag,
} from 'ant-design-vue';

import { deleteSchedule, getScheduleOverview } from '#/api/schedule';

import ScheduleFormModal from './form-modal.vue';

const dayOfWeekMap: Record<number, string> = {
  1: '周一',
  2: '周二',
  3: '周三',
  4: '周四',
  5: '周五',
  6: '周六',
  7: '周日',
};

const columns = [
  { dataIndex: 'dayOfWeek', key: 'dayOfWeek', title: '星期', width: 90 },
  { key: 'timeRange', title: '时间段', width: 180 },
  {
    dataIndex: 'maxAppointments',
    key: 'maxAppointments',
    title: '最大预约数',
    width: 110,
  },
  { key: 'slotDuration', title: '时段时长', width: 110 },
  { key: 'isEnabled', title: '状态', width: 90 },
  { key: 'action', title: '操作', width: 150 },
];

const loading = ref(false);
const doctors = ref<any[]>([]);
const keyword = ref('');
const activeKeys = ref<number[]>([]);

const filteredDoctors = computed(() => {
  const kw = keyword.value.trim();
  if (!kw) return doctors.value;
  return doctors.value.filter(
    (d) => d.name?.includes(kw) || d.specialties?.includes(kw),
  );
});

const allExpanded = computed(
  () =>
    filteredDoctors.value.length > 0 &&
    filteredDoctors.value.every((d) => activeKeys.value.includes(d.doctorId)),
);

async function loadOverview() {
  loading.value = true;
  try {
    doctors.value = (await getScheduleOverview()) as any[];
  } finally {
    loading.value = false;
  }
}

onMounted(loadOverview);

function toggleAll() {
  activeKeys.value = allExpanded.value
    ? []
    : filteredDoctors.value.map((d) => d.doctorId);
}

const [FormModal, formModalApi] = useVbenModal({
  connectedComponent: ScheduleFormModal,
  destroyOnClose: true,
});

function onCreate(doctorId?: number) {
  formModalApi.setData({ doctorId }).open();
}

function onEdit(row: any) {
  formModalApi.setData({ row }).open();
}

async function onDelete(row: any) {
  Modal.confirm({
    title: '删除排班',
    content: `确定删除该排班（${dayOfWeekMap[row.dayOfWeek]} ${row.startTime}-${row.endTime}）？`,
    okType: 'danger',
    async onOk() {
      await deleteSchedule(row.id);
      message.success('删除成功');
      loadOverview();
    },
  });
}
</script>

<template>
  <Page auto-content-height>
    <FormModal @success="loadOverview" />
    <div class="flex h-full flex-col gap-3 overflow-hidden">
      <div class="flex flex-wrap items-center gap-2">
        <Input
          v-model:value="keyword"
          allow-clear
          class="w-56"
          placeholder="搜索医生姓名/擅长"
        />
        <Button @click="loadOverview">刷新</Button>
        <Button :disabled="filteredDoctors.length === 0" @click="toggleAll">
          {{ allExpanded ? '全部折叠' : '全部展开' }}
        </Button>
        <div class="ml-auto">
          <Button type="primary" @click="onCreate()">
            <Plus class="size-5" />
            新建排班
          </Button>
        </div>
      </div>
      <Spin
        :spinning="loading"
        wrapper-class-name="min-h-0 flex-1 overflow-hidden"
      >
        <div class="h-full overflow-auto pr-1">
          <Collapse
            v-if="filteredDoctors.length > 0"
            v-model:active-key="activeKeys"
          >
            <CollapsePanel
              v-for="doctor in filteredDoctors"
              :key="doctor.doctorId"
            >
              <template #header>
                <div class="flex items-center gap-3">
                  <Avatar :src="doctor.avatar" :size="36">
                    {{ doctor.name?.charAt(0) }}
                  </Avatar>
                  <div class="flex flex-col gap-0.5">
                    <div class="flex items-center gap-2">
                      <span class="font-medium">{{ doctor.name }}</span>
                      <span
                        v-if="doctor.title"
                        class="text-muted-foreground text-xs"
                      >
                        {{ doctor.title }}
                      </span>
                      <Tag
                        :color="doctor.schedules.length > 0 ? 'blue' : 'default'"
                        class="m-0"
                      >
                        {{
                          doctor.schedules.length > 0
                            ? `${doctor.schedules.length} 条排班`
                            : '暂无排班'
                        }}
                      </Tag>
                    </div>
                    <div class="text-muted-foreground text-xs">
                      擅长：{{ doctor.specialties || '—' }}
                    </div>
                  </div>
                </div>
              </template>
              <div class="mb-2 flex justify-end">
                <Button size="small" @click="onCreate(doctor.doctorId)">
                  为 {{ doctor.name }} 新建排班
                </Button>
              </div>
              <Table
                v-if="doctor.schedules.length > 0"
                :columns="columns"
                :data-source="doctor.schedules"
                :pagination="false"
                row-key="id"
                size="small"
              >
                <template #bodyCell="{ column, record }">
                  <template v-if="column.key === 'dayOfWeek'">
                    {{ dayOfWeekMap[record.dayOfWeek] || record.dayOfWeek }}
                  </template>
                  <template v-else-if="column.key === 'timeRange'">
                    {{ record.startTime }} - {{ record.endTime }}
                  </template>
                  <template v-else-if="column.key === 'slotDuration'">
                    {{ record.slotDuration }} 分钟
                  </template>
                  <template v-else-if="column.key === 'isEnabled'">
                    <Tag :color="record.isEnabled === 1 ? 'green' : 'default'">
                      {{ record.isEnabled === 1 ? '启用' : '停用' }}
                    </Tag>
                  </template>
                  <template v-else-if="column.key === 'action'">
                    <Button type="link" size="small" @click="onEdit(record)">
                      编辑
                    </Button>
                    <Button
                      type="link"
                      size="small"
                      danger
                      @click="onDelete(record)"
                    >
                      删除
                    </Button>
                  </template>
                </template>
              </Table>
              <div
                v-else
                class="text-muted-foreground py-4 text-center text-xs"
              >
                暂无排班，可点击右上角「新建排班」添加
              </div>
            </CollapsePanel>
          </Collapse>
          <Empty
            v-else-if="!loading"
            class="mt-16"
            :description="keyword ? '没有匹配的医生' : '暂无在职医生'"
          />
        </div>
      </Spin>
    </div>
  </Page>
</template>
