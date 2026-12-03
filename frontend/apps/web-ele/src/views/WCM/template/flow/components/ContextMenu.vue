<script setup lang="ts">
import { computed } from 'vue';

import { $t } from '@vben/locales';
import { Delete } from '@element-plus/icons-vue';

const props = withDefaults(
  defineProps<{
    targetItem?: any;
    targetType?: string;
    visible?: boolean;
    x?: number;
    y?: number;
  }>(),
  {
    targetItem: null,
    targetType: '',
    visible: false,
    x: 0,
    y: 0,
  },
);

const emit = defineEmits<{
  (e: 'close'): void;
  (e: 'delete', payload: { item: any; type: string }): void;
}>();

const canShowMenu = computed(() => {
  if (props.targetType === 'edge') return true;
  if (props.targetType === 'node' && props.targetItem) {
    const nodeText = props.targetItem.attrs?.label?.text;
    return (
      nodeText !== $t('wcm.startNode') && nodeText !== $t('wcm.endNode')
    );
  }
  return true;
});

function deleteItem() {
  emit('delete', { type: props.targetType, item: props.targetItem });
  emit('close');
}
</script>

<template>
  <div
    v-if="visible && canShowMenu && targetType"
    class="context-menu"
    :style="{ left: `${x}px`, top: `${y}px` }"
    @click.stop
  >
    <div class="menu-item" @click="deleteItem">
      <el-icon class="menu-icon"><Delete /></el-icon>
      <span>{{
        targetType === 'node' ? $t('wcm.deleteNode') : $t('wcm.deleteEdge')
      }}</span>
    </div>
  </div>
</template>

<style scoped>
.context-menu {
  position: fixed;
  z-index: 9999;
  min-width: 120px;
  user-select: none;
  background: white;
  border: 1px solid #e8e8e8;
  border-radius: 6px;
  box-shadow: 0 3px 12px rgb(0 0 0 / 15%);
}

.menu-item {
  display: flex;
  align-items: center;
  padding: 8px;
  font-size: 14px;
  color: #333;
  cursor: pointer;
  transition: background-color 0.2s;
}

.menu-item:hover {
  color: #ff4d4f;
  background-color: #f5f5f5;
}

.menu-icon {
  margin-right: 8px;
  font-size: 16px;
  color: #ff4d4f;
}
</style>
