<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';
import type { FormInstance, FormRules } from 'element-plus';

import { updateComponent } from '#/api';
import AppIcon from '#/components/AppIcon/index.vue';
import { useDictStore } from '#/store/dict';

interface ParamOption {
  display: string;
  value: string;
}

interface WorkflowParam {
  id: string;
  displayName: string;
  paramName: string;
  type: string;
  required: boolean;
  workflowNodeId: string;
  workflowNodeParams: string;
  options: ParamOption[];
  optionsHistory: Record<string, ParamOption[]>;
  mode: string;
}

interface WorkflowResponseItem {
  id?: string;
  displayName: string;
  paramName: string;
  workflowNodeId: string;
  workflowNodeParams: string;
  associatedEvent: string;
}

interface ComponentFormModel {
  componentId: string;
  componentName: string;
  engineType: string;
  componentJson: Record<string, unknown> | string;
  componentJsonStr: string;
  componentType: string;
  componentColor: string;
  workflowId: string;
  workflowRequest: WorkflowParam[];
  workflowResponse: WorkflowResponseItem[];
}

const props = withDefaults(
  defineProps<{
    visible?: boolean;
    editConfig?: Record<string, any> | null;
  }>(),
  {
    visible: false,
    editConfig: null,
  },
);

const emit = defineEmits<{
  (e: 'changeDrawerVisible', visible: boolean): void;
  (e: 'configAdded', config: Record<string, any>): void;
  (e: 'clearEditConfig'): void;
}>();

const dictStore = useDictStore();
const formRef = ref<FormInstance>();

const selectedColor = ref('#d3adf7');
/** 保存/关闭后强制重建表单，避免 el-form resetFields 仍显示上次内容 */
const formRenderKey = ref(0);
const colorOptions = [
  '#d3adf7',
  '#91d5ff',
  '#b7eb8f',
  '#ffe58f',
  '#ffadd2',
  '#d9d9d9',
  '#722ed1',
  '#52c41a',
];

const componentForm = ref<ComponentFormModel>({
  componentId: '',
  componentName: '',
  engineType: 'COMFYUI',
  componentJson: {},
  componentJsonStr: '',
  componentType: '',
  componentColor: '#d3adf7',
  workflowId: '',
  workflowRequest: [],
  workflowResponse: [],
});
const saving = ref(false);
const showResponseResult = ref(false);

const componentTypeOps = computed(() =>
  dictStore.getDictOptions('AIGC_FILE_TYPE'),
);
const engineTypeOps = computed(() => dictStore.getDictOptions('ENGINE_TYPE'));

const paramTypes = computed(() => [
  { value: 'text', label: $t('wcm.textBox') },
  { value: 'dropdown', label: $t('wcm.dropdown') },
  { value: 'radio', label: $t('wcm.radioButton') },
  { value: 'checkbox', label: $t('wcm.checkbox') },
  { value: 'widget', label: $t('wcm.widget') },
]);

