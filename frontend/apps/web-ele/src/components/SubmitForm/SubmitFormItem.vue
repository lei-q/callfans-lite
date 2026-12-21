<script lang="ts" setup>
import { computed, getCurrentInstance, ref } from 'vue';

import { QuestionFilled } from '#/components/AppIcon/element-plus';

import DynamicTextarea from '#/components/Textarea/index.vue';
import UploadForm from '#/components/upload/uploadForm.vue';
import ComplianceChecker from '#/compliance/components/ComplianceChecker.vue';
import { formatProcessUrl } from '#/utils/asset-url';

interface FormItemConfig {
  [key: string]: any;
}

const props = withDefaults(
  defineProps<{
    baseForm?: Record<string, any>;
    /** 是否显示合规检测入口，默认关闭，仅内容类表单显式开启 */
    compliance?: boolean;
    /** 合规结果面板排序序号，按字段顺序传入 */
    complianceOrder?: number;
    dateFormat?: string;
    /** 入口标识，随合规反馈回传 */
    entry?: string;
    item: FormItemConfig;
    /** 投放平台名，用于合规检测的规则域路由 */
    platform?: string;
    valueFormat?: string;
  }>(),
  {
    baseForm: () => ({}),
    compliance: false,
    complianceOrder: undefined,
    dateFormat: 'YYYY-MM-DD',
    entry: '',
    platform: '',
    valueFormat: 'YYYY-MM-DD',
  },
);

const emit = defineEmits<{
  (event: 'clearValidate', prop?: string): void;
  (event: 'modeChange', item: FormItemConfig, mode: string): void;
  (event: 'validateField', prop: string): void;
}>();

const baseForm = computed(() => props.baseForm);

const vm = getCurrentInstance()?.proxy as any;

function translate(key: string, fallback: string) {
  const te = vm?.$te;
  const t = vm?.$t;
  if (typeof t !== 'function') return fallback;
  if (typeof te === 'function') return te(key) ? t(key) : fallback;
  return t(key) || fallback;
}

function formatParamsTrim(params: string | undefined) {
  if (params) return params.trim();
  return params;
}

function formatterPlaceholder(item: FormItemConfig) {
  let placeholder = translate('common.pleaseInput', '请输入');
  const selectTypes = ['select', 'radio', 'checkbox'];
  if (selectTypes.includes(item.type) || item.type === 'date') {
    placeholder = translate('common.pleaseSelect', '请选择');
  }
  return item.disabled ? '' : item.placeholder || placeholder;
}

function formatVariableNumberLabel(label: any) {
  if (typeof label !== 'string') return label;
  return label.replace(/^\s*\*+\s*/, '');
}

function getVariableNumberMode(item: FormItemConfig) {
  return baseForm.value[`${item.prop}_mode`] || 'fixed';
}

function getFilterMethod(item: FormItemConfig) {
  if (!item.filterOption) return undefined;
  return (val: string) => item.filterOption(val, item);
}

function getFetchSuggestions(item: FormItemConfig) {
  return (query: string, cb: (items: any[]) => void) =>
    fetchSuggestions(query, cb, item);
}

function fetchSuggestions(
  query: string,
  cb: (items: any[]) => void,
  item: FormItemConfig,
) {
  if (item.searchFn) {
    item.searchFn(query, item);
  }
  const options = (item.options || []).map((op: Record<string, any>) => {
    const label = op[item.labelKey || 'label'];
    const value = op[item.valueKey || 'value'];
    return { ...op, label, value };
  });
  if (!query) {
    cb(options);
    return;
  }
  const q = query.toLowerCase();
  cb(
    options.filter((op: Record<string, any>) =>
      String(op.label || '')
        .toLowerCase()
        .includes(q),
    ),
  );
}
/**
 * 单行输入中也属于内容字段的 prop，避免对 appId/tagId/日期等做合规检测。
 */
