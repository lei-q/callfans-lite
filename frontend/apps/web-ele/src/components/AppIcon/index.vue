<script setup lang="ts">
import { computed } from 'vue';

/**
 * 统一图标组件：渲染 iconfont Symbol 精灵中的图标
 * - 开发环境：vite 插件注入阿里图标库 CDN 的 sprite 脚本
 * - 其他环境：使用 src/assets/iconfont/iconfont.js 下载的 sprite
 * - 单色图标继承 currentColor，多色图标（徽标 / 品牌 / 文件类型）保留原色
 *
 * name 可传 `search` 或 `icon-search`
 */
const props = withDefaults(
  defineProps<{
    /** 图标名，可传 `search` 或 `icon-search` */
    name: string;
    /** 图标尺寸，默认 1em，跟随父级字号 */
    size?: number | string;
    /** 悬浮提示文案 */
    title?: string;
  }>(),
  { size: '1em', title: '' },
);

/**
 * 图标库对「数字开头 / 重名文件」会自动改名，这里映射回项目内使用的名字：
 * - 27.svg  → a-27
 * - AIGC.svg（与 aigc.svg 大小写冲突，物理文件名为 AIGC-2.svg）→ AIGC-2
 */
const NAME_ALIAS: Record<string, string> = {
  '27': 'a-27',
  'AIGC': 'AIGC-2',
};

const rawName = computed(() =>
  props.name.startsWith('icon-') ? props.name.slice(5) : props.name,
);

/** 把 icon-xxx 类名挂回 DOM，兼容历史 `.icon-xxx` 选择器 */
const iconClass = computed(() => `icon-${rawName.value}`);

const symbolId = computed(
  () => `icon-${NAME_ALIAS[rawName.value] ?? rawName.value}`,
);

/** 数字尺寸补 px：Vue 的 style 不会自动加单位，裸数字会被浏览器当非法值丢弃 */
const iconSize = computed(() =>
  typeof props.size === 'number' ? `${props.size}px` : props.size,
);
</script>

<template>
  <svg
    aria-hidden="true"
    :class="['app-icon', iconClass]"
    :style="{ width: iconSize, height: iconSize }"
  >
    <title v-if="title">{{ title }}</title>
    <use :href="`#${symbolId}`" />
  </svg>
</template>

<style scoped>
.app-icon {
  display: inline-block;
  flex-shrink: 0;
  overflow: hidden;
  vertical-align: -0.15em;
  fill: currentColor;
}
</style>