const formRules = computed<FormRules>(() => ({
  componentName: [
    {
      required: true,
      message: $t('wcm.pleaseEnterComponentName'),
      trigger: 'change',
    },
    {
      max: 20,
      message: $t('wcm.maxCharacters', { max: 20 }),
      trigger: 'change',
    },
    {
      pattern: /^[^.]*$/,
      message: $t('wcm.noEnglishPeriod'),
      trigger: 'change',
    },
  ],
  componentType: [
    {
      required: true,
      message: $t('wcm.pleaseSelectComponentType'),
      trigger: 'change',
    },
  ],
  engineType: [
    {
      required: true,
      message: $t('wcm.pleaseSelectWorkflowEngine'),
      trigger: 'change',
    },
  ],
  componentJsonStr: [
    {
      required: true,
      message: $t('wcm.pleaseEnterComfyuiJsonConfig'),
      trigger: 'change',
    },
    {
      validator: (_rule, value, callback) => {
        if (!value || !isJSON(value)) {
          callback(new Error($t('wcm.pleaseEnterComfyuiJsonConfig')));
        } else {
          callback();
        }
      },
      trigger: 'change',
    },
  ],
  workflowId: [
    {
      required: true,
      message: $t('wcm.pleaseEnterWorkflowId'),
      trigger: 'change',
    },
  ],
  displayName: [
    {
      required: true,
      message: $t('wcm.pleaseEnterDisplayName'),
      trigger: ['change', 'blur'],
    },
    {
      max: 20,
      message: $t('wcm.maxCharacters', { max: 20 }),
      trigger: ['change', 'blur'],
    },
  ],
  paramName: [
    {
      required: true,
      message: $t('wcm.pleaseEnterParamName'),
      trigger: ['change', 'blur'],
    },
    {
      max: 20,
      message: $t('wcm.maxCharacters', { max: 20 }),
      trigger: ['change', 'blur'],
    },
  ],
  workflowNodeId: [
    {
      required: true,
      message: $t('wcm.pleaseEnterWorkflowNodeId'),
      trigger: ['change', 'blur'],
    },
    {
      max: 10,
      message: $t('wcm.maxCharacters', { max: 10 }),
      trigger: ['change', 'blur'],
    },
  ],
  workflowNodeParams: [
    {
      required: true,
      message: $t('wcm.pleaseEnterWorkflowNodeParams'),
      trigger: ['change', 'blur'],
    },
    {
      max: 50,
      message: $t('wcm.maxCharacters', { max: 50 }),
      trigger: ['change', 'blur'],
    },
  ],
}));

function isJSON(str: unknown): boolean {
  if (typeof str === 'string') {
    try {
      const obj = JSON.parse(str);
      return typeof obj === 'object' && !!obj;
    } catch {
      return false;
    }
  }
  return typeof str === 'object' && !!str;
}

function stringifyComponentJson(json: unknown): string {
  if (typeof json === 'string') {
    return json;
  }
  if (
    json &&
    typeof json === 'object' &&
    Object.keys(json as object).length > 0
  ) {
    try {
      return JSON.stringify(json, null, 2);
    } catch {
      return '';
    }
  }
  return '';
}

function parseComponentJson(str: string): Record<string, unknown> {
  if (!str?.trim()) {
    return {};
  }
  const parsed = JSON.parse(str);
  return typeof parsed === 'object' && parsed ? parsed : {};
}

function createEmptyForm(): ComponentFormModel {
  return {
    componentId: '',
    componentName: '',
    componentType: '',
    engineType: 'COMFYUI',
    componentJson: {},
    componentJsonStr: '',
    workflowId: '',
    componentColor: '#d3adf7',
    workflowRequest: [],
    workflowResponse: [],
  };
}

function fillFormData(configData: Record<string, any>) {
  if (!configData) return;

  const color = configData.componentColor || configData.color || '#d3adf7';
  componentForm.value = {
    ...createEmptyForm(),
    componentId: configData.componentId || configData.id || '',
    componentName: configData.componentName || configData.name || '',
    componentType: configData.componentType || configData.type || '',
    engineType: configData.engineType || 'COMFYUI',
    componentJson: configData.componentJson || configData.json || {},
    componentJsonStr: stringifyComponentJson(
      configData.componentJson || configData.json,
    ),
    workflowId: configData.workflowId || '',
    componentColor: color,
    workflowRequest: Array.isArray(configData.workflowRequest)
      ? JSON.parse(JSON.stringify(configData.workflowRequest))
      : [],
    workflowResponse: Array.isArray(configData.workflowResponse)
      ? JSON.parse(JSON.stringify(configData.workflowResponse))
      : [],
  };
  selectedColor.value = color;
}

function onDrawerVisibleChange(val: boolean) {
  if (!val) {
    closeWidgetDrawer();
  }
}

function closeWidgetDrawer() {
  emit('changeDrawerVisible', false);
  resetForm();
  emit('clearEditConfig');
}

function resetForm() {
  componentForm.value = createEmptyForm();
  selectedColor.value = '#d3adf7';
  showResponseResult.value = false;
  formRenderKey.value += 1;

  nextTick(() => {
    formRef.value?.resetFields();
    formRef.value?.clearValidate();
  });
}