const COMPLIANCE_INPUT_PROPS = new Set([
  'body',
  'caption',
  'comment',
  'commentContent',
  'content',
  'contentText',
  'desc',
  'description',
  'script',
  'speakScript',
  'subtitle',
  'text',
  'title',
  'voiceScript',
]);

function isComplianceInput(item: FormItemConfig) {
  return COMPLIANCE_INPUT_PROPS.has(String(item.prop || ''));
}

/**
 * 列级配置优先：显式 true 允许自定义 prop，false 关闭；
 * 未配置时退回默认白名单。
 */
function isComplianceField(item: FormItemConfig) {
  if (item.compliance === true) return true;
  if (item.compliance === false) return false;
  return isComplianceInput(item);
}

const complianceInputRef = ref<any>();

/** 点击风险片段时选中单行输入框内对应区间 */
function onComplianceLocate(range: { end: number; start: number }) {
  const input = complianceInputRef.value?.input as HTMLInputElement | undefined;
  if (!input) return;
  input.focus();
  input.setSelectionRange(range.start, range.end);
}
</script>

<template>
  <template v-if="item.show !== false">
    <slot
      v-if="item.type === 'customAll' && item.slot"
      :name="item.slot"
      :row-data="item"
    ></slot>
    <el-form-item
      v-else
      :class="item.class"
      :prop="item.prop"
      :rules="item.rules"
    >
      <template #label>
        <div class="label-box">
          <span
            v-if="item.required && item.type === 'variableNumber'"
            class="required-mark"
          >
            *
          </span>
          {{
            item.type === 'variableNumber'
              ? formatVariableNumberLabel(item.label)
              : item.label
          }}
          <template v-if="item.controlTip">
            <el-tooltip :content="item.controlTip" placement="bottom-start">
              <el-icon><QuestionFilled /></el-icon>
            </el-tooltip>
          </template>
        </div>
      </template>

      <template v-if="item.type === 'customInput'">
        <slot :name="item.slot" :row-data="item"></slot>
      </template>

      <template
        v-else-if="
          ['uploadImg', 'uploadVideo', 'uploadFile'].includes(item.type)
        "
      >
        <slot v-if="item.slot" :name="item.slot" :row-data="item"></slot>
        <UploadForm
          v-else
          v-model="baseForm[item.prop]"
          :aigc="item.aigc"
          :disabled="item.disabled || false"
          :drag="item.drag || false"
          :file-format="item.fileFormat"
          :file-size="item.maxSize || 10"
          :file-type="item.type || 'uploadImg'"
          :http-methods="item.httpMethods"
          :http-url="item.httpUrl"
          :max-length="item.maxLength || 1"
          :multiple="item.multiple"
          @clear-validate="emit('clearValidate', item.prop)"
          @validate-field="emit('validateField', item.prop)"
        />
      </template>

      <template v-else-if="item.type === 'radio'">
        <el-radio-group
          v-model="baseForm[item.prop]"
          :disabled="item.disabled || false"
          @change="item.change && item.change($event, item)"
        >
          <template v-if="item.buttonStyle">
            <el-radio-button
              v-for="op in item.options || []"
              :key="op[item.valueKey || 'value']"
              :label="op[item.valueKey || 'value']"
              :disabled="op.disabled"
            >
              {{ op[item.labelKey || 'label'] }}
            </el-radio-button>
          </template>
          <template v-else>
            <el-radio
              v-for="op in item.options || []"
              :key="op[item.valueKey || 'value']"
              :label="op[item.valueKey || 'value']"
              :disabled="op.disabled"
            >
              {{ op[item.labelKey || 'label'] }}
            </el-radio>
          </template>
        </el-radio-group>
      </template>

      <template v-else-if="item.type === 'checkbox'">
        <el-checkbox-group
          v-model="baseForm[item.prop]"
          :disabled="item.disabled || false"
          @change="item.change && item.change($event, item)"
        >
          <el-checkbox
            v-for="op in item.options || []"
            :key="op[item.valueKey || 'value']"
            :value="op[item.valueKey || 'value']"
            :disabled="op.disabled"
          >
            {{ op[item.labelKey || 'label'] }}
          </el-checkbox>
        </el-checkbox-group>
      </template>

      <template v-else-if="item.type === 'select'">
        <el-select
          v-model="baseForm[item.prop]"
          :clearable="item.allowClear === false ? false : true"
          :collapse-tags="item.mode === 'multiple'"
          :disabled="item.disabled || false"
          :filter-method="getFilterMethod(item)"
          :filterable="item.showSearch === false ? false : true"
          :max-collapse-tags="item.maxTagCount || 1"
          :multiple="item.mode === 'multiple'"
          :placeholder="formatterPlaceholder(item)"
          :teleported="item.teleported ?? true"
          @change="item.change && item.change($event, item)"
        >
          <el-option
            v-for="op in item.options || []"
            :key="op[item.valueKey || 'value']"
            :disabled="op.disabled"
            :label="String(op[item.labelKey || 'label'] ?? '')"
            :value="op[item.valueKey || 'value']"
          >
            <div class="select-option-row">
              <el-avatar
                v-if="item.defaultOptionLogo"
                :src="formatProcessUrl(op.logoPath ?? op.logo)"
                :size="18"
                shape="square"
                class="select-option-logo"
              >
                <img :src="item.defaultOptionLogo" alt="" />
              </el-avatar>
              <span v-else-if="op.logoPath ?? op.logo" class="select-option-logo">
                <img :src="formatProcessUrl(op.logoPath ?? op.logo)" alt="" />
              </span>
              <span>{{ op[item.labelKey || 'label'] }}</span>
            </div>
          </el-option>
        </el-select>
      </template>

      <template v-else-if="item.type === 'date'">
        <el-date-picker
          v-model="baseForm[item.prop]"
          :disabled="item.disabled || false"
          :disabled-date="item.disabledDate"
          :format="formatParamsTrim(item.dateFormat) || dateFormat"
          :placeholder="formatterPlaceholder(item)"
          :type="item.showTime ? 'datetime' : 'date'"
          :value-format="formatParamsTrim(item.valueFormat) || valueFormat"
        />
      </template>

      <template v-else-if="item.type === 'autoComplete'">
        <el-autocomplete
          v-model="baseForm[item.prop]"
          :clearable="item.allowClear === false ? false : true"
          :disabled="item.disabled || false"
          :fetch-suggestions="getFetchSuggestions(item)"
          :placeholder="formatterPlaceholder(item)"
          @select="item.selectFn && item.selectFn($event, item, $event)"
        />
      </template>

      <template v-else-if="item.type === 'switch'">
        <el-switch
          v-model="baseForm[item.prop]"
          :active-text="item.checkedChildren || ''"
          :disabled="item.disabled || false"
          :inactive-text="item.unCheckedChildren || ''"
          :loading="item.loading || false"
          @change="item.change && item.change($event, item)"
        />
      </template>

      <template v-else-if="item.type === 'textarea'">
        <DynamicTextarea
          v-model="baseForm[item.prop]"
          :aigc="!!item.aigc"
          :allow-clear="item.allowClear !== false"
          :auto-size="
            item.autoSize || {
              minRows: item.minRows ?? 2,
              maxRows: item.maxRows ?? 6,
            }
          "
          :disabled="item.disabled || false"
          :entry="props.entry"
          :file-format="item.fileFormat || '.txt'"
          :compliance-order="props.complianceOrder"
          :http-methods="item.httpMethods"
          :http-methods-temp="item.httpMethodsTemp"
          :http-url="item.httpUrl"
          :http-url-temp="item.httpUrlTemp"
          :is-num="!!item.isNum"
          :label="item.label"
          :max-length="item.maxLength || 100"
          :placeholder="formatterPlaceholder(item)"
          :platform="props.platform"
          :compliance="Boolean(props.compliance) && item.compliance !== false"
          :textarea-upload="!!item.textareaUpload"
          @validate-field="emit('validateField', item.prop)"
        />
      </template>

      <template v-else-if="item.type === 'inputNumber'">
        <el-input-number
          v-model="baseForm[item.prop]"
          :disabled="item.disabled || false"
          :max="item.max ?? 999999"
          :min="item.min ?? 0"
          :placeholder="formatterPlaceholder(item)"
          :precision="item.precision || 0"
          :step="item.step || 1"
          style="width: 100%"
          @change="item.change && item.change($event, item)"
        />
      </template>

      <template v-else-if="item.type === 'variableNumber'">
        <div class="variable-number-box">
          <el-tabs
            type="card"
            :model-value="getVariableNumberMode(item)"
            @tab-change="emit('modeChange', item, String($event))"
          >
            <el-tab-pane
              :label="translate('account.batchOperation.fixedValue', '固定值')"
              name="fixed"
            >
              <el-input-number
                v-model="baseForm[item.prop]"
                :max="item.max ?? 999999"
                :min="item.min ?? 0"
                :placeholder="
                  translate(
                    'account.batchOperation.enterFixedValue',
                    '请输入固定值',
                  )
                "
                :precision="item.precision || 0"
                :step="item.step || 1"
                style="width: 100%"
              />
            </el-tab-pane>
            <el-tab-pane
              :label="
                translate('account.batchOperation.rangeValue', '区间范围')
              "
              name="range"
            >
              <div class="variable-number-row">
                <span class="variable-number-label">{{
                  translate('account.batchOperation.minValue', '最小值')
                }}</span>
                <el-input-number
                  v-model="baseForm[`${item.prop}_min`]"
                  :max="item.max ?? 999999"
                  :min="item.min ?? 0"
                  :placeholder="
                    translate(
                      'account.batchOperation.enterMinValue',
                      '请输入最小值',
                    )
                  "
                  :precision="item.precision || 0"
                  :step="item.step || 1"
                  style="width: 100%"
                />
              </div>
              <div class="variable-number-row">
                <span class="variable-number-label">{{
                  translate('account.batchOperation.maxValue', '最大值')
                }}</span>
                <el-input-number
                  v-model="baseForm[`${item.prop}_max`]"
                  :max="item.max ?? 999999"
                  :min="item.min ?? 0"
                  :placeholder="
                    translate(
                      'account.batchOperation.enterMaxValue',
                      '请输入最大值',
                    )
                  "
                  :precision="item.precision || 0"
                  :step="item.step || 1"
                  style="width: 100%"
                />
              </div>
            </el-tab-pane>
            <el-tab-pane
              :label="translate('account.batchOperation.increment', '递增')"
              name="increment"
            >
              <div class="variable-number-row">
                <span class="variable-number-label">{{
                  translate('account.batchOperation.initialValue', '初始值')
                }}</span>
                <el-input-number
                  v-model="baseForm[`${item.prop}_initial`]"
                  :max="item.max ?? 999999"
                  :min="item.min ?? 0"
                  :placeholder="
                    translate(
                      'account.batchOperation.enterInitialValue',
                      '请输入初始值',
                    )
                  "
                  :precision="item.precision || 0"
                  :step="item.step || 1"
                  style="width: 100%"
                />
              </div>
              <div class="variable-number-row">
                <span class="variable-number-label">{{
                  translate('account.batchOperation.stepValue', '步长')
                }}</span>
                <el-input-number
                  v-model="baseForm[`${item.prop}_step`]"
                  :max="item.max ?? 999999"
                  :min="item.step || 1"
                  :placeholder="
                    translate(
                      'account.batchOperation.enterStepValue',
                      '请输入步长',
                    )
                  "
                  :precision="item.precision || 0"
                  :step="item.step || 1"
                  style="width: 100%"
                />
              </div>
            </el-tab-pane>
          </el-tabs>
        </div>
      </template>

      <template v-else-if="item.type === 'input'">
        <div
          class="input-with-counter submit-field-full"
          :class="{ 'with-char-counter': item.showCharCounter }"
        >
          <el-input
            ref="complianceInputRef"
            v-model="baseForm[item.prop]"
            :clearable="item.allowClear === false ? false : true"
            :disabled="item.disabled || false"
            :maxlength="item.maxLength ?? undefined"
            :placeholder="formatterPlaceholder(item)"
            style="width: 100%"
            type="text"
            @change="item.change && item.change($event, item)"
            @keyup.enter="() => item.pressEnter && item.pressEnter()"
          />
          <span v-if="item.showCharCounter" class="char-counter">
            {{ (baseForm[item.prop] || '').length
            }}{{ item.maxLength ? `/${item.maxLength}` : '' }}
          </span>
        </div>
        <ComplianceChecker
          v-if="props.compliance && isComplianceField(item)"
          v-model="baseForm[item.prop]"
          :entry="props.entry"
          :label="item.label || item.prop"
          :platform="props.platform"
          :sort-order="props.complianceOrder"
          @locate="onComplianceLocate"
        />
      </template>

      <template v-else-if="item.type === 'password'">
        <el-input
          v-model="baseForm[item.prop]"
          :autocomplete="item.autocomplete"
          :clearable="item.allowClear === false ? false : true"
          :disabled="item.disabled || false"
          :maxlength="item.maxLength || 20"
          :placeholder="formatterPlaceholder(item)"
          show-password
          type="password"
        />
      </template>

      <template v-else>
        <div class="input-with-counter submit-field-full">
          <el-input
            v-model="baseForm[item.prop]"
            :clearable="item.allowClear === false ? false : true"
            :disabled="item.disabled || false"
            :maxlength="item.maxLength || 20"
            :placeholder="formatterPlaceholder(item)"
            style="width: 100%"
            @change="item.change && item.change($event, item)"
            @keyup.enter="() => item.pressEnter && item.pressEnter()"
          />
          <span v-if="item.showCharCounter" class="char-counter">
            {{ (baseForm[item.prop] || '').length
            }}{{ item.maxLength ? `/${item.maxLength}` : '' }}
          </span>
        </div>
      </template>
    </el-form-item>
  </template>
