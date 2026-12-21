import type { VbenFormProps } from '#/adapter/form';
import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import { getDispatchPageApi, getSuitePageApi } from '#/api';

import { $t } from '@vben/locales';
import dayjs from 'dayjs';

export type OptionItem = {
  content?: string;
  id?: number;
  name?: string;
  suiteName?: string;
  [key: string]: any;
};

export type CascaderOption = {
  label: string;
  value: number;
  children?: CascaderOption[];
};

export type TaskRow = {
  appName?: string;
  cellGroup?: string;
  createTime?: string;
  createUserName?: string;
  /** 当前页任务日志聚合：执行设备数 */
  deviceCount?: number;
  /** 当前页任务日志聚合：耗时（秒） */
  durationSeconds?: number;
  /** 当前页任务日志聚合：失败设备数 */
  failedDeviceCount?: number;
  /** 当前页任务日志聚合：最近一条失败日志原因 */
  failReason?: string;
  id: number;
  rpaJobId?: number;
  taskStatus?: string;
  taskStatusEnum?: string;
  taskType?: string;
  title?: string;
  projectName?: string;
};

export type TaskLogRow = {
  accId?: number;
  deviceAliases?: string;
  deviceIp?: string;
  endTime?: string;
  id: number;
  rpaTaskId?: number;
  scheduleId?: number;
  startTime?: string;
  taskDocuments?: Array<{
    file?: string;
    fileName?: string;
    fileOriginalName?: string;
  }>;
  /** 结果文档（RPA 执行产出，后端字段 resultDocuments） */
  resultDocuments?: Array<{
    file?: string;
    fileName?: string;
    fileOriginalName?: string;
  }>;
  taskPics?: Array<{ file?: string; fileName?: string; fileOriginalName?: string }>;
  /** AI 诊断图 */
  aiPhotos?: Array<{ file?: string; fileName?: string; fileOriginalName?: string }>;
  /** AI 诊断日志 */
  aiLog?: string | null;
  /**
   * AI 诊断多次上送记录（老 → 新）。
   * 一次任务可能调用多次 AI、上送多次；历史数据可能没有该字段，回退用 aiLog / aiPhotos。
   */
  aiLogRecords?: Array<{
    aiLog?: null | string;
    aiPhotos?: Array<{
      file?: string;
      fileName?: string;
      fileOriginalName?: string;
    }>;
    createTime?: null | string;
  }>;
  /**
   * 关键结果数据，后端可能返回 JSON 字符串、字符串数组或对象，
   * 结构为 { fields: [...], records: [...] }
   */
  taskJsonContents?: unknown;
  taskStatus?: string;
  taskStatusEnum?: string;
};

export const getFormOptions = (
  taskStatusOptions: OptionItem[] = [],
  cascaderOptions: CascaderOption[] = [],
  options: {
    handleReset?: () => Promise<void>;
    onProjectAffiliationChange?: (value: any) => void;
  } = {},
): VbenFormProps => ({
  collapsed: false,
  commonConfig: { labelWidth: 130 },
  wrapperClass: 'grid-cols-1 md:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4',
  schema: [
    // {
    //   component: 'Input',
    //   fieldName: 'projectName',
    //   label: $t('task.projectName'),
    //   componentProps: { clearable: true },
    // },
    {
      component: 'ApiSelect',
      fieldName: 'projectAffiliation',
      label: $t('task.projectAffiliation'),
      defaultValue: '0',
      componentProps: {
        api: () =>
          getDispatchPageApi({
            current: 1,
            size: 10000,
          }),
        afterFetch: (res: any) => {
          let list = [{ label: $t('task.dailyTasks'), value: '0' }];
          return list.concat(
            res?.data?.records?.map((item: any) => ({
              label: item.projectName,
              value: item.projectId,
            })),
          );
        },
        resultField: 'data.records',
        clearable: true,
        // multiple: true,
        filterable: true,
        onChange: (value: any) => options.onProjectAffiliationChange?.(value),
        // collapseTags: true,
        // collapseTagsTooltip: true,
      },
    },
    {
      component: 'Select',
      fieldName: 'taskStatus',
      label: $t('task.status'),
      componentProps: {
        clearable: true,
        filterable: true,
        options: taskStatusOptions.map((item) => ({
          label: item.content,
          value: item.name,
        })),
      },
    },
    {
      component: 'ApiGroupSelect',
      fieldName: 'groupId',
      label: $t('task.group'),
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
        filterable: true,
      },
    },
    {
      component: 'Input',
      fieldName: 'deviceIp',
      label: $t('task.deviceIp'),
      componentProps: { clearable: true },
    },
    {
      component: 'Input',
      fieldName: 'title',
      label: $t('task.taskName'),
      componentProps: { clearable: true },
    },
    {
      component: 'Input',
      fieldName: 'failReason',
      label: $t('task.failReason'),
      componentProps: { clearable: true },
    },
    {
      component: 'Input',
      fieldName: 'userName',
      label: $t('task.createUserName'),
      componentProps: { clearable: true },
    },
    {
      component: 'Cascader',
      fieldName: 'appTaskType',
      label: $t('task.taskCategory'),
      componentProps: {
        clearable: true,
        filterable: true,
        collapseTags: true,
        collapseTagsTooltip: true,
        options: cascaderOptions,
        props: {
          label: 'label',
          value: 'value',
          children: 'children',
          multiple: true,
        },
      },
    },
    {
      component: 'DatePicker',
      fieldName: 'executionTimeRange',
      label: $t('task.executionTime'),
      defaultValue: [
        dayjs().subtract(6, 'day').startOf('day').format('YYYY-MM-DD HH:mm:ss'),
        dayjs().endOf('day').format('YYYY-MM-DD HH:mm:ss'),
      ],
      componentProps: {
        type: 'daterange',
        format: 'YYYY-MM-DD HH:mm:ss',
        valueFormat: 'YYYY-MM-DD HH:mm:ss',
        defaultTime: [
          new Date(2000, 0, 1, 0, 0, 0),
          new Date(2000, 0, 1, 23, 59, 59),
        ],
      },
    },
  ],
  showCollapseButton: true,
  submitOnChange: false,
  submitOnEnter: true,
  ...(options.handleReset ? { handleReset: options.handleReset } : {}),
});

