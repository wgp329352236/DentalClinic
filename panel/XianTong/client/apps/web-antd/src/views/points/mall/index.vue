<script lang="ts" setup>
import { ref } from 'vue';

import { Page } from '@vben/common-ui';

import { Button } from 'ant-design-vue';

import GoodsPanel from './goods-panel.vue';
import RedeemPanel from './redeem-panel.vue';

// 商品配置与核销台共用同一菜单入口，页面内切换，避免多挂一层导航
type MallTab = 'goods' | 'redeem';

const activeTab = ref<MallTab>('goods');

const tabs: { key: MallTab; label: string }[] = [
  { key: 'goods', label: '商品配置' },
  { key: 'redeem', label: '核销台' },
];
</script>

<template>
  <Page auto-content-height>
    <div class="flex h-full flex-col gap-3">
      <div class="flex items-center gap-2">
        <Button
          v-for="tab in tabs"
          :key="tab.key"
          :type="activeTab === tab.key ? 'primary' : 'default'"
          @click="activeTab = tab.key"
        >
          {{ tab.label }}
        </Button>
      </div>
      <div class="min-h-0 flex-1">
        <GoodsPanel v-if="activeTab === 'goods'" />
        <RedeemPanel v-else />
      </div>
    </div>
  </Page>
</template>
