/**
 * 通用组件共同的使用的基础组件，原先放在 adapter/form 内部，限制了使用范围，这里提取出来，方便其他地方使用
 * 可用于 vben-form、vben-modal、vben-drawer 等组件使用,
 */

import type { Component } from 'vue';

import type { BaseFormComponentType } from '@vben/common-ui';
import type { Recordable } from '@vben/types';

import { defineAsyncComponent, defineComponent, h, markRaw, ref } from 'vue';

import { ApiComponent, globalShareState, IconPicker } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { ElNotification } from 'element-plus';

import DynamicTextarea from '#/components/Textarea/index.vue';
import GroupAutocomplete from '#/components/GroupAutocomplete/index.vue';
import GroupSelect from '#/components/GroupSelect/index.vue';
import InputNumberScope from '#/components/inputNumberScope/index.vue';
import SelectWithLogo from '#/components/SelectWithLogo/index.vue';
import UploadForm from '#/components/upload/uploadForm.vue';
import VariableNumberField from '#/components/VariableNumberField/index.vue';

const ElAutocomplete = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/autocomplete/index'),
    import('element-plus/es/components/autocomplete/style/css'),
  ]).then(([res]) => res.ElAutocomplete),
);
const ElButton = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/button/index'),
    import('element-plus/es/components/button/style/css'),
  ]).then(([res]) => res.ElButton),
);
const ElCascader = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/cascader/index'),
    import('element-plus/es/components/cascader/style/css'),
  ]).then(([res]) => res.ElCascader),
);
const ElCheckbox = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/checkbox/index'),
    import('element-plus/es/components/checkbox/style/css'),
  ]).then(([res]) => res.ElCheckbox),
);
const ElCheckboxButton = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/checkbox/index'),
    import('element-plus/es/components/checkbox-button/style/css'),
  ]).then(([res]) => res.ElCheckboxButton),
);
const ElCheckboxGroup = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/checkbox/index'),
    import('element-plus/es/components/checkbox-group/style/css'),
  ]).then(([res]) => res.ElCheckboxGroup),
);
const ElDatePicker = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/date-picker/index'),
    import('element-plus/es/components/date-picker/style/css'),
  ]).then(([res]) => res.ElDatePicker),
);
const ElDivider = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/divider/index'),
    import('element-plus/es/components/divider/style/css'),
  ]).then(([res]) => res.ElDivider),
);
const ElInput = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/input/index'),
    import('element-plus/es/components/input/style/css'),
  ]).then(([res]) => res.ElInput),
);
const ElInputNumber = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/input-number/index'),
    import('element-plus/es/components/input-number/style/css'),
  ]).then(([res]) => res.ElInputNumber),
);
const ElRadio = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/radio/index'),
    import('element-plus/es/components/radio/style/css'),
  ]).then(([res]) => res.ElRadio),
);
const ElRadioButton = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/radio/index'),
    import('element-plus/es/components/radio-button/style/css'),
  ]).then(([res]) => res.ElRadioButton),
);
const ElRadioGroup = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/radio/index'),
    import('element-plus/es/components/radio-group/style/css'),
  ]).then(([res]) => res.ElRadioGroup),
);
const ElSelect = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/select/index'),
    import('element-plus/es/components/select/style/css'),
  ]).then(([res]) => res.ElSelect),
);
const ElOption = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/select/index'),
    import('element-plus/es/components/select/style/css'),
  ]).then(([res]) => res.ElOption),
);
const ElOptionGroup = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/select/index'),
    import('element-plus/es/components/select/style/css'),
  ]).then(([res]) => res.ElOptionGroup),
);
const ElSelectV2 = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/select-v2/index'),
    import('element-plus/es/components/select-v2/style/css'),
  ]).then(([res]) => res.ElSelectV2),
);
const ElSlider = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/slider/index'),
    import('element-plus/es/components/slider/style/css'),
  ]).then(([res]) => res.ElSlider),
);
const ElSpace = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/space/index'),
    import('element-plus/es/components/space/style/css'),
  ]).then(([res]) => res.ElSpace),
);
const ElSwitch = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/switch/index'),
    import('element-plus/es/components/switch/style/css'),
  ]).then(([res]) => res.ElSwitch),
);
const ElTimePicker = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/time-picker/index'),
    import('element-plus/es/components/time-picker/style/css'),
  ]).then(([res]) => res.ElTimePicker),
);
const ElTreeSelect = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/tree-select/index'),
    import('element-plus/es/components/tree-select/style/css'),
  ]).then(([res]) => res.ElTreeSelect),
);
const ElUpload = defineAsyncComponent(() =>
  Promise.all([
    import('element-plus/es/components/upload/index'),
    import('element-plus/es/components/upload/style/css'),
  ]).then(([res]) => res.ElUpload),
);