</template>

<style scoped>
.submit-field-full {
  width: 100%;
  min-width: 0;
}

.submit-field-full :deep(.el-input) {
  width: 100%;
}

.variable-number-box {
  width: 100%;
}

.variable-number-box :deep(.el-tabs) {
  width: 100%;
}

.variable-number-box :deep(.el-tabs__header) {
  margin-bottom: 10px;
}

.variable-number-box :deep(.el-tabs__body),
.variable-number-box :deep(.el-tabs__content) {
  width: 100%;
}

.variable-number-box :deep(.el-tab-pane) {
  box-sizing: border-box;
  width: 100%;
}

.variable-number-box :deep(.el-input-number) {
  width: 100% !important;
  max-width: 100%;
}

.variable-number-box :deep(.el-input-number .el-input__wrapper) {
  flex-grow: 1;
  width: 100%;
}

.variable-number-row {
  display: grid;
  grid-template-columns: 70px 1fr;
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
}

.variable-number-row:last-child {
  margin-bottom: 0;
}

.variable-number-label {
  color: rgb(0 0 0 / 65%);
}

.label-box {
  display: inline-flex;
  justify-content: flex-end;
  align-items: center;
}

.required-mark {
  color: #f5222d;
  margin-right: 4px;
  line-height: 1;
}

.label-box .el-icon {
  cursor: pointer;
  color: #f5222d;
  margin-left: 5px;
}

.input-with-counter {
  position: relative;

  &.with-char-counter {
    padding-bottom: 22px;
  }
}

.char-counter {
  position: absolute;
  right: 0;
  bottom: -14px;
  font-size: 12px;
  color: #333;
}

.select-option-row {
  display: flex;
  align-items: center;
  gap: 6px;
}

.select-option-logo {
  display: inline-flex;
  flex-shrink: 0;
  width: 18px;
  height: 18px;
  border-radius: 4px;
  align-items: center;
  justify-content: center;
}

.select-option-logo img {
  max-width: 100%;
  max-height: 100%;
  display: block;
}
</style>
