import { $t } from '@vben/locales';

import validator from '#/utils/validator';

export function getColumns() {
  return [
    {
      type: 'input',
      label: $t('pluginLibrary.mainTitleLabel'),
      prop: 'title',
      maxLength: 50,
      placeholder: $t('common.pleaseInput'),
      rules: [
        { required: true, message: $t('pluginLibrary.pleaseEnterMainTitle') },
      ],
    },
    {
      type: 'textarea',
      label: $t('pluginLibrary.subtitleLabel'),
      prop: 'subtitle',
      maxLength: 200,
      autoSize: { minRows: 2, maxRows: 6 },
      placeholder: $t('common.pleaseInput'),
      rules: [
        { required: true, message: $t('pluginLibrary.pleaseEnterSubtitle') },
        validator('minLength10'),
      ],
    },
    {
      type: 'textarea',
      label: $t('pluginLibrary.linkLabel'),
      prop: 'link',
      maxLength: 500,
      autoSize: { minRows: 2, maxRows: 6 },
      placeholder: $t('common.pleaseInput'),
      rules: [{ required: true, message: $t('pluginLibrary.pleaseEnterLink') }],
    },
    {
      type: 'uploadImg',
      label: $t('pluginLibrary.iconLabel'),
      prop: 'iconUrl',
      maxSize: 5120, // KB；与 Platform 应用管理 logo 一致（上游 standard 是 30，Lite 放宽）
      rules: [{ required: true, message: $t('pluginLibrary.pleaseUploadIcon') }],
    },
    {
      type: 'customInput',
      slot: 'aiGroupName',
      label: $t('pluginLibrary.groupLabel'),
      prop: 'aiGroupName',
      rules: [
        { required: true, message: $t('pluginLibrary.pleaseEnterGroup') },
        validator('maxLength20'),
      ],
    },
    {
      type: 'uploadImg',
      label: $t('pluginLibrary.groupIconLabel'),
      prop: 'groupIconUrl',
      maxSize: 5120, // KB；与 Platform 应用管理 logo 一致（上游 standard 是 30，Lite 放宽）
      show: false,
      rules: [
        { required: true, message: $t('pluginLibrary.pleaseUploadGroupIcon') },
      ],
    },
    {
      type: 'switch',
      label: $t('pluginLibrary.shelveLabel'),
      prop: 'aiState',
      show: false,
    },
  ];
}
