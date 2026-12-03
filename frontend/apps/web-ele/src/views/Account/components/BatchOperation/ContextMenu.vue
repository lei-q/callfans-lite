<script setup lang="ts">
import { ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';

const { t } = useI18n();

const props = withDefaults(
  defineProps<{
    isPlaceholders?: boolean;
    visible: boolean;
    x: number;
    y: number;
  }>(),
  {
    isPlaceholders: true,
  },
);

const emit = defineEmits<{
  (event: 'batch-add', count: number): void;
  (event: 'batch-delete-placeholders'): void;
  (event: 'clear-all-placeholders'): void;
  (event: 'clear-selected-placeholders'): void;
  (event: 'clear-selection'): void;
  (event: 'select-all'): void;
}>();

const batchAddCount = ref(1);
const isBatchAdding = ref(false);
const batchAddTouched = ref(false);
const batchAddCommitted = ref(false);

function handleBatchAdd() {
  if (!props.isPlaceholders) return;
  if (batchAddCount.value > 0 && !isBatchAdding.value) {
    isBatchAdding.value = true;
    batchAddCommitted.value = true;
    emit('batch-add', batchAddCount.value);
    setTimeout(() => {
      isBatchAdding.value = false;
    }, 500);
  }
}

function markBatchAddTouched() {
  batchAddTouched.value = true;
}

/** 点击 +/- 改数量后焦点不一定在输入框，关菜单时补提交 */
function commitBatchAddOnClose() {
  if (!props.isPlaceholders || !batchAddTouched.value || batchAddCommitted.value) {
    return;
  }
  handleBatchAdd();
}

function handlePressEnter() {
  if (batchAddCount.value > 0) {
    markBatchAddTouched();
    (document.activeElement as HTMLElement | null)?.blur();
    handleBatchAdd();
  }
}

function handleInputBlur(e: FocusEvent) {
  if (!props.isPlaceholders || !batchAddTouched.value) return;

  const related = e.relatedTarget as HTMLElement | null;
  // 点击 +/- 步进按钮时会短暂失焦，等最终关菜单或点到外部再提交
  if (related?.closest('.batch_add_input')) return;

  handleBatchAdd();
}

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      batchAddCount.value = 1;
      batchAddTouched.value = false;
      batchAddCommitted.value = false;
    }
  },
);

defineExpose({
  commitBatchAddOnClose,
});

</script>

<template>
  <div
    v-if="props.visible"
    class="context_menu"
    :style="{ left: `${props.x}px`, top: `${props.y}px` }"
    @click.stop
  >
    <div class="menu_item" @click="emit('select-all')">
      <span>{{ t('common.selectAll') }}</span>
    </div>
    <div class="menu_item" @click="emit('clear-selection')">
      <span>{{ t('common.unselectAll') }}</span>
    </div>
    <template v-if="props.isPlaceholders">
      <div class="menu_item">
        <span @click="handleBatchAdd">{{ t('account.batchOperation.batchAddPlaceholder') }}</span>
        <div class="batch_add_input" @click.stop @mousedown.stop>
          <el-input-number
            v-model="batchAddCount"
            :min="0"
            :max="100"
            size="small"
            style="width: 80px; margin-left: 8px"
            @focus="markBatchAddTouched"
            @change="markBatchAddTouched"
            @keyup.enter="handlePressEnter"
            @blur="handleInputBlur"
          />
        </div>
      </div>
      <div class="menu_item" @click="emit('batch-delete-placeholders')">
        <span>{{ t('account.batchOperation.batchDeletePlaceholder') }}</span>
      </div>
      <div class="menu_item" @click="emit('clear-selected-placeholders')">
        <span>{{ t('account.batchOperation.clearPlaceholder') }}</span>
      </div>
    </template>
    <div class="menu_item" @click="emit('clear-all-placeholders')">
      <span>{{ t('account.batchOperation.clearContent') }}</span>
    </div>
  </div>
</template>

<style scoped>
.context_menu {
  position: fixed;
  z-index: 9999;
  min-width: 150px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  box-shadow: var(--el-box-shadow);
}

.menu_item {
  display: flex;
  align-items: center;
  padding: 8px 12px;
  cursor: pointer;
  color: var(--el-text-color-primary);
}

.menu_item:hover {
  background: var(--el-fill-color-light);
}

.batch_add_input {
  display: inline-flex;
  align-items: center;
}
</style>
