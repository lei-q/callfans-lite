import { $t } from '@vben/locales';

export function getRules() {
  return {
    suiteName: [
      {
        required: true,
        message: $t('account.setGrouping.pleaseEnterGroupName'),
        trigger: ['blur', 'change'],
      },
      {
        max: 50,
        message: $t('account.setGrouping.groupNameMaxLength', { max: 50 }),
        trigger: 'blur',
      },
    ],
  };
}
