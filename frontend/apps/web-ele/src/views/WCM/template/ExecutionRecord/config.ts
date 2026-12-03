import { $t } from '@vben/locales';

export function useExecutionRecordColumns() {
  return [
    { field: 'startTime', title: $t('wcm.executionRecordStart'), minWidth: 180 },
    { field: 'endTime', title: $t('wcm.executionRecordEnd'), minWidth: 180 },
    {
      field: 'executionStatus',
      title: $t('wcm.executionRecordResult'),
      minWidth: 120,
      slots: { default: 'executionStatus' },
    },
  ];
}
