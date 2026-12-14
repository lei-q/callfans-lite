<script setup lang="ts">
import type { Component } from 'vue';

import { computed } from 'vue';

import { IconDefault, IconifyIcon } from '@vben-core/icons';
import {
  isFunction,
  isHttpUrl,
  isObject,
  isString,
} from '@vben-core/shared/utils';

const props = defineProps<{
  // 没有是否显示默认图标
  fallback?: boolean;
  icon?: Component | Function | string;
}>();

const isRemoteIcon = computed(() => {
  return isString(props.icon) && isHttpUrl(props.icon);
});

const isComponent = computed(() => {
  const { icon } = props;
  return !isString(icon) && (isObject(icon) || isFunction(icon));
});

// 阿里 iconfont 图标：约定格式为 `iconfont:<symbol 名称>`
// 使用 SVG symbol 方式渲染，以支持 iconfont 中的多色图标
const isIconfontIcon = computed(() => {
  return isString(props.icon) && props.icon.startsWith('iconfont:');
});

const iconfontName = computed(() => {
  if (!isIconfontIcon.value) {
    return '';
  }
  return (props.icon as string).slice('iconfont:'.length);
});
</script>

<template>
  <component :is="icon as Component" v-if="isComponent" v-bind="$attrs" />
  <img v-else-if="isRemoteIcon" :src="icon as string" v-bind="$attrs" />
  <svg
    v-else-if="isIconfontIcon"
    aria-hidden="true"
    class="vben-iconfont"
    v-bind="$attrs"
  >
    <use :href="`#${iconfontName}`" />
  </svg>
  <IconifyIcon v-else-if="icon" v-bind="$attrs" :icon="icon as string" />
  <IconDefault v-else-if="fallback" v-bind="$attrs" />
</template>

<style scoped>
.vben-iconfont {
  width: 1em;
  height: 1em;
  overflow: hidden;
  vertical-align: -0.15em;
  fill: currentColor;
}
</style>
