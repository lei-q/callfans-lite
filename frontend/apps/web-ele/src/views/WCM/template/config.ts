import { $t } from '@vben/locales';

export function getFormOptions() {
  return {
    collapsed: false,
    commonConfig: {
      labelWidth: 120,
    },
    schema: [
      {
        component: 'Input',
        fieldName: 'templateName',
        label: $t('wcm.templateName'),
        componentProps: { clearable: true },
      },
      {
        component: 'Select',
        fieldName: 'templateStatus',
        label: $t('common.status'),
        componentProps: {
          clearable: true,
          options: [
            { label: $t('common.enable'), value: 1 },
            { label: $t('common.disable'), value: 0 },
          ],
        },
      },
      {
        component: 'DatePicker',
        fieldName: 'lastEndTime',
        label: $t('wcm.lastEndTime'),
        componentProps: {
          type: 'daterange',
          format: 'YYYY-MM-DD HH:mm:ss',
          valueFormat: 'YYYY-MM-DD HH:mm:ss',
          clearable: true,
          startPlaceholder: $t('wcm.startDatePlaceholder'),
          endPlaceholder: $t('wcm.endDatePlaceholder'),
        },
      },
    ],
    showCollapseButton: true,
    submitOnEnter: true,
  };
}

export function useColumns() {
  return [
    { type: 'checkbox', width: 50, align: 'center' },
    {
      field: 'templateName',
      title: $t('wcm.templateName'),
      minWidth: 160,
      showOverflow: true,
    },
    { field: 'triggerTime', title: $t('wcm.triggerTimeHour'), minWidth: 120 },
    { field: 'lastEndTime', title: $t('wcm.lastEndTime'), minWidth: 170 },
    { field: 'executionTimes', title: $t('wcm.executionTimes'), minWidth: 100 },
    {
      field: 'templateStatus',
      title: $t('common.status'),
      minWidth: 100,
      slots: { default: 'templateStatus' },
    },
    {
      field: 'log',
      title: $t('wcm.executionLog'),
      minWidth: 100,
      slots: { default: 'log' },
    },
    {
      field: 'action',
      fixed: 'right',
      width: 280,
      minWidth: 280,
      title: $t('common.operation'),
      slots: { default: 'action' },
    },
  ];
}
