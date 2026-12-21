<script setup lang="ts">
import { computed, ref, watch } from 'vue';

import { formatProcessUrl } from '#/utils/asset-url';

import type { PlatformAccount } from '../data';

const props = withDefaults(
  defineProps<{
    /** 接口 appIcon */
    appIcon?: string;
    account?: PlatformAccount | null;
    size?: number;
    /** 无阴影（右侧详情等场景） */
    plain?: boolean;
  }>(),
  {
    size: 18,
    plain: false,
  },
);

const broken = ref(false);

const resolvedPath = computed(
  () => props.appIcon || props.account?.appIcon || '',
);

const src = computed(() => {
  if (broken.value || !resolvedPath.value) return '';
  return formatProcessUrl(resolvedPath.value) || '';
});

watch(resolvedPath, () => {
  broken.value = false;
});
</script>

<template>
  <img
    v-if="src"
    class="platform-logo"
    :class="{ plain }"
    :src="src"
    :style="{ width: `${size}px`, height: `${size}px` }"
    alt=""
    @error="broken = true"
  />
  <slot v-else />
</template>

<style scoped>
.platform-logo {
  display: block;
  flex-shrink: 0;
  box-sizing: border-box;
  object-fit: contain;
  border-radius: 4px;
  border: 1px solid rgb(0 0 0 / 12%);
  box-shadow: 0 1px 3px rgb(0 0 0 / 14%);

  html.dark &:not(.plain) {
    border-color: rgb(255 255 255 / 38%);
    box-shadow:
      0 0 0 1px rgb(255 255 255 / 8%),
      0 2px 6px rgb(0 0 0 / 45%);
  }

  &.plain {
    border: none;
    box-shadow: none;
  }
}
</style>
