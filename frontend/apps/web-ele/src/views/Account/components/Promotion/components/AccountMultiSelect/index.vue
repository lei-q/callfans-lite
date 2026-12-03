<script lang="ts" setup>
import { computed, ref, watch } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { deviceColourOf } from '#/utils/device-colour';

type AccountOption = Record<string, any> & {
  accountId?: number | string;
  deviceIp?: string;
  id?: number | string;
  nickName?: string;
};

const props = defineProps<{
  accountOptions: AccountOption[];
  modelValue: Array<number | string>;
}>();

const emit = defineEmits<{
  (event: 'update:modelValue', value: Array<number | string>): void;
}>();

// ---------------------------------------------------------------------------
// Normalized account list
// ---------------------------------------------------------------------------
const items = computed(() =>
  (props.accountOptions || [])
    .map((raw) => {
      const id = raw.id ?? raw.accountId;
      if (id === null || id === undefined || id === '') return null;
      const ip = raw.deviceIp || '-';
      const nick = raw.nickName || raw.accountName || '';
      return {
        color: deviceColourOf(raw),
        id,
        label: nick ? `${ip}（${nick}）` : ip,
      };
    })
    .filter(Boolean) as Array<{
    color: string;
    id: number | string;
    label: string;
  }>,
);

// ---------------------------------------------------------------------------
// Selection state + bidirectional sync
// ---------------------------------------------------------------------------
const selectedIds = ref<Array<number | string>>([...props.modelValue]);
const syncingFromProps = ref(false);

function sameIds(
  a: Array<number | string> = [],
  b: Array<number | string> = [],
): boolean {
  if (a.length !== b.length) return false;
  return a.every((v, i) => `${v}` === `${b[i]}`);
}

watch(
  () => props.modelValue,
  (value) => {
    if (sameIds(selectedIds.value, value || [])) return;
    syncingFromProps.value = true;
    selectedIds.value = [...(value || [])];
    syncingFromProps.value = false;
  },
  { immediate: true },
);

let emitTimer: ReturnType<typeof setTimeout> | null = null;

watch(selectedIds, (value) => {
  if (syncingFromProps.value) return;
  if (sameIds(value || [], props.modelValue || [])) return;
  if (emitTimer) clearTimeout(emitTimer);
  emitTimer = setTimeout(() => {
    emitTimer = null;
    emit('update:modelValue', [...(value || [])]);
  }, 32);
});

// 最少选择一个：items 非空且无选中时，默认选中第一个
watch(
  () => [items.value, selectedIds.value] as const,
  () => {
    if (syncingFromProps.value) return;
    if (items.value.length > 0 && selectedIds.value.length === 0) {
      selectedIds.value = [items.value[0].id];
    }
  },
  { immediate: true },
);

// ---------------------------------------------------------------------------
// Derived state
// ---------------------------------------------------------------------------
const isAllSelected = computed(
  () => items.value.length > 0 && selectedIds.value.length === items.value.length,
);

const isIndeterminate = computed(
  () =>
    selectedIds.value.length > 0 &&
    selectedIds.value.length < items.value.length,
);

// ---------------------------------------------------------------------------
// Actions: select all / invert
// ---------------------------------------------------------------------------
function toggleSelectAll(val: boolean) {
  if (val) {
    selectedIds.value = items.value.map((item) => item.id);
  } else if (items.value.length > 0) {
    // 最少选择一个：取消全选时保留第一个并提示
    ElMessage.warning($t('account.promotion.selectOneAccount'));
    selectedIds.value = [items.value[0].id];
  }
}

function invertSelection() {
  const idSet = new Set(selectedIds.value.map(String));
  const inverted = items.value
    .filter((item) => !idSet.has(String(item.id)))
    .map((item) => item.id);
  if (inverted.length === 0 && items.value.length > 0) {
    // 最少选择一个：反选结果为空时保留第一个并提示
    ElMessage.warning($t('account.promotion.selectOneAccount'));
    selectedIds.value = [items.value[0].id];
    return;
  }
  selectedIds.value = inverted;
}

