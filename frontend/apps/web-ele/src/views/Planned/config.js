/*
 * @Author: 小妹 cuiling.liu@callfanai.com
 * @Date: 2026-05-19 16:42:52
 * @LastEditors: 小妹 cuiling.liu@callfanai.com
 * @LastEditTime: 2026-05-21 14:18:07
 * @FilePath: \workSpace\social-media-web-vue3\apps\web-ele\src\views\Planned\config.js
 * @Description: 这是默认设置,请设置`customMade`, 打开koroFileHeader查看配置 进行设置: https://github.com/OBKoro1/koro1FileHeader/wiki/%E9%85%8D%E7%BD%AE
 */
import { $t } from '@vben/locales';

export function getFormOptions(planScopeOptions = [], planStateOptions = []) {
  return {
    collapsed: false,
    commonConfig: {
      labelWidth: 140,
    },
    schema: [
      {
        component: 'Input',
        fieldName: 'planName',
        label: $t('planned.planName'),
        componentProps: { clearable: true },
      },
      {
        component: 'Select',
        fieldName: 'planScope',
        label: $t('planned.planScope'),
        componentProps: {
          clearable: true,
          filterable: true,
          options: (planScopeOptions || []).map((item) => ({
            label: item.content,
            value: item.name,
          })),
        },
      },
      {
        component: 'Input',
        fieldName: 'searchValue',
        label: $t('planned.searchValue'),
        componentProps: { clearable: true },
      },
      {
        component: 'Select',
        fieldName: 'planState',
        label: $t('planned.planState'),
        componentProps: {
          clearable: true,
          filterable: true,
          options: (planStateOptions || []).map((item) => ({
            label: item.content,
            value: item.name,
          })),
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
    { field: 'createUserName', title: $t('planned.creator'), minWidth: 130 },
    { field: 'id', title: $t('planned.planNumber'), minWidth: 120 },
    {
      field: 'planName',
      title: $t('planned.planName'),
      minWidth: 220,
      showOverflow: 'tooltip',
    },
    {
      field: 'planScope',
      title: $t('planned.planScope'),
      minWidth: 120,
      slots: { default: 'planScope' },
    },
    {
      field: 'appName',
      title: $t('planned.accountDevice'),
      minWidth: 240,
      align: 'center',
      headerAlign: 'center',
      slots: { default: 'appName' },
    },
    {
      field: 'planState',
      title: $t('planned.planState'),
      minWidth: 120,
      align: 'center',
      headerAlign: 'center',
      slots: { default: 'planState' },
    },
    { field: 'createTime', title: $t('common.createTime'), minWidth: 170 },
    {
      field: 'action',
      fixed: 'right',
      width: 340,
      minWidth: 340,
      title: $t('common.operation'),
      slots: { default: 'action' },
    },
  ];
}

