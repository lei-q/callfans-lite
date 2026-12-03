<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue';

import { useAccountPromotionScrcpyStore } from '#/store';

import LegacyPromotion from './LegacyPromotion.vue';

const promotionRef = ref<InstanceType<typeof LegacyPromotion>>();
const accountPromotionStore = useAccountPromotionScrcpyStore();

const selectedRows = ref<Record<string, any>[]>([]);

const firstRow = computed(() => selectedRows.value[0] || {});

function open(params: {
  accountIds?: Array<number | string>;
  selectedRows?: Record<string, any>[];
}) {
  selectedRows.value = params.selectedRows || [];
  const accountId = params.accountIds?.[0];
  const row =
    selectedRows.value.find((item) => `${item.id}` === `${accountId}`) ||
    firstRow.value;
  accountPromotionStore.syncFromAccountInfo(row, accountId);
  promotionRef.value?.open({
    accountId,
    accountInfo: row,
    parentTaskId: 0,
    selectedRows: selectedRows.value,
    taskScopeAccountIds: params.accountIds || [],
  });
}

function close() {
  promotionRef.value?.close?.();
}

defineExpose({ open, close });
</script>

<template>
  <LegacyPromotion ref="promotionRef" />
</template>