function pad2(value: number) {
  return String(value).padStart(2, '0');
}

/** 秒 → mm:ss / h:mm:ss，无日志时显示 - */
function formatDuration(seconds?: number) {
  const total = Number(seconds);
  if (!Number.isFinite(total) || total < 0) return '-';
  const whole = Math.floor(total);
  const hours = Math.floor(whole / 3600);
  const minutes = Math.floor((whole % 3600) / 60);
  const secs = whole % 60;
  return hours > 0
    ? `${hours}:${pad2(minutes)}:${pad2(secs)}`
    : `${pad2(minutes)}:${pad2(secs)}`;
}

/** 多设备失败时补一个数量前缀，原文保留错误码 */
function formatFailReason(row: TaskRow) {
  let reason = (row.failReason || '').trim();
  const status = row.taskStatusEnum || row.taskStatus || '';
  const isFailed = status === 'FAIL' || status === 'TIMEOUT';
  if (!reason) return isFailed ? $t('task.failureNoDetail') : '-';
  // 历史 AI 日志是 JSON 数组，列表里只保留可读的失败文案。
  reason = reason.replace(/\[\{[\s\S]*?\}\]\s*/g, '').trim();
  if (!reason) return isFailed ? $t('task.failureNoDetail') : '-';
  const failedCount = Number(row.failedDeviceCount) || 0;
  return failedCount > 1
    ? `${$t('task.failedDeviceCount', { count: failedCount })} · ${reason}`
    : reason;
}

export function useColumns(
  _onActionClick: (ctx: { code: string; row: TaskRow }) => void,
): VxeTableGridOptions<TaskRow>['columns'] {
  return [
    { type: 'checkbox', width: 50, align: 'center' },
    {
      field: 'createUserName',
      title: $t('task.createUserName'),
      minWidth: 140,
    },
    { field: 'appName', title: $t('task.appName'), minWidth: 140 },
    // { field: 'projectName', title: $t('task.projectName'), minWidth: 140 },
    { field: 'taskType', title: $t('task.taskType'), minWidth: 140 },
    {
      field: 'title',
      title: $t('task.taskName'),
      minWidth: 180,
      formatter: (res) => {
        return `${res.row.projectName ? res.row.projectName + ' - ' : ''}${res.row.title}`;
      },
    },
    { field: 'cellGroup', title: $t('task.cellGroup'), minWidth: 140 },
    {
      field: 'taskStatus',
      title: $t('task.status'),
      minWidth: 120,
      slots: { default: 'taskStatus' },
    },
    {
      field: 'deviceCount',
      title: $t('task.deviceCount'),
      width: 110,
      align: 'center',
      formatter: ({ cellValue }) => cellValue ?? '-',
    },
    {
      field: 'durationSeconds',
      title: $t('task.duration'),
      width: 120,
      formatter: ({ row }) => formatDuration(row.durationSeconds),
    },
    {
      field: 'failReason',
      title: $t('task.failReason'),
      minWidth: 260,
      showOverflow: 'tooltip',
      formatter: ({ row }) => formatFailReason(row),
    },
    {
      field: 'createTime',
      title: $t('task.createTime'),
      width: 190,
      showOverflow: 'tooltip',
    },
    {
      field: 'action',
      title: $t('task.operation'),
      minWidth: 260,
      fixed: 'right',
      slots: { default: 'action' },
    },
  ];
}
