<script lang="ts" setup>
/**
 * ContentStrategy — 内容策略配置面板
 *
 * 封装内容策略 Section 组件，作为策略指挥台"内容策略"Tab 的内容容器。
 *
 * handleImmediateQueueJump 由父组件 strategy-command-console/index.vue 通过 provide 注入，
 * 复用 handleUpdate 的数据收集与合并逻辑。
 *
 * @module DispatchCenter/strategy-command-console/ContentStrategy
 */
import { ref } from 'vue';
import ContentStrategySection from '#/views/DispatchCenter/components/multi-track-timeline/components/ContentStrategySection.vue';

defineProps<{
  projectStatus?: string;
  eventId?: string;
}>();

const contentStrategyRef = ref<InstanceType<typeof ContentStrategySection>>();

defineExpose({
  contentStrategyRef,
});
</script>

<template>
  <div class="event-form-drawer flex flex-col gap-4">
    <ContentStrategySection ref="contentStrategyRef" activeName="contentStrategy" class="customize_collapse" :project-status="projectStatus" :event-id="eventId" />
  </div>
</template>

<style lang="scss" scoped>
.event-form-drawer {
  padding: 8px 0;
}
</style>
