import type { VbenFormProps } from '#/adapter/form';

import { $t } from '@vben/locales';

export type DictOption = {
  content: string;
  name: string;
};

export type TextLibrarySearchValues = {
  execState?: string;
  generationTimeRange?: string[] | null;
  keyWord?: string;
  state?: string;
  suiteName?: string;
  tag?: string;
  title?: string;
};

export const getFormOptions = (
  execStateOptions: DictOption[] = [],
  stateOptions: DictOption[] = [],
): VbenFormProps => ({
  collapsed: false,
  compact: true,
  commonConfig: {
    labelWidth: 88,
    componentProps: {
      class: 'w-full',
    },
  },
  /** 大屏固定 4 列：第一行 4 个输入，第二行 状态 + 时间 + 操作按钮 */
  wrapperClass:
    'grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-x-4 gap-y-3 items-end',
  schema: [
    {
      component: 'Input',
      fieldName: 'tag',
      label: $t('textLibrary.tag'),
      componentProps: {
        clearable: true,
        placeholder: $t('textLibrary.tag'),
      },
    },
    {
      component: 'Input',
      fieldName: 'keyWord',
      label: $t('textLibrary.keyword'),
      componentProps: {
        clearable: true,
        placeholder: $t('textLibrary.keyword'),
      },
    },
    {
      component: 'Input',
      fieldName: 'title',
      label: $t('textLibrary.publishCopy'),
      componentProps: {
        clearable: true,
        placeholder: $t('textLibrary.publishCopy'),
      },
    },
    {
      component: 'Input',
      fieldName: 'suiteName',
      label: $t('textLibrary.customGroup'),
      componentProps: {
        clearable: true,
        placeholder: $t('textLibrary.customGroup'),
      },
    },
    {
      component: 'Select',
      fieldName: 'execState',
      label: $t('textLibrary.execState'),
      componentProps: {
        clearable: true,
        filterable: true,
        options: execStateOptions.map((item) => ({
          label: item.content,
          value: item.name,
        })),
      },
    },
    {
      component: 'Select',
      fieldName: 'state',
      label: $t('common.status'),
      componentProps: {
        clearable: true,
        filterable: true,
        options: stateOptions.map((item) => ({
          label: item.content,
          value: item.name,
        })),
      },
    },
    {
      component: 'DatePicker',
      fieldName: 'generationTimeRange',
      label: $t('textLibrary.generationTime'),
      componentProps: {
        type: 'daterange',
        format: 'YYYY-MM-DD HH:mm:ss',
        valueFormat: 'YYYY-MM-DD HH:mm:ss',
        startPlaceholder: $t('common.startDate'),
        endPlaceholder: $t('common.endDate'),
        defaultTime: [
          new Date(2000, 0, 1, 0, 0, 0),
          new Date(2000, 0, 1, 23, 59, 59),
        ],
      },
    },
  ],
  submitButtonOptions: {
    content: $t('common.search'),
  },
  resetButtonOptions: {
    content: $t('common.reset'),
  },
  showCollapseButton: false,
  submitOnChange: false,
  submitOnEnter: true,
});
