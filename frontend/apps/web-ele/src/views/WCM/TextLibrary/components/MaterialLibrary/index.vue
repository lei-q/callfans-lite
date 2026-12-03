<script setup lang="ts">
import { ref } from 'vue';

import AigcFileDrawer from '#/components/AIGC/file/index.vue';

const props = withDefaults(
  defineProps<{
    multiple?: boolean;
  }>(),
  {
    multiple: false,
  },
);

const emit = defineEmits<{
  updateCell: [url: string];
  updateCellAll: [urls: string[]];
}>();

const drawerRef = ref<InstanceType<typeof AigcFileDrawer>>();

function open() {
  drawerRef.value?.open();
}

function onSubmit(rows: Array<Record<string, any>>) {
  const urls = rows.map((row) => row.fileUrl).filter(Boolean);
  if (props.multiple) {
    emit('updateCellAll', urls);
  } else if (urls[0]) {
    emit('updateCell', urls[0]);
  }
}

defineExpose({ open });
</script>

<template>
  <AigcFileDrawer ref="drawerRef" @submit-after="onSubmit" />
</template>
