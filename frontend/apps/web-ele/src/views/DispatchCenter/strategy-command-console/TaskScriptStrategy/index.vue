<script lang="ts" setup>
/**
 * TaskScriptStrategy — 「任务脚本」只读面板
 *
 * 作为策略指挥台「任务脚本」标签页的内容容器，复用 TaskForm 组件，
 * 以禁用（disabled）态回显当前选中事件的任务脚本数据（应用/任务类型/标签/动态字段）。
 *
 * 与 EventInfoStrategy 一致：本面板为只读，不参与 handleUpdate 更新流程，
 * 仅通过 defineExpose 暴露子组件 ref 供父组件潜在调用。
 *
 * @module DispatchCenter/strategy-command-console/TaskScriptStrategy
 */
import { computed, nextTick, ref, watch } from 'vue';

import { storeToRefs } from 'pinia';

import { useDispatchTaskStore } from '#/store';
import TaskForm from '#/views/DispatchCenter/components/TaskForm/index.vue';

const dispatchStore = useDispatchTaskStore();
const { selectedEvent, selectedProjectDetail } = storeToRefs(dispatchStore);

const taskScriptRef = ref<InstanceType<typeof TaskForm>>();

/** 当前项目业务场景（直接使用后端枚举 PROJECT_BUSINESS 编码）；无业务时不传，保持全量 */
const projectBizTypes = computed(() => {
  const business = selectedProjectDetail.value?.business;
  return business ? [business] : undefined;
});

watch(
  selectedEvent,
  (event) => {
    // immediate 时子组件 ref 尚未绑定，需 nextTick 待 DOM 渲染完成后再回显
    nextTick(async () => {
      if (!event) {
        taskScriptRef.value?.reset();
        return;
      }

      const raw = event as Record<string, any>;
      // 任务脚本数据：taskData 仅含 tagId 与动态字段，programId / appId 需从事件顶层补充
      const taskData = raw.taskData ?? {};
      const programId = raw.programId ?? taskData?.programId;
      const appId = raw.appId ?? dispatchStore.selectedProjectDetail?.appId;

      // 无任务类型（programId）时清空旧动态列，避免残留上一事件内容
      if (programId === null || programId === undefined) {
        taskScriptRef.value?.reset();
        return;
      }

      const tsData: Record<string, any> = { ...taskData, programId };
      if (appId) {
        tsData.appId = appId;
      }

      taskScriptRef.value?.setValues({ taskData: tsData });
      // setValues 不触发 programId onChange → 手动加载动态列并等待完成
      await taskScriptRef.value?.loadProgramColumns?.(programId);
    });
  },
  { immediate: true },
);

defineExpose({ taskScriptRef });
</script>

<template>
  <div class="task-script-strategy">
    <TaskForm ref="taskScriptRef" :biz-types="projectBizTypes" disabled />
  </div>
</template>

<style lang="scss" scoped>
.task-script-strategy {
  padding: 8px 0;
}
</style>