async function saveComponent() {
  try {
    await formRef.value?.validate();

    for (let i = 0; i < componentForm.value.workflowRequest.length; i++) {
      const param = componentForm.value.workflowRequest[i]!;
      if (
        param.type === 'dropdown' ||
        param.type === 'radio' ||
        param.type === 'checkbox'
      ) {
        if (!param.options || param.options.length === 0) {
          ElMessage.error(
            $t('wcm.optionConfigCannotBeEmpty', {
              index: i + 1,
              paramName: param.displayName || param.paramName,
            }),
          );
          return;
        }

        const hasEmptyOption = param.options.some(
          (option) =>
            !option.display ||
            !option.value ||
            option.display.trim() === '' ||
            option.value.trim() === '',
        );

        if (hasEmptyOption) {
          ElMessage.error(
            $t('wcm.optionConfigCannotBeEmpty', {
              index: i + 1,
              paramName: param.displayName || param.paramName,
            }),
          );
          return;
        }
      }
    }

    saving.value = true;

    const newConfig: Record<string, unknown> = {
      ...componentForm.value,
      componentColor: selectedColor.value,
    };

    if (props.editConfig?.componentId) {
      newConfig.componentId = props.editConfig.componentId;
    }

    if (newConfig.engineType === 'COMFYUI') {
      newConfig.componentJson = parseComponentJson(
        componentForm.value.componentJsonStr,
      );
      delete newConfig.workflowId;
    } else if (newConfig.engineType === 'RUNNINGHUB') {
      delete newConfig.componentJson;
    }
    delete newConfig.componentJsonStr;

    const isEdit = !!props.editConfig?.componentId;
    const result: any = await updateComponent(newConfig);
    // 保存后不要立刻依赖“列表接口”刷新（可能存在短暂延迟），直接把可用的实体数据抛给左侧
    // 这里尽量补齐 id/componentId，保证左侧能用详情接口回填
    const savedData = (
      result?.data && typeof result.data === 'object' ? result.data : {}
    ) as Record<string, any>;
    const fallbackId =
      savedData.id ??
      (props.editConfig as any)?.id ??
      (props.editConfig as any)?.componentId ??
      (newConfig as any)?.id ??
      (newConfig as any)?.componentId;
    emit('configAdded', {
      ...(newConfig as any),
      ...(savedData || {}),
      ...(fallbackId ? { id: fallbackId, componentId: fallbackId } : {}),
    });
    ElMessage.success(
      isEdit ? $t('wcm.updateConfigSuccess') : $t('wcm.saveConfigSuccess'),
    );
    closeWidgetDrawer();
  } catch {
    // validation or API error
  } finally {
    saving.value = false;
  }
}

function addRequestParam() {
  const newParam: WorkflowParam = {
    id: Date.now().toString(),
    displayName: '',
    paramName: '',
    type: 'text',
    required: true,
    workflowNodeId: '',
    workflowNodeParams: '',
    options: [],
    optionsHistory: {},
    mode: 'single',
  };
  componentForm.value.workflowRequest.push(newParam);
}

function removeRequestParam(index: number) {
  componentForm.value.workflowRequest.splice(index, 1);
}

function addOption(param: WorkflowParam) {
  if (!param.options) {
    param.options = [];
  }
  if (!param.optionsHistory) {
    param.optionsHistory = {};
  }
  param.options.push({ display: '', value: '' });
  param.optionsHistory[param.type] = [...param.options];
}

function removeOption(param: WorkflowParam, index: number) {
  param.options.splice(index, 1);
  if (param.optionsHistory?.[param.type]) {
    param.optionsHistory[param.type] = [...param.options];
  }
}

function handleParamTypeChange(param: WorkflowParam, newType: string) {
  if (!param.optionsHistory) {
    param.optionsHistory = {};
  }

  if (param.options?.length > 0) {
    param.optionsHistory[param.type] = JSON.parse(
      JSON.stringify(param.options),
    );
  }

  if (newType === 'radio' || newType === 'checkbox' || newType === 'dropdown') {
    const savedOptions = param.optionsHistory[newType] || [];
    param.options = JSON.parse(JSON.stringify(savedOptions));
  } else {
    param.options = [];
  }
  param.type = newType;
}

