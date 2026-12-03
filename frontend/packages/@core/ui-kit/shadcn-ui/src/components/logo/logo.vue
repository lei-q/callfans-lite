<script setup lang="ts">
import type { CSSProperties } from 'vue';

import { computed } from 'vue';

interface Props {
  /**
   * @zh_CN 是否收起文本
   */
  collapsed?: boolean;
  /**
   * @zh_CN Logo 图片适应方式
   */
  fit?: 'contain' | 'cover' | 'fill' | 'none' | 'scale-down';
  /**
   * @zh_CN Logo 跳转地址
   */
  href?: string;
  /**
   * @zh_CN Logo 图片显示高度（px），宽度按资源比例自适应（避免横向长条图被塞进正方形后极扁）
   */
  logoSize?: number;
  /**
   * @zh_CN Logo 图标
   */
  src?: string;
  /**
   * @zh_CN Logo 文本
   */
  text: string;
  /**
   * @zh_CN Logo 主题
   */
  theme?: string;
}

defineOptions({
  name: 'VbenLogo',
});

const props = withDefaults(defineProps<Props>(), {
  collapsed: false,
  href: 'javascript:void 0',
  logoSize: 32,
  src: '',
  theme: 'light',
  fit: 'cover',
});

const logoWrapStyle = computed(
  (): CSSProperties => ({
    height: `${props.logoSize}px`,
    maxWidth: '100%',
  }),
);

const logoImgStyle = computed(
  (): CSSProperties => ({
    objectFit: props.fit,
  }),
);
</script>

<template>
  <div :class="theme" class="flex h-full items-center text-lg">
    <a
      :class="$attrs.class"
      :href="href"
      class="flex h-full items-center gap-2 overflow-hidden px-3 text-lg leading-normal transition-all duration-500"
    >
      <div
        v-if="src"
        class="relative flex max-w-full shrink-0 items-center justify-center"
        :style="logoWrapStyle"
      >
        <img
          :alt="text"
          :src="src"
          class="block max-h-full w-auto max-w-full select-none"
          :style="logoImgStyle"
          draggable="false"
        />
      </div>
      <template v-if="!collapsed">
        <slot name="text">
          <span class="text-foreground truncate text-nowrap font-semibold">
            {{ text }}
          </span>
        </slot>
      </template>
    </a>
  </div>
</template>
