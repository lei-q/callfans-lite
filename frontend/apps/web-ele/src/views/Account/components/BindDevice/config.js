import { $t } from '@vben/locales';

export function getFormSchema() {
  return [
    {
      label: $t('account.bindDevice.selectDevice'),
      prop: 'deviceId',
      required: true,
    },
  ];
}

