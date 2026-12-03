/**
 * SubmitForm columns → Vben Form schema 转换器
 *
 * 将 SubmitForm 的 `columns` 配置转为 vben `VbenFormSchema[]`，
 * 实现两层表单系统的兼容互通。
 *
 * ## formLayout 兼容说明
 *
 * SubmitForm 使用 `formLayout` prop 控制布局，支持字符串和对象两种格式：
 *   'horizontal' / 'vertical' / 'inline'
 *   { labelWidth: '160px', labelPosition: 'right' }
 *
 * Vben Form 使用 `layout` + `commonConfig.labelWidth`：
 *
 * ```ts
 * // SubmitForm 写法
 * <SubmitForm :form-layout="{ labelWidth: '160px', labelPosition: 'right' }" />
 *
 * // Vben 等价写法
 * const [Form] = useVbenForm({
 *   layout: 'horizontal',
 *   commonConfig: { labelWidth: 160 },
 *   schema: columnsToSchema(columns),
 * });
 * ```
 *
 * `columnsToSchema()` 本身是纯函数，不处理 formLayout。调用方需自行转换。
 */

import type { VbenFormSchema } from '#/adapter/form';

import type { ComponentType } from '#/adapter/component';

import { z } from '#/adapter/form';

import { isAdvancedConfigItem } from '#/utils/advanced-config';

/**
 * SubmitForm column `type` → Vben Form `component` 映射表
 */
export const TYPE_MAP: Record<string, ComponentType> = {
  apiCascader: 'ApiCascader',
  apiGroupSelect: 'ApiGroupSelect',
  apiSelectWithLogo: 'ApiSelectWithLogo',
  autoComplete: 'AutoComplete',
  cascader: 'Cascader',
  checkbox: 'CheckboxGroup',
  date: 'DatePicker',
  groupSelect: 'GroupSelect',
  input: 'Input',
  inputNumber: 'InputNumber',
  password: 'Input',
  radio: 'RadioGroup',
  select: 'Select',
  selectWithLogo: 'SelectWithLogo',
  switch: 'Switch',
  textarea: 'DynamicTextarea',
  uploadFile: 'UploadFile',
  uploadImg: 'UploadImg',
  uploadVideo: 'UploadVideo',
  variableNumber: 'VariableNumber',
};

/**
 * 将旧 SubmitForm 列中的校验规则转为 VbenForm 兼容的 rules 格式。
 *
 * - `required: true` + `regex` → `z.string().min(1).regex(...)`（必填 + 正则）
 * - `required: true` 无 regex  → `'required'`
 * - 仅 `regex`                  → `z.string().regex(...)`
 * - 均无                        → `undefined`
 *
 * 旧格式 regex 遵循 `d`→`\d` 约定（如 `"^d+$"` 等价于 `/^\d+$/`）。
 *
 * @param col - SubmitForm 旧格式列配置
 * @returns VbenForm 兼容的 rules 值
 */
export function convertOldRulesToVben(
  col: Record<string, any>,
): VbenFormSchema['rules'] {
  const required = col.required;
  const regexRaw = col.regex as string | undefined;
  const rulesArr = col.rules as any[] | undefined;

  // 如果 formatDynamicFormColumns 已预构建了 rules 数组，从其中提取信息
  const hasRequired =
    required ||
    (Array.isArray(rulesArr) && rulesArr.some((r: any) => r.required));
  const regexPattern = regexRaw?.trim?.();

  // variableNumber：必填校验需按 mode（fixed/range/increment）动态决定，
  // 不能固定校验 modelValue（旧格式的自定义 validator 无法直接映射到 vben，
  // 这里改用 setupVbenForm 里注册的 `variableNumber` 自定义规则）
  if (col.type === 'variableNumber') {
    return hasRequired ? 'variableNumber' : undefined;
  }

  if (hasRequired && regexPattern) {
    try {
      // 旧格式 regex: d 字面量 → \d，前后可能有 / 包裹
      const cleaned = regexPattern.replace(/^\/|\/$/g, '').replace(/d/g, '\\d');
      return z.string().min(1).regex(new RegExp(cleaned));
    } catch {
      return 'required';
    }
  }

  if (hasRequired) return 'required';

  if (regexPattern) {
    try {
      const cleaned = regexPattern.replace(/^\/|\/$/g, '').replace(/d/g, '\\d');
      return z.string().regex(new RegExp(cleaned));
    } catch {
      return undefined;
    }
  }

  return undefined;
}

