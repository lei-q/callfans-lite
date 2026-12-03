import type { TableInstance } from 'element-plus';
import type { DeviceClusterRow } from '../../device-pool/types';
import type { VbenFormProps } from '#/adapter/form';

import { getAccountTagListApi, getSuitePageApi } from '#/api';
import { $t } from '@vben/locales';

import type { Ref } from 'vue';

/**
 * 设备集群弹窗 — 搜索表单配置
 */
export function getFormOptions(): VbenFormProps {
  return {
    collapsed: false,
    commonConfig: { labelWidth: 0 },
    wrapperClass: 'grid-cols-24 gap-3',
    schema: [
      {
        component: 'Input',
        fieldName: 'condition',
        label: '',
        formItemClass: 'col-span-6',
        componentProps: {
          clearable: true,
          placeholder: $t(
            'dispatchCenter.deviceCluster.table.searchPlaceholder',
          ),
        },
      },
      {
        component: 'ApiGroupSelect',
        fieldName: 'suiteIds',
        label: '',
        formItemClass: 'col-span-5',
        componentProps: {
          api: () =>
            getSuitePageApi({
              current: 1,
              size: 10000,
            }),
          resultField: 'data.records',
          labelField: 'suiteName',
          valueField: 'id',
          clearable: true,
          multiple: true,
          filterable: true,
          collapseTags: true,
          collapseTagsTooltip: true,
          placeholder: $t('dispatchCenter.deviceCluster.table.accountGroup'),
        },
      },
      {
        component: 'Select',
        fieldName: 'deviceStatus',
        label: '',
        formItemClass: 'col-span-4',
        componentProps: {
          clearable: true,
          placeholder: $t('dispatchCenter.deviceCluster.table.onlineStatus'),
          labelKey: 'content',
          valueKey: 'name',
        },
      },
      {
        component: 'Select',
        fieldName: 'eventTaskStatus',
        label: '',
        formItemClass: 'col-span-4',
        componentProps: {
          clearable: true,
          placeholder: $t('dispatchCenter.deviceCluster.table.taskStatus'),
          labelKey: 'content',
          valueKey: 'name',
        },
      },
      {
        component: 'ApiSelect',
        fieldName: 'tagId',
        label: '',
        formItemClass: 'col-span-5',
        componentProps: {
          api: getAccountTagListApi,
          resultField: 'data',
          labelField: 'tagName',
          valueField: 'tagId',
          clearable: true,
          multiple: true,
          filterable: true,
          collapseTags: true,
          collapseTagsTooltip: true,
          placeholder: $t('dispatchCenter.deviceCluster.table.tag'),
        },
      },
    ],
    submitOnEnter: true,
  };
}

/** el-table 列定义 — 用于重构后的独立表格组件 */
export interface TableColumnDef {
  prop: string;
  label: string;
  width?: number;
  minWidth?: number;
  slot?: string;
  align?: string;
}

export function getTableColumnDefs(): TableColumnDef[] {
  return [
    {
      prop: 'nodeId',
      label: $t('dispatchCenter.deviceCluster.table.nodeId'),
      slot: 'nodeSlot',
    },
    {
      prop: 'deviceStatus',
      label: $t('dispatchCenter.deviceCluster.table.connectivity'),
      slot: 'deviceStatusSlot',
    },
    {
      prop: 'dispatchStatus',
      label: $t('dispatchCenter.deviceCluster.table.dispatchStatus'),
      minWidth: 130,
      slot: 'dispatchStatusSlot',
    },
    {
      prop: 'operationNum',
      label: $t('dispatchCenter.deviceCluster.table.operationCount'),
      minWidth: 80,
      slot: 'operationNumSlot',
    },
    {
      prop: 'deviceTagList',
      label: $t('dispatchCenter.deviceCluster.table.tag'),
      minWidth: 180,
      slot: 'deviceTagListSlot',
    },
    {
      prop: 'actions',
      label: $t('dispatchCenter.deviceCluster.table.actions'),
      slot: 'actionsSlot',
    },
  ];
}

// ======================== 组件对外暴露类型 ========================

/** DeviceClusterTable 的 defineExpose 类型 */
export interface DeviceClusterTableExpose {
  /** 当前列表使用的筛选条件（跨页全选复用同一条件） */
  getSearchParams: () => Record<string, any>;
  loadData: () => Promise<void>;
  tableData: Ref<DeviceClusterRow[]>;
  elTable: Ref<TableInstance | undefined>;
}
