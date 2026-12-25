<script lang="ts" setup>
import { computed, onMounted, ref } from 'vue';

import { Page, useVbenModal } from '@vben/common-ui';
import { Plus } from '@vben/icons';

import { Button, message, Modal } from 'ant-design-vue';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { getClinics } from '#/api/clinic';
import { deleteDepartment, getDepartments } from '#/api/department';
import ClinicSidebar from '#/components/clinic-sidebar.vue';

import DepartmentFormModal from './form-modal.vue';

const clinics = ref<any[]>([]);
const selectedClinicId = ref<number>();
const deptCountMap = ref<Record<number, number>>({});

const selectedClinic = computed(() =>
  clinics.value.find((item) => item.id === selectedClinicId.value),
);
const tableTitle = computed(() =>
  selectedClinic.value ? `${selectedClinic.value.name} · 科室列表` : '科室管理',
);

const [FormModal, formModalApi] = useVbenModal({
  connectedComponent: DepartmentFormModal,
  destroyOnClose: true,
});

const [Grid, gridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: [
      { field: 'id', title: 'ID', width: 70 },
      { field: 'deptName', title: '科室名称', minWidth: 160 },
      { field: 'description', title: '描述', minWidth: 240 },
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
        // 一次拉取范围内全部门诊的科室：右侧按选中门诊过滤，同时刷新左侧各门诊科室数
        query: async () => {
          if (selectedClinicId.value === undefined) {
            deptCountMap.value = {};
            return { items: [], total: 0 };
          }
          const data = (await getDepartments()) as any[];
          const counts: Record<number, number> = {};
          for (const item of data) {
            counts[item.clinicId] = (counts[item.clinicId] ?? 0) + 1;
          }
          deptCountMap.value = counts;
          const items = data.filter(
            (item) => item.clinicId === selectedClinicId.value,
          );
          return { items, total: items.length };
        },
      },
    },
    toolbarConfig: { custom: true, refresh: true, zoom: true },
  },
});

onMounted(async () => {
  clinics.value = (await getClinics()) as any[];
  const firstClinic = clinics.value[0];
  if (firstClinic) {
    selectedClinicId.value = firstClinic.id;
    gridApi.query();
  }
});

function onSelectClinic(clinic: any) {
  if (clinic.id === selectedClinicId.value) return;
  selectedClinicId.value = clinic.id;
  gridApi.query();
}

function onCreate() {
  if (selectedClinicId.value === undefined) return;
  formModalApi
    .setData({ mode: 'create', clinicId: selectedClinicId.value })
    .open();
}

function onEdit(row: any) {
  formModalApi.setData({ mode: 'edit', row }).open();
}

async function onDelete(row: any) {
  const clinicName = selectedClinic.value?.name ?? '当前门诊';
  Modal.confirm({
    title: '删除科室',
    content: `确定删除门诊「${clinicName}」下的科室「${row.deptName}」？`,
    okType: 'danger',
    async onOk() {
      await deleteDepartment(row.id);
      message.success('删除成功');
      gridApi.query();
    },
  });
}
</script>

<template>
  <Page auto-content-height>
    <FormModal @success="gridApi.query()" />
    <div class="dept-layout">
      <ClinicSidebar
        :active-id="selectedClinicId"
        :clinics="clinics"
        :counts="deptCountMap"
        @select="onSelectClinic"
      />
      <div class="dept-main">
        <Grid :table-title="tableTitle">
          <template #toolbar-tools>
            <Button
              type="primary"
              :disabled="selectedClinicId === undefined"
              @click="onCreate"
            >
              <Plus class="size-5" />
              新建科室
            </Button>
          </template>
          <template #action="{ row }">
            <Button type="link" size="small" @click="onEdit(row)">编辑</Button>
            <Button type="link" size="small" danger @click="onDelete(row)">
              删除
            </Button>
          </template>
        </Grid>
      </div>
    </div>
  </Page>
</template>

<style scoped>
.dept-layout {
  display: flex;
  gap: 12px;
  height: 100%;
}

.dept-main {
  flex: 1;
  min-width: 0;
  height: 100%;
}
</style>
