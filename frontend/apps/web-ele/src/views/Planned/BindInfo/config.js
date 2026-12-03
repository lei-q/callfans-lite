import { $t } from '@vben/locales';

export function getFormOptions() {
  return {
    collapsed: false,
    schema: [
      {
        component: 'Input',
        fieldName: 'searchValue',
        label: $t('planned.bindSearchValue'),
        componentProps: { clearable: true },
      },
    ],
    showCollapseButton: false,
    submitOnEnter: true,
  };
}

export function useColumns() {
  return [
    { type: 'checkbox', width: 50, align: 'center' },
    { field: 'appAccount', title: $t('planned.bindAccount'), minWidth: 140 },
    { field: 'deviceIp', title: $t('planned.bindIp'), minWidth: 130 },
    { field: 'deviceAliases', title: $t('planned.bindDeviceAlias'), minWidth: 140 },
    { field: 'appName', title: $t('planned.bindAppType'), minWidth: 140 },
    {
      field: 'state',
      title: $t('planned.bindState'),
      minWidth: 100,
      slots: { default: 'state' },
    },
  ];
}