/**
 * 为 variableNumber 字段构建「函数式」componentProps。
 *
 * variableNumber 字段的数据模型由 6 个 key 组成（对齐旧 SubmitForm 的约定）：
 *   - `prop`              固定值（fixed 模式）
 *   - `prop_mode`         fixed | range | increment
 *   - `prop_min` / `prop_max`        区间范围
 *   - `prop_initial` / `prop_step`   递增
 *
 * vben form 每个字段只绑定单一 `modelValue`，无法直接映射这些子字段，
 * 因此这里通过 `componentProps(values, formApi)` 从表单模型中读取子字段值，
 * 并用 `onUpdate:*` 回调写回 `values`（vben 的 values 即表单最终取值对象），
 * 使 `VariableNumberField` 受控于父表单模型；切换 mode 时同时清除该字段旧校验。
 *
 * @param prop      - variableNumber 字段名（col.prop）
 * @param baseProps - 通用 componentProps（max/min/step/precision 等）
 */
function buildVariableNumberComponentProps(
  prop: string,
  baseProps: Record<string, any>,
) {
  return (
    values: Record<string, any>,
    formApi: { setFieldError?: (field: string, msg?: string) => void },
  ) => ({
    ...baseProps,
    mode: values?.[`${prop}_mode`] || 'fixed',
    rangeMin: values?.[`${prop}_min`],
    rangeMax: values?.[`${prop}_max`],
    incrementInitial: values?.[`${prop}_initial`],
    incrementStep: values?.[`${prop}_step`],
    'onUpdate:mode': (v: string) => {
      values[`${prop}_mode`] = v;
      // 切换 mode 后重置该字段旧校验（三个模式均可能有默认值，避免残留上一模式校验错误）
      formApi?.setFieldError?.(prop, undefined);
    },
    'onUpdate:rangeMin': (v: number | null) => {
      values[`${prop}_min`] = v;
    },
    'onUpdate:rangeMax': (v: number | null) => {
      values[`${prop}_max`] = v;
    },
    'onUpdate:incrementInitial': (v: number | null) => {
      values[`${prop}_initial`] = v;
    },
    'onUpdate:incrementStep': (v: number | null) => {
      values[`${prop}_step`] = v;
    },
  });
}

export interface ColumnsToSchemaOptions {
  /**
   * 是否跳过 customInput / customAll 类型（由父组件插槽处理）
   * @default true
   */
  skipCustomSlots?: boolean;
}

/**
 * 从 SubmitForm columns 中提取「高级设置」字段名。
 *
 * 高级设置是 SubmitForm 的业务概念（`isAdvancedConfig`），Vben Form 通过
 * `advancedFieldNames` + `advancedWrapper` 完成分组渲染，而不是读取 schema 上的标记位。
 * 因此这里只在 schema 之外额外产出字段名列表，供表单实例使用：
 *
 * ```ts
 * const [Form] = useVbenForm({
 *   schema: columnsToSchema(columns),
 *   advancedFieldNames: columnsToAdvancedFieldNames(columns),
 *   advancedWrapper: AdvancedSettingsPanel,
 * });
 * ```
 *
 * 同时兼容旧格式（`prop`）与 Vben 原生格式（`fieldName`）。
 *
 * @param columns - SubmitForm 的 columns 数组
 * @returns 高级设置字段名数组
 */
export function columnsToAdvancedFieldNames(
  columns: Record<string, any>[] = [],
): string[] {
  return columns
    .filter((col) => isAdvancedConfigItem(col))
    .map((col) => col?.prop ?? col?.fieldName)
    .filter(
      (name): name is string => typeof name === 'string' && name.length > 0,
    );
}

/**
 * 将 SubmitForm 的 columns 配置转为 Vben Form 的 schema 数组。
 *
 * @param columns - SubmitForm 的 columns 数组
 * @param options  - 转换选项
 * @returns Vben Form schema 数组
 *
 * @example
 * ```ts
 * const schema = columnsToSchema([
 *   { type: 'input', prop: 'name', label: '名称', required: true },
 *   { type: 'select', prop: 'type', label: '类型', options: [{ value: 1, label: 'A' }] },
 *   { type: 'customInput', prop: 'tag', slot: 'myTag' },
 * ]);
 * // customInput 被跳过，需在模板中用 <template #tag> 提供插槽内容
 * ```
 */
