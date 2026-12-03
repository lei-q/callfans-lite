<script setup lang="ts">
import { computed } from 'vue';

import { $t } from '@vben/locales';

const props = withDefaults(
  defineProps<{
    nodeData?: Record<string, any>;
    tableRowId?: string;
  }>(),
  {
    nodeData: () => ({}),
    tableRowId: '',
  },
);

const emit = defineEmits<{
  paramChange: [payload: Record<string, any>];
}>();

const nodeStyle = computed(() => {
  if (!props.nodeData) {
    return {
      borderColor: '#d3adf7',
      backgroundColor: '#d3adf720',
    };
  }
  const color = props.nodeData.componentColor || '#d3adf7';
  return {
    borderColor: color,
    backgroundColor: `${color}20`,
    boxShadow: `0 2px 8px ${color}20`,
  };
});

const hasWorkflowRequest = computed(
  () => (props.nodeData?.workflowRequest?.length || 0) > 0,
);

function saveParamValue(param: Record<string, any>, value: unknown) {
  if (param.type === 'checkbox') {
    param.selectedOptions = value;
  } else {
    param.value = value;
  }
  emit('paramChange', { param, value, nodeData: props.nodeData });
}
</script>

<template>
  <div v-if="nodeData" class="aigc-config-wrapper">
    <div
      class="config-header"
      :style="{ color: nodeData.componentColor }"
    >
      {{ nodeData.componentName }}
    </div>
    <div class="aigc-config-node" :style="nodeStyle">
      <div class="node-content">
        <div v-if="hasWorkflowRequest" class="preview-controls">
          <div
            v-for="param in nodeData.workflowRequest"
            :key="param.id"
            class="preview-control-item"
          >
            <label class="preview-label">
              <span v-if="param.required" class="required-asterisk">*</span>
              {{ param.displayName }}
            </label>
            <div class="preview-control">
              <span
                v-if="param.type === 'widget'"
                class="widget-type-indicator"
              >
                {{ $t('textLibrary.widgetType') }}
              </span>
              <el-input
                v-else-if="param.type === 'text'"
                v-model="param.value"
                size="small"
                :placeholder="
                  param.required
                    ? $t('textLibrary.requiredPlaceholder')
                    : $t('textLibrary.optionalPlaceholder')
                "
                @change="saveParamValue(param, param.value)"
              />
              <el-select
                v-else-if="param.type === 'dropdown'"
                v-model="param.value"
                size="small"
                :placeholder="$t('common.pleaseSelect')"
                style="width: 100%"
                @change="saveParamValue(param, param.value)"
              >
                <el-option
                  v-for="option in param.options || []"
                  :key="option.value"
                  :label="option.display"
                  :value="option.value"
                />
              </el-select>
              <el-radio-group
                v-else-if="param.type === 'radio'"
                v-model="param.value"
                size="small"
                @change="saveParamValue(param, param.value)"
              >
                <el-radio
                  v-for="option in param.options || []"
                  :key="option.value"
                  :value="option.value"
                >
                  {{ option.display }}
                </el-radio>
              </el-radio-group>
              <el-checkbox-group
                v-else-if="param.type === 'checkbox'"
                v-model="param.selectedOptions"
                @change="saveParamValue(param, param.selectedOptions)"
              >
                <el-checkbox
                  v-for="option in param.options || []"
                  :key="option.value"
                  :value="option.value"
                >
                  {{ option.display }}
                </el-checkbox>
              </el-checkbox-group>
            </div>
          </div>
        </div>
        <div v-else class="default-content">
          <span class="default-text">
            {{ nodeData.componentName || $t('textLibrary.dynamicConfig') }}
          </span>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped lang="less">
.aigc-config-wrapper {
  width: 100%;
  max-width: 320px;
}

.config-header {
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 12px;
}

.aigc-config-node {
  border: 1px solid;
  border-radius: 6px;
  overflow: hidden;
}

.node-content {
  padding: 12px;
}

.preview-controls {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.preview-control-item {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}

.preview-label {
  font-size: 12px;
  color: var(--el-text-color-primary);
  min-width: 72px;
  flex-shrink: 0;
}

.required-asterisk {
  color: var(--el-color-danger);
  margin-right: 4px;
}

.preview-control {
  flex: 1;
  min-width: 0;
}

.widget-type-indicator {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
  padding: 4px 8px;
  border-radius: 4px;
  border: 1px solid var(--el-border-color);
}

.default-content {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 40px;
}

.default-text {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