const withDefaultPlaceholder = <T extends Component>(
  component: T,
  type: 'input' | 'select',
  componentProps: Recordable<any> = {},
) => {
  return defineComponent({
    name: component.name,
    inheritAttrs: false,
    setup: (props: any, { attrs, expose, slots }) => {
      // 透传组件暴露的方法
      const innerRef = ref();
      expose(
        new Proxy(
          {},
          {
            get: (_target, key) => innerRef.value?.[key],
            has: (_target, key) => key in (innerRef.value || {}),
          },
        ),
      );
      return () => {
        const placeholder =
          props?.placeholder ||
          attrs?.placeholder ||
          $t(`ui.placeholder.${type}`);
        return h(
          component,
          { ...componentProps, placeholder, ...props, ...attrs, ref: innerRef },
          slots,
        );
      };
    },
  });
};

// 这里需要自行根据业务组件库进行适配，需要用到的组件都需要在这里类型说明
export type ComponentType =
  | 'ApiCascader'
  | 'ApiGroupSelect'
  | 'ApiGroupAutocomplete'
  | 'ApiSelectWithLogo'
  | 'ApiSelect'
  | 'ApiTreeSelect'
  | 'Cascader'
  | 'Checkbox'
  | 'CheckboxGroup'
  | 'DatePicker'
  | 'Divider'
  | 'IconPicker'
  | 'Input'
  | 'InputNumber'
  | 'InputNumberScope'
  | 'GroupSelect'
  | 'GroupAutocomplete'
  | 'RadioGroup'
  | 'SelectWithLogo'
  | 'Select'
  | 'Slider'
  | 'Space'
  | 'Switch'
  | 'TimePicker'
  | 'TreeSelect'
  | 'Upload'
  | 'AutoComplete'
  | 'DynamicTextarea'
  | 'UploadFile'
  | 'UploadImg'
  | 'UploadVideo'
  | 'VariableNumber'
  | BaseFormComponentType;

