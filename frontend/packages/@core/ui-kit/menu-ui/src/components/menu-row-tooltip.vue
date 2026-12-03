<script lang="ts" setup>
import type { TooltipContentProps } from 'radix-vue';

import type { ClassType } from '@vben-core/typings';

import {
  Tooltip,
  TooltipContent,
  TooltipTrigger,
} from '@vben-core/shadcn-ui';

interface Props {
  contentClass?: ClassType;
  side?: TooltipContentProps['side'];
}

withDefaults(defineProps<Props>(), {
  side: 'right',
});
</script>

<template>
  <Tooltip>
    <TooltipTrigger as-child tabindex="-1">
      <slot name="trigger"></slot>
    </TooltipTrigger>
    <TooltipContent
      :class="contentClass"
      :side="side"
      class="side-content text-popover-foreground bg-accent rounded-md"
    >
      <slot></slot>
    </TooltipContent>
  </Tooltip>
</template>
