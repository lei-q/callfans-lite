<script lang="ts" setup>
import { defineAsyncComponent } from 'vue';
import { useRoute } from 'vue-router';

import { platformPage } from '#/views/Platform/page-map';

const route = useRoute();
const viewModules = import.meta.glob('./**/*.vue');
/**
 * KeepAlive 场景下 useRoute() 会随全局路由变化而变化。
 * 这里在首次渲染时固定 rawComponent，避免缓存页被切换路由时替换内部组件。
 */
const rawComponent = String(route.meta?.rawComponent ?? '')
  .trim()
  .replace(/^\.\//, '')
  .replace(/^\//, '');

const platformMenuId =
  Number(route.meta?.appId) === 15 ? Number(String(route.name ?? '').replace(/\D/g, '')) : 0;
const platformComponent = platformMenuId ? platformPage(platformMenuId) : null;

const key = rawComponent ? `./${rawComponent}/index.vue` : '';
const resolvedComponent =
  platformComponent
    ? platformComponent
    : key && key in viewModules
    ? defineAsyncComponent((viewModules as Record<string, any>)[key])
    : null;
</script>

<template>
  <component v-if="resolvedComponent" :is="resolvedComponent" />
  <div v-else />
</template>
