<script lang="ts" setup>
defineProps<{
  /** 当前选中的门诊 ID */
  activeId?: number;
  /** 当前账号可访问的门诊列表 */
  clinics: any[];
  /** 各门诊下的数量展示（如科室数、医生数） */
  counts: Record<number, number>;
}>();

const emit = defineEmits<{ select: [clinic: any] }>();
</script>

<template>
  <aside class="clinic-sidebar">
    <div class="clinic-sidebar-title">门诊列表</div>
    <div class="clinic-sidebar-list">
      <button
        v-for="clinic in clinics"
        :key="clinic.id"
        type="button"
        class="clinic-sidebar-item"
        :class="{ 'is-active': clinic.id === activeId }"
        @click="emit('select', clinic)"
      >
        <span class="clinic-sidebar-name" :title="clinic.name">
          {{ clinic.name }}
        </span>
        <span class="clinic-sidebar-count">
          {{ counts[clinic.id] || 0 }}
        </span>
      </button>
      <div v-if="clinics.length === 0" class="clinic-sidebar-empty">
        暂无可访问的门诊
      </div>
    </div>
  </aside>
</template>

<style scoped>
.clinic-sidebar {
  display: flex;
  flex-shrink: 0;
  flex-direction: column;
  width: 220px;
  overflow: hidden;
  background: #fff;
  border: 1px solid #f0f0f0;
  border-radius: 8px;
}

.clinic-sidebar-title {
  padding: 12px 16px;
  font-weight: 600;
  border-bottom: 1px solid #f0f0f0;
}

.clinic-sidebar-list {
  flex: 1;
  padding: 8px;
  overflow-y: auto;
}

.clinic-sidebar-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  padding: 10px 12px;
  margin-bottom: 4px;
  color: inherit;
  text-align: left;
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: 6px;
  transition:
    background 0.15s,
    color 0.15s;
}

.clinic-sidebar-item:hover {
  background: #f5f5f5;
}

.clinic-sidebar-item.is-active {
  font-weight: 500;
  color: #1677ff;
  background: #e6f4ff;
}

.clinic-sidebar-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.clinic-sidebar-count {
  flex-shrink: 0;
  margin-left: 8px;
  font-size: 12px;
  color: #8c8c8c;
}

.clinic-sidebar-item.is-active .clinic-sidebar-count {
  color: #1677ff;
}

.clinic-sidebar-empty {
  padding: 24px 8px;
  font-size: 13px;
  color: #8c8c8c;
  text-align: center;
}
</style>
