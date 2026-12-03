<script setup lang="ts">
import TextLibraryVariableList from './TextLibraryVariableList.vue';
import TemplateVariableList from './TemplateVariableList.vue';
import WorkflowVariableList from './WorkflowVariableList.vue';

const props = withDefaults(
  defineProps<{
    allNodesParams?: Array<Record<string, any>>;
    componentId?: number | string;
    componentLibrary?: boolean;
    currentRowId?: string;
    flowLibrary?: boolean;
    onlyTextLibrary?: boolean;
    textLibrary?: boolean;
    visible?: boolean;
  }>(),
  {
    allNodesParams: () => [],
    componentId: '',
    componentLibrary: false,
    currentRowId: '',
    flowLibrary: false,
    onlyTextLibrary: false,
    textLibrary: true,
    visible: false,
  },
);

const emit = defineEmits<{
  (e: 'select', variableText: string, variableData: Record<string, any>): void;
  (e: 'update:visible', value: boolean): void;
}>();

function handleVariableSelect(
  variableText: string,
  variableData: Record<string, any>,
) {
  emit('select', variableText, variableData);
  handleCancel();
}

function handleCancel() {
  emit('update:visible', false);
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    class="wcm-variable-selector-dialog"
    :title="$t('wcm.selectVariable')"
    width="600px"
    append-to-body
    :show-close="true"
    :show-footer="false"
    destroy-on-close
    @update:model-value="emit('update:visible', $event)"
    @close="handleCancel"
  >
    <div class="variable-selector">
      <WorkflowVariableList
        v-if="flowLibrary"
        :workflow-params="allNodesParams"
        @select="handleVariableSelect"
      />
      <TextLibraryVariableList
        v-if="textLibrary"
        :only-text-library="onlyTextLibrary"
        :current-row-id="currentRowId"
        @select="handleVariableSelect"
      />
      <TemplateVariableList
        v-if="componentLibrary"
        :component-id="componentId"
        @select="handleVariableSelect"
      />
    </div>
  </el-dialog>
</template>

<style scoped>
.variable-selector {
  padding: 8px 0;
}
</style>