// ---------------------------------------------------------------------------
// Shift+Click batch selection
// ---------------------------------------------------------------------------
const anchorIndex = ref<number>(-1);

// 仅选中一个时，自动将其作为 shift 锚点，便于 shift+click 批量范围选择
// immediate: true 确保「初始就选中一条」的场景也能正确初始化锚点
watch(
  selectedIds,
  (ids) => {
    if (ids.length === 1) {
      anchorIndex.value = items.value.findIndex(
        (it) => String(it.id) === String(ids[0]),
      );
    } else if (ids.length === 0) {
      anchorIndex.value = -1;
    }
  },
  { immediate: true },
);

function onCheckboxClick(event: MouseEvent, index: number) {
  const item = items.value[index];
  if (!item) return;

  // 兜底：若锚点未初始化，但恰有且仅有一项被选中，则动态以其作为锚点
  let anchor = anchorIndex.value;
  if (anchor < 0 && selectedIds.value.length === 1) {
    anchor = items.value.findIndex(
      (it) => String(it.id) === String(selectedIds.value[0]),
    );
  }

  // Shift+click: replace selection with range [anchor, current] (inclusive)
  if (event.shiftKey && anchor >= 0 && anchor !== index) {
    const start = Math.min(anchor, index);
    const end = Math.max(anchor, index);

    selectedIds.value = items.value.slice(start, end + 1).map((it) => it.id);
    return;
  }

  // Normal click: toggle single item, update anchor
  anchorIndex.value = index;

  const idStr = String(item.id);
  const selectedSet = new Set(selectedIds.value.map(String));
  if (selectedSet.has(idStr)) {
    // 最少选择一个：取消最后一项时提示并阻止
    if (selectedSet.size <= 1) {
      ElMessage.warning($t('account.promotion.selectOneAccount'));
      return;
    }
    selectedSet.delete(idStr);
  } else {
    selectedSet.add(idStr);
  }

  selectedIds.value = items.value
    .filter((it) => selectedSet.has(String(it.id)))
    .map((it) => it.id);
}
</script>

<template>
  <div class="account-multi-select">
    <div class="account-multi-select__header">
      <el-checkbox
        :model-value="isAllSelected"
        :indeterminate="isIndeterminate"
        @change="toggleSelectAll"
      >
        {{ $t('common.selectAll') }}
      </el-checkbox>
      <el-button  link @click.prevent="invertSelection">
        {{ $t('common.invertSelection') }}
      </el-button>
    </div>

    <el-checkbox-group :model-value="selectedIds" class="account-list">
      <el-checkbox
        v-for="(item, index) in items"
        :key="item.id"
        :value="item.id"
        @click.prevent="onCheckboxClick($event, index)"
      >
        <span class="lab" :style="{ color: item.color }">{{ item.label }}</span>
      </el-checkbox>
    </el-checkbox-group>
  </div>
</template>

<style scoped>
.account-multi-select {
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  min-height: 0;
  margin-top: 10px;
  overflow: hidden;
}

.account-multi-select__header {
  display: flex;
  align-items: center;
  /* justify-content: space-between; */
  flex-shrink: 0;
  gap: 30px;
  padding: 0 0 8px;
}

.account-multi-select__header :deep(.el-checkbox) {
  margin-right: 0;
}

.account-list {
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  box-sizing: border-box;
  width: 100%;
  max-width: 260px;
  min-height: 0;
  overflow-y: auto;
}

.account-list :deep(.el-checkbox) {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  width: 100%;
  margin-right: 0;
}

.account-list :deep(.el-checkbox__input) {
  flex-shrink: 0;
  align-self: flex-start;
  margin-top: 2px;
}

.account-list :deep(.el-checkbox__inner),
.account-list :deep(.el-checkbox__inner::after),
.account-list :deep(.el-checkbox__input.is-checked .el-checkbox__inner),
.account-list :deep(.el-checkbox__input.is-indeterminate .el-checkbox__inner) {
  transition: none !important;
}

.account-list :deep(.el-checkbox__label) {
  flex: 1;
  min-width: 0;
  padding-left: 0;
  line-height: 1.25;
  white-space: normal;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.lab {
  display: block;
  width: 100%;
}
</style>