function addResponseResult() {
  componentForm.value.workflowResponse.push({
    displayName: '',
    paramName: '',
    workflowNodeId: '',
    workflowNodeParams: '',
    associatedEvent: 'none',
  });
}

function removeResponseResult(index: number) {
  componentForm.value.workflowResponse.splice(index, 1);
}

watch(
  () => props.visible,
  (newVal) => {
    if (newVal) {
      if (props.editConfig) {
        fillFormData(props.editConfig);
      } else {
        resetForm();
      }
    } else {
      resetForm();
    }
  },
);

watch(
  () => props.editConfig,
  (newVal) => {
    if (newVal && props.visible) {
      fillFormData(newVal);
    }
  },
);
</script>

<template>
  <div class="config">
    <el-drawer
      :append-to-body="false"
      destroy-on-close
      direction="rtl"
      :title="editConfig ? $t('wcm.editComponent') : $t('wcm.addComponent')"
      :model-value="visible"
      size="660px"
      @update:model-value="onDrawerVisibleChange"
      @close="closeWidgetDrawer"
    >
      <div class="config-panel">
        <div class="color-palette">
          <div
            v-for="color in colorOptions"
            :key="color"
            class="color-item"
            :style="{ backgroundColor: color }"
            :class="{ active: selectedColor === color }"
            @click="selectedColor = color"
          ></div>
        </div>

        <el-form
          :key="formRenderKey"
          ref="formRef"
          :model="componentForm"
          :rules="formRules"
          label-width="120px"
          class="config-form"
        >
          <el-form-item
            :label="$t('wcm.componentName')"
            prop="componentName"
            required
          >
            <el-input
              v-model="componentForm.componentName"
              :placeholder="$t('wcm.pleaseEnterComponentName')"
              maxlength="20"
              size="large"
            />
          </el-form-item>

          <el-form-item
            :label="$t('wcm.componentType')"
            prop="componentType"
            required
          >
            <el-select
              v-model="componentForm.componentType"
              :placeholder="$t('wcm.pleaseSelectComponentType')"
              size="large"
              style="width: 100%"
            >
              <el-option
                v-for="item in componentTypeOps"
                :key="item.name"
                :label="item.content"
                :value="item.name"
              />
            </el-select>
          </el-form-item>

          <el-form-item
            :label="$t('wcm.workflowEngine')"
            prop="engineType"
            required
          >
            <el-select
              v-model="componentForm.engineType"
              size="large"
              style="width: 100%"
            >
              <el-option
                v-for="item in engineTypeOps"
                :key="item.name"
                :label="item.content"
                :value="item.name"
              />
            </el-select>
          </el-form-item>

          <el-form-item
            v-if="componentForm.engineType === 'COMFYUI'"
            label="ComfyUI JSON"
            prop="componentJsonStr"
            required
          >
            <el-input
              v-model="componentForm.componentJsonStr"
              type="textarea"
              :rows="12"
              placeholder="{}"
            />
          </el-form-item>

          <el-form-item v-else label="Workflow_ID" prop="workflowId" required>
            <el-input
              v-model="componentForm.workflowId"
              type="textarea"
              :placeholder="$t('wcm.pleaseEnterWorkflowIdConfig')"
              maxlength="100"
              :rows="4"
              size="large"
            />
          </el-form-item>

          <el-form-item :label="$t('wcm.requestParams')">
            <div
              v-if="componentForm.workflowRequest.length > 0"
              class="params-container"
            >
              <div
                v-for="(param, index) in componentForm.workflowRequest"
                :key="param.id"
                class="param-item"
              >
                <div class="param-header-row">
                  <AppIcon
                    class="iconfont action-icon"
                    @click="removeRequestParam(index)"
                    name="icon-delete"
                  />
                </div>

                <div class="param-form">
                  <el-form-item
                    :label="$t('wcm.displayName')"
                    :prop="`workflowRequest.${index}.displayName`"
                    :rules="formRules.displayName"
                    required
                  >
                    <el-input
                      v-model="param.displayName"
                      :placeholder="$t('wcm.displayName')"
                      maxlength="20"
                      size="small"
                    />
                  </el-form-item>

                  <el-form-item
                    :label="$t('wcm.paramName')"
                    :prop="`workflowRequest.${index}.paramName`"
                    :rules="formRules.paramName"
                    required
                  >
                    <el-input
                      v-model="param.paramName"
                      :placeholder="$t('wcm.paramName')"
                      maxlength="20"
                      size="small"
                    />
                  </el-form-item>

                  <el-form-item :label="$t('wcm.type')" required>
                    <div class="type-buttons">
                      <el-button
                        v-for="type in paramTypes"
                        :key="type.value"
                        :type="
                          param.type === type.value ? 'primary' : 'default'
                        "
                        size="small"
                        @click="handleParamTypeChange(param, type.value)"
                      >
                        {{ type.label }}
                      </el-button>
                    </div>
                  </el-form-item>

                  <el-form-item
                    v-if="
                      param.type === 'dropdown' ||
                      param.type === 'radio' ||
                      param.type === 'checkbox'
                    "
                    :label="$t('wcm.optionConfig')"
                  >
                    <div class="options-container">
                      <div
                        v-for="(option, optionIndex) in param.options"
                        :key="optionIndex"
                        class="option-item"
                      >
                        <el-input
                          v-model="option.display"
                          :placeholder="$t('wcm.displayValue')"
                          maxlength="20"
                          size="small"
                          class="option-input"
                        />
                        <el-input
                          v-model="option.value"
                          :placeholder="$t('wcm.dataValue')"
                          maxlength="50"
                          size="small"
                          class="option-input"
                        />
                        <AppIcon
                          class="iconfont action-icon option-delete-btn"
                          @click="removeOption(param, optionIndex)"
                          name="icon-delete"
                        />
                      </div>
                      <el-button
                        plain
                        size="small"
                        style="margin-top: 8px"
                        @click="addOption(param)"
                      >
                        +
                      </el-button>
                    </div>
                  </el-form-item>

                  <el-form-item
                    v-if="param.type === 'widget'"
                    :label="$t('wcm.mode')"
                    required
                  >
                    <el-radio-group
                      v-model="param.mode"
                      size="small"
                      style="margin-top: 6px"
                    >
                      <el-radio value="single">{{
                        $t('wcm.singleColumn')
                      }}</el-radio>
                      <el-radio value="array">{{ $t('wcm.array') }}</el-radio>
                    </el-radio-group>
                  </el-form-item>

                  <el-form-item :label="$t('wcm.required')">
                    <el-switch v-model="param.required" />
                  </el-form-item>

                  <el-form-item
                    :label="$t('wcm.workflowNodeId')"
                    :prop="`workflowRequest.${index}.workflowNodeId`"
                    :rules="formRules.workflowNodeId"
                    required
                  >
                    <el-input
                      v-model="param.workflowNodeId"
                      :placeholder="$t('wcm.workflowNodeId')"
                      maxlength="10"
                      size="small"
                    />
                  </el-form-item>

                  <el-form-item
                    :label="$t('wcm.workflowNodeParams')"
                    :prop="`workflowRequest.${index}.workflowNodeParams`"
                    :rules="formRules.workflowNodeParams"
                    required
                  >
                    <el-input
                      v-model="param.workflowNodeParams"
                      :placeholder="$t('wcm.workflowNodeParams')"
                      maxlength="50"
                      size="small"
                    />
                  </el-form-item>
                </div>
              </div>

              <div class="add-more-params">
                <el-button plain size="small" @click="addRequestParam">
                  +
                </el-button>
              </div>
            </div>

            <div v-else class="empty-params">
              <el-button
                plain
                size="small"
                class="add-first-param"
                @click="addRequestParam"
              >
                +
              </el-button>
            </div>
          </el-form-item>

          <el-form-item :label="$t('wcm.responseResult')">
            <div
              v-if="componentForm.workflowResponse.length > 0"
              class="response-results-container"
            >
              <div
                v-for="(result, index) in componentForm.workflowResponse"
                :key="result.id ?? index"
                class="response-result-item"
              >
                <div class="response-header-row">
                  <AppIcon
                    class="iconfont action-icon"
                    @click="removeResponseResult(index)"
                    name="icon-delete"
                  />
                </div>

                <div class="response-result-section">
                  <el-form-item
                    :label="$t('wcm.displayName')"
                    :prop="`workflowResponse.${index}.displayName`"
                    :rules="formRules.displayName"
                    required
                    class="response-form-item"
                  >
                    <el-input
                      v-model="result.displayName"
                      :placeholder="$t('wcm.displayName')"
                      maxlength="20"
                      size="small"
                    />
                  </el-form-item>

                  <el-form-item
                    :label="$t('wcm.paramName')"
                    :prop="`workflowResponse.${index}.paramName`"
                    :rules="formRules.paramName"
                    required
                    class="response-form-item"
                  >
                    <el-input
                      v-model="result.paramName"
                      :placeholder="$t('wcm.paramName')"
                      maxlength="20"
                      size="small"
                    />
                  </el-form-item>

                  <el-form-item
                    :label="$t('wcm.workflowNodeId')"
                    :prop="`workflowResponse.${index}.workflowNodeId`"
                    :rules="formRules.workflowNodeId"
                    required
                    class="response-form-item"
                  >
                    <el-input
                      v-model="result.workflowNodeId"
                      :placeholder="$t('wcm.workflowNodeId')"
                      maxlength="10"
                      size="small"
                    />
                  </el-form-item>

                  <el-form-item
                    :label="$t('wcm.workflowNodeParams')"
                    :prop="`workflowResponse.${index}.workflowNodeParams`"
                    :rules="formRules.workflowNodeParams"
                    required
                    class="response-form-item"
                  >
                    <el-input
                      v-model="result.workflowNodeParams"
                      :placeholder="$t('wcm.workflowNodeParams')"
                      maxlength="50"
                      size="small"
                    />
                  </el-form-item>

                  <el-form-item
                    :label="$t('wcm.associatedEvent')"
                    required
                    class="response-form-item"
                  >
                    <div class="event-options">
                      <el-button
                        :type="
                          result.associatedEvent === 'text_library'
                            ? 'primary'
                            : 'default'
                        "
                        size="small"
                        class="event-option-btn"
                        @click="result.associatedEvent = 'text_library'"
                      >
                        {{ $t('wcm.saveToTextLibrary') }}
                      </el-button>
                      <el-button
                        :type="
                          result.associatedEvent === 'none'
                            ? 'primary'
                            : 'default'
                        "
                        size="small"
                        class="event-option-btn"
                        @click="result.associatedEvent = 'none'"
                      >
                        {{ $t('wcm.doNothing') }}
                      </el-button>
                      <el-button
                        :type="
                          result.associatedEvent === 'material_library'
                            ? 'primary'
                            : 'default'
                        "
                        size="small"
                        class="event-option-btn"
                        @click="result.associatedEvent = 'material_library'"
                      >
                        {{ $t('wcm.saveToMaterialLibrary') }}
                      </el-button>
                    </div>
                  </el-form-item>
                </div>
              </div>

              <div class="add-more-response">
                <el-button plain size="small" @click="addResponseResult">
                  +
                </el-button>
              </div>
            </div>

            <div v-else class="empty-response">
              <el-button
                plain
                size="small"
                class="add-first-response"
                @click="addResponseResult"
              >
                +
              </el-button>
            </div>
          </el-form-item>

          <div class="form-actions">
            <el-button
              type="primary"
              size="large"
              :loading="saving"
              @click="saveComponent"
            >
              {{ $t('wcm.save') }}
            </el-button>
          </div>
        </el-form>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.config-panel {
  height: 100%;
  overflow-y: auto;
}

