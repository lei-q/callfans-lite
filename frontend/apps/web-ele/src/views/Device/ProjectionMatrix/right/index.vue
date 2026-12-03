<template>
  <div class="right_wrap">
    <ScrcpyList :width-small="widthSmall" :width-large="widthLarge" />
  </div>
</template>

<script setup lang="ts">
import ScrcpyList from '../components/ScrcpyList/indexAll.vue';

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
</script>

<style lang="less" scoped>
.right_wrap {
  width: 100%;
}
</style>
