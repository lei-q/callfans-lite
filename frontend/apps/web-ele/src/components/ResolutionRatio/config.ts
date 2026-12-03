import { $t } from '@vben/locales';

export function columns() {
  return [
    {
      type: 'select',
      label: $t('resolutionRatio.resolution'),
      prop: 'ratioValue',
      options: [] as unknown[],
      labelKey: 'content',
      valueKey: 'content',
      placeholder: $t('resolutionRatio.pleaseSelectResolution'),
    },
  ];
}

export function rules() {
  return {
    ratioValue: [{ required: true, message: $t('resolutionRatio.pleaseSelectResolution') }],
  };
}
