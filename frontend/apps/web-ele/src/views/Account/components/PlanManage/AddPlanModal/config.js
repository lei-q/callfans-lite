import { $t } from '@vben/locales';

export function getFormOptions() {
  return {
    collapsed: false,
    schema: [
      {
        component: 'Input',
        fieldName: 'planName',
        label: $t('account.planManage.planName'),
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
    { field: 'id', title: $t('account.planManage.planId'), minWidth: 120 },
    { field: 'planName', title: $t('account.planManage.planName'), minWidth: 180 },
    { field: 'planScope', title: $t('account.planManage.planScope'), minWidth: 120, slots: { default: 'planScope' } },
    { field: 'appName', title: $t('account.planManage.belongTo'), minWidth: 160, slots: { default: 'appName' } },
    { field: 'createTime', title: $t('account.planManage.createTime'), minWidth: 160 },
  ];
}

