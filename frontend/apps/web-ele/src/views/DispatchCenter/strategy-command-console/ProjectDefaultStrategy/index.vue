<script lang="ts" setup>
/**
 * ProjectDefaultStrategy — 项目默认策略面板
 *
 * 策略指挥台在「未选中任何事件」时展示：
 * - 默认策略（出入场节奏 / 操作频率）+ 风控策略：复用事件表单的 Section 组件
 * - L2 动态响应：仅暴露后端 DynamicResponseConfig 已有字段（monitorMetric / maxDevices / adjustmentIntervalSeconds）
 * 保存后只对「之后新建的事件」生效，已存在的事件不受影响（可在选中事件时「恢复为项目默认」）。
 */
import { computed, nextTick, reactive, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';
import { storeToRefs } from 'pinia';

import { useDispatchTaskStore } from '#/store';

import BehavioralStrategy from '../BehavioralStrategy/index.vue';
import { strategyView } from '../projectStrategy';

const dispatchStore = useDispatchTaskStore();
const { isTimelineLocked, projectStrategy, projectStrategyStatus, selectedProject } =
  storeToRefs(dispatchStore);

const behavioralRef = ref<InstanceType<typeof BehavioralStrategy>>();
const saving = ref(false);

/** L2 动态响应表单（只含后端已有字段） */
const dynamicResponse = reactive<{
  adjustmentIntervalSeconds: null | number;
  maxDevices: null | number;
  monitorMetric: string;
}>({ adjustmentIntervalSeconds: null, maxDevices: null, monitorMetric: '' });

/** 把 store 里的项目策略回填到表单 */
function populate() {
  const strategy = projectStrategy.value;
  const view = strategyView(strategy, strategy);
  behavioralRef.value?.defaultStrategyRef?.setValues(view);
  behavioralRef.value?.riskControlRef?.setValues(view);
  const dr = strategy.dynamicResponse;
  dynamicResponse.monitorMetric = dr?.monitorMetric ?? '';
  dynamicResponse.maxDevices = dr?.maxDevices ?? null;
  dynamicResponse.adjustmentIntervalSeconds = dr?.adjustmentIntervalSeconds ?? null;
}

watch(
  [projectStrategy, selectedProject],
  () => {
    // 等 Section 内的表单挂载完成后再回填
    nextTick(() => nextTick(populate));
  },
  { deep: true, immediate: true },
);

const loadFailed = computed(() => projectStrategyStatus.value === 'error');

async function handleSave() {
  if (!selectedProject.value) return;
  const sections = [
    behavioralRef.value?.defaultStrategyRef,
    behavioralRef.value?.riskControlRef,
  ];
  const results = await Promise.all(
    sections.map((s) => (s?.validate ? s.validate() : true)),
  );
  if (results.includes(false)) {
    ElMessage.warning($t('dispatchCenter.strategyConsole.validationFailed'));
    return;
  }
  const values = await Promise.all(
    sections.map((s) => (s?.getValues ? s.getValues() : {})),
  );
  const strategy: Record<string, any> = Object.assign({}, ...values);
  // 未填写的 L2 字段不提交，避免写入空串
  const dr: Record<string, any> = {};
  if (dynamicResponse.monitorMetric.trim()) {
    dr.monitorMetric = dynamicResponse.monitorMetric.trim();
  }
  if (dynamicResponse.maxDevices != null) dr.maxDevices = dynamicResponse.maxDevices;
  if (dynamicResponse.adjustmentIntervalSeconds != null) {
    dr.adjustmentIntervalSeconds = dynamicResponse.adjustmentIntervalSeconds;
  }
  if (Object.keys(dr).length > 0) strategy.dynamicResponse = dr;

  saving.value = true;
  try {
    await dispatchStore.saveProjectStrategy(strategy);
    ElMessage.success($t('dispatchCenter.strategyConsole.projectStrategySaved'));
  } catch (error) {
    console.warn('[ProjectDefaultStrategy] 保存失败:', error);
    ElMessage.error($t('dispatchCenter.strategyConsole.projectStrategySaveFailed'));
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <div class="project-default-strategy flex h-full flex-col">
    <div class="flex-1 overflow-y-auto">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="mb-2"
        :title="$t('dispatchCenter.strategyConsole.projectStrategyHint')"
      />
      <el-alert
        v-if="loadFailed"
        type="warning"
        :closable="false"
        show-icon
        class="mb-2"
        :title="$t('dispatchCenter.strategyConsole.projectStrategyLoadFailed')"
      />

      <BehavioralStrategy ref="behavioralRef" />

      <!-- L2 动态响应 -->
      <el-divider content-position="left">
        {{ $t('dispatchCenter.strategyConsole.dynamicResponse') }}
      </el-divider>
      <el-form label-position="top" :disabled="isTimelineLocked" class="px-1">
        <el-form-item :label="$t('dispatchCenter.strategyConsole.drMonitorMetric')">
          <el-input
            v-model="dynamicResponse.monitorMetric"
            clearable
            :placeholder="$t('dispatchCenter.strategyConsole.drMonitorMetricPlaceholder')"
          />
        </el-form-item>
        <el-form-item :label="$t('dispatchCenter.strategyConsole.drMaxDevices')">
          <el-input-number
            v-model="dynamicResponse.maxDevices"
            :min="1"
            :step="1"
            controls-position="right"
            class="w-full"
          />
        </el-form-item>
        <el-form-item :label="$t('dispatchCenter.strategyConsole.drAdjustInterval')">
          <el-input-number
            v-model="dynamicResponse.adjustmentIntervalSeconds"
            :min="1"
            :step="1"
            controls-position="right"
            class="w-full"
          >
            <template #suffix>S</template>
          </el-input-number>
        </el-form-item>
        <div class="text-xs text-gray-400">
          {{ $t('dispatchCenter.strategyConsole.drNote') }}
        </div>
      </el-form>
    </div>

    <el-button
      v-if="!isTimelineLocked"
      type="primary"
      class="w-full flex-shrink-0"
      :loading="saving"
      @click="handleSave"
    >
      {{ $t('dispatchCenter.strategyConsole.saveProjectStrategy') }}
    </el-button>
  </div>
</template>
