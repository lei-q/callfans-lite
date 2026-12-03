<template>
  <IndexAll
    ref="innerRef"
    :width-small="widthSmall"
    :width-large="widthLarge"
    :enable-selection="true"
  />
</template>

<script setup lang="ts">
import { ref } from 'vue';

import IndexAll from './indexAll.vue';

withDefaults(
  defineProps<{
    widthSmall?: number | string;
    widthLarge?: number | string;
  }>(),
  {
    widthLarge: 390,
    widthSmall: 134,
  },
);

const innerRef = ref<any>(null);

async function setScropt(params: Record<string, any>) {
  await innerRef.value?.setScropt?.(params);
}

function batchRotateScreen() {
  innerRef.value?.batchRotateScreen?.();
}

defineExpose({
  setScropt,
  batchRotateScreen,
});
</script>
