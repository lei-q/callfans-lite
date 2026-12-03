import { $t } from '@vben/locales';

export const scheduleTypeOptions = [
  { label: $t('fullcalendar.editModal.single'), value: 'SINGLE' },
  { label: $t('fullcalendar.editModal.everyMinute'), value: 'MINUTE' },
];

export const minuteOptions = [
  { label: $t('fullcalendar.editModal.nMinutes', { n: 5 }), value: 5 },
  { label: $t('fullcalendar.editModal.nMinutes', { n: 10 }), value: 10 },
  { label: $t('fullcalendar.editModal.nMinutes', { n: 15 }), value: 15 },
  { label: $t('fullcalendar.editModal.nMinutes', { n: 30 }), value: 30 },
  { label: $t('fullcalendar.editModal.nMinutes', { n: 60 }), value: 60 },
];
