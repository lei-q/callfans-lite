import { $t } from '@vben/locales';

function t(key: string, fallback: string) {
  const value = $t(key as never) as string;
  return value && value !== key ? value : fallback;
}

export function getBatchOperationBaseColumns() {
  return [
    {
      type: 'select',
      label: t('account.batchOperation.repeatType', '重复类型'),
      prop: 'scheduleType',
      options: [],
      disabled: true,
      labelKey: 'content',
      valueKey: 'name',
    },
    {
      type: 'select',
      label: t('account.batchOperation.selectApp', '选择应用'),
      prop: 'appId',
      disabled: true,
      options: [],
      labelKey: 'appName',
      valueKey: 'appId',
    },
    {
      type: 'input',
      label: t('account.batchOperation.taskName', '任务名称'),
      prop: 'title',
      required: true,
      rules: [
        {
          required: true,
          message: t(
            'account.batchOperation.taskNamePlaceholder',
            '请输入任务名称',
          ),
        },
      ],
    },
    {
      type: 'select',
      label: t('account.batchOperation.selectTask', '选择任务'),
      prop: 'programId',
      allowClear: true,
      required: true,
      options: [],
      labelKey: 'applicationType',
      valueKey: 'id',
      rules: [
        {
          required: true,
          message: t(
            'account.batchOperation.selectTaskPlaceholder',
            '请选择任务',
          ),
        },
      ],
    },
    {
      type: 'customInput',
      label: t('account.batchOperation.tag', '标签'),
      prop: 'tagId',
      slot: 'taskTag',
      placeholder: t('account.batchOperation.tagPlaceholder', '请选择标签'),
      rules: [],
    },
    {
      type: 'customInput',
      label: t('account.batchOperation.executeCount', '执行次数(全局)'),
      prop: 'globalExecuteCount',
      slot: 'globalExecuteCount',
      rules: [
        {
          required: true,
          message: t(
            'account.batchOperation.executeCountPlaceholder',
            '请输入执行次数',
          ),
        },
      ],
    },
    {
      type: 'customInput',
      label: t('account.batchOperation.executeDate', '执行日期'),
      prop: 'startDate',
      slot: 'startDate',
      rules: [
        {
          required: true,
          message: t(
            'account.batchOperation.executeDatePlaceholder',
            '请选择执行日期',
          ),
        },
      ],
    },
    {
      type: 'customInput',
      label: t('account.batchOperation.executeWindow', '执行窗口'),
      prop: 'timeZone',
      slot: 'timeZone',
    },
    {
      type: 'customInput',
      label: '间隔时间',
      prop: 'interval',
      slot: 'interval',
    },
  ];
}
