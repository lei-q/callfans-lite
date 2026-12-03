import { $t } from '@vben/locales';

export function getFormOptions(planScopeOptions = []) {
  return {
    collapsed: false,
    schema: [
      {
        component: 'Input',
        fieldName: 'planName',
        label: $t('account.planManage.planName'),
        componentProps: { clearable: true },
      },
      {
        component: 'Select',
        fieldName: 'planScope',
        label: $t('account.planManage.planScope'),
        componentProps: {
          clearable: true,
          options: planScopeOptions.map((item) => ({
            label: item.content,
            value: item.name,
          })),
        },
      },
    ],
    showCollapseButton: false,
    submitOnEnter: true,
  };
}

export function useColumns() {
  return [
    { field: 'id', title: $t('account.planManage.planId'), minWidth: 120 },
    { field: 'planName', title: $t('account.planManage.planName'), minWidth: 180 },
    { field: 'planScope', title: $t('account.planManage.planScope'), minWidth: 120, slots: { default: 'planScope' } },
    { field: 'appName', title: $t('account.planManage.belongTo'), minWidth: 180, slots: { default: 'appName' } },
    { field: 'rltState', title: $t('account.planManage.status'), minWidth: 120, slots: { default: 'rltState' } },
    { field: 'createTime', title: $t('account.planManage.createTime'), minWidth: 180 },
    { field: 'action', title: $t('common.operation'), minWidth: 170, slots: { default: 'action' } },
  ];
}

