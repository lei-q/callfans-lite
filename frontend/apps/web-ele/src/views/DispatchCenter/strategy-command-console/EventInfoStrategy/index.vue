<script lang="ts" setup>
/**
 * EventInfoStrategy — 「事件信息」只读面板
 *
 * 作为策略指挥台「事件信息」标签页的内容容器，集成三个既有 Section 组件，
 * 以禁用（disabled）态回显当前选中事件的基础信息（名称 / 设备 / 执行时间）。
 *
 * 与 BehavioralStrategy 一致：通过 defineExpose 暴露子组件 ref，
 * 供父组件潜在调用；本面板为只读，不参与策略更新流程。
 *
 * @module DispatchCenter/strategy-command-console/EventInfoStrategy
 */
import { storeToRefs } from 'pinia';
import { nextTick, ref, watch } from 'vue';

import { useDispatchTaskStore } from '#/store';
import EventInfoSection from '#/views/DispatchCenter/components/multi-track-timeline/components/EventInfoSection.vue';
import DeviceSelectionSection from '#/views/DispatchCenter/components/multi-track-timeline/components/DeviceSelectionSection.vue';
import ExecutionTimeSection from '#/views/DispatchCenter/components/multi-track-timeline/components/ExecutionTimeSection.vue';

const dispatchStore = useDispatchTaskStore();
const { selectedEvent } = storeToRefs(dispatchStore);

const eventInfoRef = ref<InstanceType<typeof EventInfoSection>>();
const deviceSelectionRef = ref<InstanceType<typeof DeviceSelectionSection>>();
const executionTimeRef = ref<InstanceType<typeof ExecutionTimeSection>>();

watch(
  selectedEvent,
  (event) => {
    // immediate 时子组件 ref 尚未绑定，需 nextTick 待 DOM 渲染完成后再回显
    nextTick(() => {
      if (!event) return;
      eventInfoRef.value?.setValues({ eventName: event.eventName ?? '' });
      deviceSelectionRef.value?.setValues({
        devices: event.devices ?? [],
        totalDevices: event.totalDevices ?? 1,
      });
      executionTimeRef.value?.setValues({
        executeCycle: event.executeCycle,
        executeTimeRange: [event.startTime, event.endTime],
      });
    });
  },
  { immediate: true },
);

defineExpose({ eventInfoRef, deviceSelectionRef, executionTimeRef });
</script>

<template>
  <div class="event-info-strategy flex flex-col gap-4">
    <EventInfoSection ref="eventInfoRef" disabled />
    <DeviceSelectionSection ref="deviceSelectionRef" disabled />
    <ExecutionTimeSection
      ref="executionTimeRef"
      disabled
      :event-status="selectedEvent?.eventStatus"
    />
  </div>
</template>

<style lang="scss" scoped>
.event-info-strategy {
  padding: 8px 0;
}
</style>