export function columnsToSchema(
  columns: Record<string, any>[],
  options: ColumnsToSchemaOptions = {},
): VbenFormSchema[] {
  const { skipCustomSlots = true } = options;

  return columns
    .filter((col) => {
      if (col.show === false) return false;
      if (skipCustomSlots && ['customAll', 'customInput'].includes(col.type)) {
        return false;
      }
      return true;
    })
    .map((col) => {
      const componentProps: Record<string, any> = {
        // --- SubmitForm 通用 prop 映射 ---
        ...(col.placeholder ? { placeholder: col.placeholder } : {}),
        ...(col.options ? { options: col.options } : {}),
        ...(col.allowClear !== undefined ? { clearable: col.allowClear } : {}),
        ...(col.disabled !== undefined ? { disabled: col.disabled } : {}),

        // --- input/textarea 专用 ---
        ...(col.maxLength
          ? { maxlength: col.maxLength, maxLength: col.maxLength }
          : {}),
        ...(col.showCharCounter !== undefined
          ? { showWordLimit: col.showCharCounter }
          : {}),
        ...(col.autoSize ? { autoSize: col.autoSize } : {}),
        ...(col.isNum ? { isNum: col.isNum } : {}),
        ...(TYPE_MAP[col.type] === 'InputNumber'
          ? { controlsPosition: 'right' }
          : {}),

        // --- textarea upload 专用 ---
        ...(col.aigc ? { aigc: col.aigc } : {}),
        ...(col.fileFormat ? { fileFormat: col.fileFormat } : {}),
        ...(col.httpMethods ? { httpMethods: col.httpMethods } : {}),
        ...(col.httpUrl ? { httpUrl: col.httpUrl } : {}),
        ...(col.httpMethodsTemp
          ? { httpMethodsTemp: col.httpMethodsTemp }
          : {}),
        ...(col.httpUrlTemp ? { httpUrlTemp: col.httpUrlTemp } : {}),
        ...(col.textareaUpload !== undefined
          ? { textareaUpload: col.textareaUpload }
          : {}),

        // --- upload 专用 ---
        ...(col.drag !== undefined ? { drag: col.drag } : {}),
        ...(col.maxSize ? { fileSize: col.maxSize } : {}),
        ...(col.multiple !== undefined ? { multiple: col.multiple } : {}),

        // --- select 专用 ---
        ...(col.mode ? { mode: col.mode } : {}),
        ...(col.filterOption ? { filterMethod: col.filterOption } : {}),
        ...(col.showSearch !== undefined ? { filterable: col.showSearch } : {}),
        ...(col.maxTagCount !== undefined
          ? { maxCollapseTags: col.maxTagCount }
          : {}),
        ...(col.teleported !== undefined ? { teleported: col.teleported } : {}),

        // --- label/value key 自定义 ---
        ...(col.labelKey ? { labelKey: col.labelKey } : {}),
        ...(col.valueKey ? { valueKey: col.valueKey } : {}),

        // --- inputNumber / variableNumber ---
        ...(col.max !== undefined ? { max: col.max } : {}),
        ...(col.min !== undefined ? { min: col.min } : {}),
        ...(col.step !== undefined ? { step: col.step } : {}),
        ...(col.precision !== undefined ? { precision: col.precision } : {}),

        // --- date ---
        ...(col.dateFormat ? { format: col.dateFormat } : {}),
        ...(col.valueFormat ? { valueFormat: col.valueFormat } : {}),
        ...(col.showTime ? { type: 'datetime' } : {}),
        ...(col.disabledDate ? { disabledDate: col.disabledDate } : {}),

        // --- radio/checkbox ---
        ...(col.buttonStyle ? { isButton: col.buttonStyle } : {}),

        // --- switch ---
        ...(col.checkedChildren ? { activeText: col.checkedChildren } : {}),
        ...(col.unCheckedChildren
          ? { inactiveText: col.unCheckedChildren }
          : {}),
        ...(col.loading !== undefined ? { loading: col.loading } : {}),

        // --- autoComplete ---
        ...(col.searchFn ? { fetchSuggestions: col.searchFn } : {}),
        ...(col.selectFn ? { onSelect: col.selectFn } : {}),

        // --- apiCascader / ApiComponent 通用 ---
        ...(col.api ? { api: col.api } : {}),
        ...(col.resultField ? { resultField: col.resultField } : {}),
        ...(col.labelField ? { labelField: col.labelField } : {}),
        ...(col.valueField ? { valueField: col.valueField } : {}),
        ...(col.childrenField ? { childrenField: col.childrenField } : {}),
        ...(col.checkStrictly !== undefined
          ? { checkStrictly: col.checkStrictly }
          : {}),

        // --- 回调函数映射 ---
        // SubmitForm item.change($event, item) → componentProps.onChange
        ...(col.change ? { onChange: col.change } : {}),
        // SubmitForm item.pressEnter() → componentProps.onKeyupEnter
        ...(col.pressEnter ? { onKeyupEnter: col.pressEnter } : {}),
      };

      return {
        component: TYPE_MAP[col.type] || 'Input',
        fieldName: col.prop,
        label: col.label,
        rules: convertOldRulesToVben(col),
        defaultValue: col.defaultValue,
        // 仅显式设置 disabled 时才写入，避免 undefined 覆盖 commonConfig.disabled（全局禁用态）
        ...(col.disabled !== undefined ? { disabled: col.disabled } : {}),
        help: col.controlTip,
        componentProps:
          col.type === 'variableNumber' && col.prop
            ? buildVariableNumberComponentProps(col.prop, componentProps)
            : componentProps,
      };
    });
}