.color-palette {
  padding-left: 64px;
  display: flex;
  gap: 8px;
  margin-bottom: 20px;
  flex-wrap: wrap;
}

.color-item {
  width: 24px;
  height: 24px;
  border-radius: 50%;
  cursor: pointer;
  border: 2px solid transparent;
  transition: all 0.2s ease;
}

.color-item:hover {
  transform: scale(1.1);
}

.color-item.active {
  border-color: var(--el-color-primary);
  transform: scale(1.1);
}

.config-form {
  display: flex;
  flex-direction: column;
}

/* 与老项目一致：表单项留足间距，校验错误不压住下一行 */
.config-form :deep(.el-form-item) {
  margin-bottom: 14px;
  align-items: flex-start;
}

.config-form :deep(.el-form-item__label) {
  text-align: right;
  padding-right: 8px;
  line-height: 32px;
  height: auto;
  align-self: flex-start;
  padding-top: 4px;
}

.config-form :deep(.el-form-item:has(.el-textarea) .el-form-item__label) {
  padding-top: 8px;
}

.config-form :deep(.el-form-item__content) {
  display: block;
  flex: 1;
  min-width: 0;
  line-height: normal;
}

.config-form :deep(.el-form-item__error) {
  position: static;
  padding-top: 4px;
  line-height: 1.4;
  word-break: break-word;
}

