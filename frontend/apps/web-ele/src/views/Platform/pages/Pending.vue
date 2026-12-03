<script lang="ts" setup>
defineProps<{ name: string; reason: string }>();
</script>

<template>
  <el-empty :description="`「${name}」还没有对接`">
    <p class="pd">{{ reason }}</p>
  </el-empty>
</template>

<style scoped>
.pd { max-width: 420px; margin: 0; color: var(--el-text-color-secondary); font-size: 13px; line-height: 1.7; }
</style>