async function initComponentAdapter() {
  const components: Partial<Record<ComponentType, Component>> = {
    // 如果你的组件体积比较大，可以使用异步加载
    // Button: () =>
    // import('xxx').then((res) => res.Button),
    ApiSelect: withDefaultPlaceholder(
      {
        ...ApiComponent,
        name: 'ApiSelect',
      },
      'select',
      {
        component: ElSelectV2,
        loadingSlot: 'loading',
        visibleEvent: 'onVisibleChange',
      },
    ),
    ApiTreeSelect: withDefaultPlaceholder(
      {
        ...ApiComponent,
        name: 'ApiTreeSelect',
      },
      'select',
      {
        component: ElTreeSelect,
        props: { label: 'label', children: 'children' },
        nodeKey: 'value',
        loadingSlot: 'loading',
        optionsPropName: 'data',
        visibleEvent: 'onVisibleChange',
      },
    ),
    ApiCascader: withDefaultPlaceholder(
      {
        ...ApiComponent,
        name: 'ApiCascader',
      },
      'select',
      {
        component: ElCascader,
        loadingSlot: 'loading',
        visibleEvent: 'onVisibleChange',
      },
    ),
    ApiSelectWithLogo: withDefaultPlaceholder(
      {
        ...ApiComponent,
        name: 'ApiSelectWithLogo',
      },
      'select',
      {
        component: markRaw(SelectWithLogo),
        loadingSlot: 'loading',
        visibleEvent: 'onVisibleChange',
      },
    ),
    ApiGroupSelect: withDefaultPlaceholder(
      {
        ...ApiComponent,
        name: 'ApiGroupSelect',
      },
      'select',
      {
        component: markRaw(GroupSelect),
        loadingSlot: 'loading',
        visibleEvent: 'onVisibleChange',
        // ApiComponent 会将选项统一转换为 { label, value, ...rest } 结构，
        // 而 GroupSelect 的 labelField / valueField 默认值即为 label / value，无需额外映射
      },
    ),
    ApiGroupAutocomplete: withDefaultPlaceholder(
      {
        ...ApiComponent,
        name: 'ApiGroupAutocomplete',
      },
      'input',
      {
        component: markRaw(GroupAutocomplete),
        // GroupAutocomplete 为 el-autocomplete，无 loading/visible 事件，
        // options 由 ApiComponent 转换为 { label, value, ...rest } 后传入，
        // GroupAutocomplete 默认 labelField / valueField 即为 label，无需额外映射
      },
    ),
    Cascader: withDefaultPlaceholder(ElCascader, 'select', {
      clearable: true,
      filterable: true,
      props: { label: 'label', value: 'value', children: 'children' },
    }),
    Checkbox: ElCheckbox,
    CheckboxGroup: (props, { attrs, slots }) => {
      let defaultSlot;
      if (Reflect.has(slots, 'default')) {
        defaultSlot = slots.default;
      } else {
        const { options, isButton } = attrs;
        if (Array.isArray(options)) {
          defaultSlot = () =>
            options.map((option) =>
              h(isButton ? ElCheckboxButton : ElCheckbox, option),
            );
        }
      }
      return h(
        ElCheckboxGroup,
        { ...props, ...attrs },
        { ...slots, default: defaultSlot },
      );
    },
    // 自定义默认按钮
    DefaultButton: (props, { attrs, slots }) => {
      return h(ElButton, { ...props, attrs, type: 'info' }, slots);
    },
    // 自定义主要按钮
    PrimaryButton: (props, { attrs, slots }) => {
      return h(ElButton, { ...props, attrs, type: 'primary' }, slots);
    },
    Divider: ElDivider,
    IconPicker: withDefaultPlaceholder(IconPicker, 'select', {
      iconSlot: 'append',
      modelValueProp: 'model-value',
      inputComponent: ElInput,
    }),
    Input: withDefaultPlaceholder(ElInput, 'input'),
    InputNumber: withDefaultPlaceholder(ElInputNumber, 'input'),
    InputNumberScope,
    RadioGroup: (props, { attrs, slots }) => {
      let defaultSlot;
      if (Reflect.has(slots, 'default')) {
        defaultSlot = slots.default;
      } else {
        const { options } = attrs;
        if (Array.isArray(options)) {
          defaultSlot = () =>
            options.map((option) =>
              h(attrs.isButton ? ElRadioButton : ElRadio, option),
            );
        }
      }
      return h(
        ElRadioGroup,
        { ...props, ...attrs },
        { ...slots, default: defaultSlot },
      );
    },
    /** el-select v1 替代 el-select-v2，手动渲染 el-option 避免 props/options 兼容问题。
     *  支持 labelKey / valueKey 自定义字段映射（与 ApiComponent 的 labelField / valueField 语义一致）。
     *  支持分组选项：当 options[0] 包含 options 属性时，识别为分组格式 [{ label, options: [...] }]
     *  并渲染 ElOptionGroup。 */
    Select: defineComponent({
      name: 'VbenSelect',
      inheritAttrs: false,
      setup(_props, { attrs, expose }) {
        const innerRef = ref();
        expose(new Proxy({}, {
          get: (_t, k) => innerRef.value?.[k],
          has: (_t, k) => k in (innerRef.value || {}),
        }));
        return () => {
          const {
            options,
            placeholder: attrPh,
            labelKey,
            valueKey,
            ...rest
          } = attrs as Record<string, any>;
          const ph = attrPh ?? $t('ui.placeholder.select');
          const opts = Array.isArray(options) ? options : [];
          const lk = labelKey || 'label';
          const vk = valueKey || 'value';
          return h(ElSelect, {
            ...rest,
            placeholder: ph,
            ref: innerRef,
            style: { width: '100%' },
          }, {
            default: () => {
              if (opts.length > 0 && opts[0]?.options) {
                // 分组选项：渲染 ElOptionGroup
                return opts.map((group: any) =>
                  h(ElOptionGroup, {
                    key: group.label || group[lk],
                    label: group.label || group[lk],
                  }, {
                    default: () =>
                      (group.options || [])
                        .filter((o: any) => o?.[vk] != null)
                        .map((o: any) =>
                          h(ElOption, {
                            key: o[vk],
                            label: o[lk],
                            value: o[vk],
                            disabled: o.disabled,
                            style: { paddingLeft: '32px' },
                          }),
                        ),
                  }),
                );
              }
              // 扁平选项（现有行为）
              return opts
                .filter((o: any) => o?.[vk] != null)
                .map((o: any) =>
                  h(ElOption, {
                    key: o[vk],
                    label: o[lk],
                    value: o[vk],
                    disabled: o.disabled,
                  }),
                );
            },
          });
        };
      },
    }),
    SelectWithLogo,
    GroupSelect,
    GroupAutocomplete,
    Slider: ElSlider,
    Space: ElSpace,
    Switch: ElSwitch,
    TimePicker: (props, { attrs, slots }) => {
      const { name, id, isRange } = props;
      const extraProps: Recordable<any> = {};
      if (isRange) {
        if (name && !Array.isArray(name)) {
          extraProps.name = [name, `${name}_end`];
        }
        if (id && !Array.isArray(id)) {
          extraProps.id = [id, `${id}_end`];
        }
      }
      return h(
        ElTimePicker,
        {
          ...props,
          ...attrs,
          ...extraProps,
        },
        slots,
      );
    },
    DatePicker: (props, { attrs, slots }) => {
      const { name, id, type } = props;
      const extraProps: Recordable<any> = {};
      if (type && type.includes('range')) {
        if (name && !Array.isArray(name)) {
          extraProps.name = [name, `${name}_end`];
        }
        if (id && !Array.isArray(id)) {
          extraProps.id = [id, `${id}_end`];
        }
      }
      return h(
        ElDatePicker,
        {
          ...props,
          ...attrs,
          ...extraProps,
        },
        slots,
      );
    },
    TreeSelect: withDefaultPlaceholder(ElTreeSelect, 'select'),
    AutoComplete: withDefaultPlaceholder(ElAutocomplete, 'input'),
    DynamicTextarea,
    UploadImg: (props, { attrs, slots }) => {
      return h(UploadForm, { ...props, ...attrs, fileType: 'uploadImg' }, slots);
    },
    UploadVideo: (props, { attrs, slots }) => {
      return h(UploadForm, { ...props, ...attrs, fileType: 'uploadVideo' }, slots);
    },
    UploadFile: (props, { attrs, slots }) => {
      return h(UploadForm, { ...props, ...attrs, fileType: 'uploadFile' }, slots);
    },
    VariableNumber: VariableNumberField,
    Upload: ElUpload,
  };

  // 将组件注册到全局共享状态中
  globalShareState.setComponents(components);

  // 定义全局共享状态中的消息提示
  globalShareState.defineMessage({
    // 复制成功消息提示
    copyPreferencesSuccess: (title, content) => {
      ElNotification({
        title,
        message: content,
        position: 'bottom-right',
        duration: 0,
        type: 'success',
      });
    },
  });
}

export { initComponentAdapter };
