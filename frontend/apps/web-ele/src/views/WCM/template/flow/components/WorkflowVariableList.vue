<script setup lang="ts">
import { $t } from '@vben/locales';

const props = withDefaults(
  defineProps<{
    workflowParams?: Array<Record<string, any>>;
  }>(),
  {
    workflowParams: () => [],
  },
);

const emit = defineEmits<{
  (e: 'select', displayValue: string, data: Record<string, any>): void;
}>();

function selectVariable(param: Record<string, any>) {
  const displayName =
    param.paramType === 'response'
      ? `${param.nodeName}.${$t('wcm.responseResult')}.${param.displayName}`
      : `${param.nodeName}.${param.displayName}`;
  const displayValue = `${param.componentType}#${param.paramName}`;
  emit('select', displayValue, {
    ...param,
    displayValue,
    displayName,
    type: 'workflow',
    paramType: param.paramType,
  });
}
</script>

<template>
  <div class="workflow-variable-list">
    <div class="section-title">{{ $t('wcm.workflowVariables') }}</div>
    <div class="variable-list">
      <div
        v-for="(param, index) in workflowParams"
        :key="`workflow-${index}`"
        class="variable-item"
        @click="selectVariable(param)"
      >
        <div class="variable-info">
          <div class="variable-name">
            {{ param.nodeName }}.{{ param.displayName }}
          </div>
          <div
            class="param-type-tag"
            :class="
              param.paramType === 'request' ? 'request-tag' : 'response-tag'
            "
          >
            {{
              param.paramType === 'request'
                ? $t('wcm.request')
                : $t('wcm.response')
            }}
          </div>
        </div>
      </div>
    </div>
    <div v-if="workflowParams.length === 0" class="empty-state">
      <el-empty :description="$t('wcm.noWorkflowVariables')" />
    </div>
  </div>
</template>

<style scoped>
.workflow-variable-list {
  margin-bottom: 20px;
}

.section-title {
  padding-bottom: 4px;
  margin-bottom: 8px;
  font-size: 14px;
  font-weight: 600;
  color: #262626;
  border-bottom: 1px solid #f0f0f0;
}

.variable-list {
  max-height: 300px;
  overflow-y: auto;
}

.variable-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 1px 12px;
  margin-bottom: 6px;
  cursor: pointer;
  border: 1px solid #f0f0f0;
  border-radius: 6px;
  transition: all 0.2s ease;
}

.variable-item:hover {
  background-color: #f6ffed;
}

.variable-info {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: space-between;
}

.variable-name {
  margin-bottom: 4px;
  font-size: 14px;
  font-weight: 500;
  color: #262626;
}

.param-type-tag {
  padding: 2px 6px;
  margin-left: 8px;
  font-size: 11px;
  font-weight: 500;
  border-radius: 10px;
}

.request-tag {
  color: #1890ff;
  background-color: #e6f7ff;
  border: 1px solid #91d5ff;
}

.response-tag {
  color: #52c41a;
  background-color: #f6ffed;
  border: 1px solid #b7eb8f;
}

.empty-state {
  padding: 40px 0;
  text-align: center;
}
</style>
