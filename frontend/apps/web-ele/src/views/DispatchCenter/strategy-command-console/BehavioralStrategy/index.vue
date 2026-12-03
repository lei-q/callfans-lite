<script lang="ts" setup>
/**
 * BehavioralStrategy — 行为策略配置面板
 *
 * 封装默认策略（高级）和风控策略两个 Section 组件，
 * 作为策略指挥台"行为策略"Tab 的内容容器。
 *
 * 通过 defineExpose 暴露子组件 ref，供父组件调用 setValues/getValues/reset 等方法。
 *
 * @module DispatchCenter/strategy-command-console/BehavioralStrategy
 */
import { ref } from 'vue';
import DefaultStrategySection from '#/views/DispatchCenter/components/multi-track-timeline/components/DefaultStrategySection.vue';
import RiskControlSection from '#/views/DispatchCenter/components/multi-track-timeline/components/RiskControlSection.vue';

const defaultStrategyRef = ref<InstanceType<typeof DefaultStrategySection>>();
const riskControlRef = ref<InstanceType<typeof RiskControlSection>>();

defineExpose({
  defaultStrategyRef,
  riskControlRef,
});
</script>

<template>
  <div class="event-form-drawer flex flex-col gap-4">
    <DefaultStrategySection
      ref="defaultStrategyRef"
      activeName="defaultStrategy"
    />
    <RiskControlSection ref="riskControlRef" activeName="riskControl" />
  </div>
</template>

<style lang="scss" scoped>
.event-form-drawer {
  padding: 8px 0;
}
</style>