.config-form
  :deep(
    .el-form-item.is-required:not(.is-no-asterisk)
      > .el-form-item__label::before
  ) {
  color: #ff4d4f !important;
  margin-right: 4px;
}

.config-form :deep(.el-form-item__content .el-button) {
  font-weight: bold;
  font-size: 14px;
  width: 20px;
  height: 20px;
  padding: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 6px;
}

.params-container {
  border: 1px solid #e8e8e8;
  border-radius: 6px;
  padding: 6px;
  background-color: #fafafa;
  margin-bottom: 12px;
}

.param-item {
  padding: 6px;
  margin-bottom: 6px;
  background-color: white;
  border-radius: 4px;
}

.param-item:last-child {
  margin-bottom: 0;
}

.param-header-row {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  margin-bottom: 6px;
  padding-bottom: 4px;
  border-bottom: 1px solid #f0f0f0;
}

.param-form {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.param-form :deep(.el-form-item) {
  margin-bottom: 0;
  display: flex;
  align-items: flex-start;
  padding: 0;
}

.param-form :deep(.el-form-item__label) {
  min-width: 100px;
  max-width: 120px;
  text-align: right;
  margin-right: 8px;
  flex-shrink: 0;
  font-size: 12px;
  line-height: 24px;
  padding-top: 1px;
  word-break: break-word;
  overflow-wrap: break-word;
}

.param-form :deep(.el-form-item__content) {
  flex: 1;
  min-height: 24px;
  display: flex;
  align-items: center;
  min-width: 0;
}

.param-form :deep(.el-form-item:has(.type-buttons)) {
  align-items: flex-start;
}

.param-form :deep(.el-form-item:has(.type-buttons) .el-form-item__content) {
  align-items: flex-start;
  padding-top: 2px;
}

.param-form :deep(.el-form-item:has(.options-container)) {
  align-items: flex-start;
}

.param-form
  :deep(.el-form-item:has(.options-container) .el-form-item__content) {
  align-items: flex-start;
  flex-direction: column;
  width: 100%;
}

.type-buttons {
  display: flex;
  gap: 4px;
  flex-wrap: nowrap;
  margin-top: 8px;
  overflow-x: auto;
  padding-bottom: 1px;
}

.type-buttons .el-button {
  font-size: 11px;
  padding: 2px 6px;
  height: 22px;
  border-radius: 3px;
  min-width: 45px;
  text-align: center;
  transition: all 0.2s ease;
  flex-shrink: 0;
  white-space: nowrap;
}

.type-buttons .el-button:hover {
  transform: translateY(-1px);
  box-shadow: 0 2px 4px rgba(0, 0, 0, 0.1);
}

.options-container {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.empty-params {
  text-align: center;
  color: #999;
  padding: 20px;
  background-color: #fafafa;
  border: 1px dashed #d9d9d9;
  border-radius: 6px;
}

.add-more-params {
  text-align: center;
  padding-top: 8px;
  border-top: 1px solid #f0f0f0;
}

.add-more-params .el-button {
  width: 24px;
  height: 24px;
  border-radius: 4px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 14px;
  font-weight: bold;
}

.add-first-param {
  margin-top: 8px;
  height: 36px;
  font-size: 14px;
}

.form-actions {
  display: flex;
  justify-content: center;
  margin-top: 0;
}

.form-actions .el-button {
  min-width: 120px;
  height: 40px;
  font-size: 16px;
}

.param-form :deep(.el-input__wrapper) {
  font-size: 12px;
}

.param-form :deep(.el-input) {
  width: 200px;
  flex-shrink: 0;
}

.response-result-section {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 0;
  padding: 4px 8px 6px;
  background-color: transparent;
  border: none;
  border-radius: 0;
  width: 100%;
  overflow: visible;
}

.response-result-section :deep(.el-form-item) {
  margin-bottom: 0;
  display: flex;
  align-items: flex-start;
  padding: 0;
}

.response-result-section :deep(.el-form-item__label) {
  min-width: 100px;
  max-width: 120px;
  padding-top: 1px;
  font-size: 12px;
  line-height: 24px;
}

.response-result-section :deep(.el-form-item__content) {
  flex: 1;
  min-width: 0;
  min-height: 24px;
}

.response-result-section :deep(.el-form-item__error) {
  padding-top: 2px;
  line-height: 1.2;
}

.response-results-container {
  border: 1px solid #e8e8e8;
  border-radius: 6px;
  padding: 6px;
  background-color: #fafafa;
  margin-bottom: 12px;
  width: 100%;
  overflow: visible;
}

.response-result-item {
  padding: 4px 6px 6px;
  margin-bottom: 6px;
  background-color: white;
  border-radius: 4px;
  width: 100%;
  overflow: visible;
}

.response-result-item:last-child {
  margin-bottom: 0;
}

.response-header-row {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  margin-bottom: 4px;
  padding-bottom: 2px;
  border-bottom: 1px solid #f0f0f0;
}

.response-form-item {
  display: flex;
  align-items: flex-start;
  margin-bottom: 0;
  width: 100%;
  min-width: 0;
}

.response-form-item :deep(.el-form-item__label) {
  min-width: 100px;
  text-align: right;
  margin-right: 8px;
  flex-shrink: 0;
  font-size: 12px;
  line-height: 24px;
  padding-top: 1px;
}

.response-form-item :deep(.el-form-item__content) {
  flex: 1;
  min-height: 24px;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  min-width: 0;
  width: 100%;
}

.param-form :deep(.el-form-item__error),
.response-form-item :deep(.el-form-item__error) {
  font-size: 11px;
  line-height: 1.2;
  max-width: 100%;
  word-break: break-word;
  overflow-wrap: break-word;
}

.response-form-item :deep(.el-input) {
  width: 100%;
  min-width: 0;
  flex: 1;
  max-width: none;
}

.event-options {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.event-option-btn {
  font-size: 11px;
  padding: 4px 8px;
  height: 24px;
  border-radius: 4px;
  min-width: 80px;
  text-align: center;
  transition: all 0.2s ease;
  flex-shrink: 0;
  white-space: nowrap;
}

.event-option-btn:hover {
  transform: translateY(-1px);
  box-shadow: 0 2px 4px rgba(0, 0, 0, 0.1);
}

.add-more-response {
  text-align: center;
  padding-top: 8px;
  border-top: 1px solid #f0f0f0;
}

.add-more-response .el-button {
  width: 24px;
  height: 24px;
  border-radius: 4px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 14px;
  font-weight: bold;
}

.empty-response {
  text-align: center;
  color: #999;
  padding: 20px;
  background-color: #fafafa;
  border: 1px dashed #d9d9d9;
  border-radius: 6px;
}

.add-first-response {
  margin-top: 8px;
  height: 36px;
  font-size: 14px;
}

.option-item {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  width: 100%;
}

.option-input {
  flex: 1;
  min-width: 100px;
  max-width: none !important;
  margin-right: 0;
}

.option-item .option-delete-btn {
  flex-shrink: 0;
  margin-left: 0;
  cursor: pointer;
  font-size: 14px;
  color: #ff4d4f;
  opacity: 1;
  transition: all 0.2s ease;
}

.option-item .option-delete-btn:hover {
  color: #ff7875;
  transform: scale(1.1);
}

.action-icon {
  font-size: 16px;
  color: #ff4d4f;
  cursor: pointer;
  font-weight: bold;
  opacity: 0;
  transition: opacity 0.2s ease;
}

.param-item:hover .action-icon,
.response-result-item:hover .action-icon {
  opacity: 1;
}
</style>
