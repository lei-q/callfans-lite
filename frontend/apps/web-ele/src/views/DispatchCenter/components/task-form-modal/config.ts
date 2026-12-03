import { getApplicationManagementPageApi } from '#/api';
import { $t } from '@vben/locales';
import { z } from '#/adapter/form';
import { getWhetherOptions } from '#/dic-data';
export interface TaskFormData {
  /** 项目 ID */
  projectId: string;
  /** 项目创建时间（后端字段名为 crateTime） */
  crateTime?: string;
  /** 项目创建时间兼容字段 */
  createTime?: string;
  /** 项目名称 */
  projectName: string;
  /** 到预设开始时间自动启动（后端新增，默认 false） */
  autoStart?: boolean;
  /** 核心业务场景编码 */
  business: string;
  /** 核心业务场景名称 */
  businessName: string;
  /** 目标链接 */
  targetUrl: string;
  /** 主播号 */
  anchorId?: string;
  /** 主播昵称 */
  anchorName?: string;
  /** 项目优先级编码 */
  priority: string;
  /** 项目优先级名称 */
  priorityName: string;
  /** 应用 ID */
  appId: string;
  /** 应用名称 */
  appName: string;
  /** 设备范围（设备数量） */
  deviceScope: number;
  /** 开始时间 */
  startTime: string;
  /** 结束时间 */
  endTime: string;
  /** 项目状态编码 */
  projectStatus: string;
  /** 项目状态名称 */
  projectStatusName: string;
  /** 选中的设备列表 */
  deviceGroup?: Record<string, any>[];
  /** 设备范围（展示用） */
  deviceRange?: string;
  /** 时间范围（表单字段：[开始时间, 结束时间]） */
  timeRange?: [string, string];
  deviceIds?: string[];
}

/** Card 1 "基础与标的配置"（前 4 个字段） */
export function getBaseConfigSchema() {
  return [
    {
      component: 'Input',
      fieldName: 'projectName',
      label: $t('dispatchCenter.taskForm.field.projectName'),
      rules: 'required',
      formItemClass: 'col-span-2',
      componentProps: {
        placeholder: $t('dispatchCenter.taskForm.placeholder.projectName'),
        maxlength: 30,
      },
    },
    {
      component: 'Select',
      fieldName: 'business',
      label: $t('dispatchCenter.taskForm.field.business'),
      rules: 'required',
      componentProps: {
        placeholder: $t('dispatchCenter.taskForm.placeholder.business'),
        labelKey: 'content',
        valueKey: 'name',
      },
    },
    {
      component: 'ApiSelectWithLogo',
      label: $t('dispatchCenter.taskForm.field.appId'),
      componentProps: {
        allowClear: true,
        filterable: true,
        api: () =>
          getApplicationManagementPageApi({
            applicationStatus: 0,
            current: 1,
            size: 10000,
          }),
        labelField: 'applicationName',
        logoField: 'logoPath',
        placeholder: $t('dispatchCenter.taskForm.placeholder.appId'),
        resultField: 'data.records',
        valueField: 'id',
      },
      rules: 'required',
      fieldName: 'appId',
    },
    {
      component: 'Input',
      fieldName: 'timeRange',
      label: $t('dispatchCenter.taskForm.field.timeRange'),
      formItemClass: 'col-span-2',
      rules: z
        .any()
        // 第一关：至少有一个值被填入（两个都空 → 提示选择起止时间）
        .refine(
          (val) => {
            if (val === null || val === undefined) return true;
            if (!Array.isArray(val)) return false;
            const [start, end] = val;
            return !!(start || end);
          },
          { message: $t('multiTrackTimeline.pleaseSelectTimeRange') },
        )
        // 第二关：开始时间不能为空
        .refine(
          (val) => {
            if (val === null || val === undefined) return true;
            if (!Array.isArray(val)) return false;
            return !!val[0];
          },
          { message: $t('multiTrackTimeline.pleaseSelectStartTime') },
        )
        // 第三关：结束时间不能为空
        .refine(
          (val) => {
            if (val === null || val === undefined) return true;
            if (!Array.isArray(val)) return false;
            return !!val[1];
          },
          { message: $t('multiTrackTimeline.pleaseSelectEndTime') },
        )
        // 第四关：结束时间必须大于开始时间
        .refine(
          (val) => {
            if (val === null || val === undefined) return true;
            if (!Array.isArray(val)) return false;
            const [start, end] = val;
            if (!start || !end) return true;
            return new Date(end).getTime() > new Date(start).getTime();
          },
          { message: $t('multiTrackTimeline.endTimeMustBeAfterStartTime') },
        ),
      defaultValue: [],
    },
  ] as const;
}

/** Card 2 "调度与资源分配" */
export function getBusinessConfigSchema() {
  return [
    {
      component: 'Input',
      fieldName: 'targetUrl',
      label: $t('dispatchCenter.taskForm.field.targetUrl'),
      formItemClass: 'col-span-2',
      // rules: 'required',
      componentProps: {
        placeholder: $t('dispatchCenter.taskForm.placeholder.targetUrl'),
        maxlength: 1000,
      },
    },
    {
      component: 'Input',
      fieldName: 'anchorId',
      label: $t('dispatchCenter.taskForm.field.anchorId'),
      // rules: 'required',
      componentProps: {
        placeholder: $t('dispatchCenter.taskForm.placeholder.anchorId'),
        maxlength: 1000,
      },
    },
    {
      component: 'Input',
      fieldName: 'anchorName',
      label: $t('dispatchCenter.taskForm.field.anchorName'),
      // rules: 'required',
      componentProps: {
        placeholder: $t('dispatchCenter.taskForm.placeholder.anchorName'),
        maxlength: 1000,
      },
    },
    {
      component: 'Select',
      fieldName: 'audienceListCapture',
      defaultValue: false,
      componentProps: {
        placeholder: $t('dispatchCenter.taskForm.placeholder.audienceListCapture'),
        options: getWhetherOptions(),
      },
      label: $t('dispatchCenter.taskForm.field.audienceListCapture'),
    },
    {
      component: 'Select',
      fieldName: 'commentUserCapture',
      defaultValue: false,
      componentProps: {
        placeholder: $t('dispatchCenter.taskForm.placeholder.commentUserCapture'),
        options: getWhetherOptions(),
      },
      label: $t('dispatchCenter.taskForm.field.commentUserCapture'),
    },
  ] as const;
}

/** Card 2 "调度与资源分配" */
export function getScheduleConfigSchema() {
  return [
    {
      component: 'Select',
      fieldName: 'priority',
      label: $t('dispatchCenter.taskForm.field.priority'),
      rules: 'required',
      componentProps: {
        placeholder: $t('dispatchCenter.taskForm.placeholder.priority'),
        labelKey: 'content',
        valueKey: 'name',
      },
    },
    {
      // 到预设开始时间自动从「待命」进入「执行中」；默认关闭
      component: 'Switch',
      fieldName: 'autoStart',
      defaultValue: false,
      label: $t('dispatchCenter.taskForm.field.autoStart'),
      help: $t('dispatchCenter.taskForm.autoStartHelp'),
    },
  ] as const;
}

/**
 * 完整表单 schema（向后兼容）
 */
export function getTaskFormSchema() {
  console.log('WhetherOptions');
  return [
    ...getBaseConfigSchema(),
    ...getBusinessConfigSchema(),
    ...getScheduleConfigSchema(),
  ];
}
