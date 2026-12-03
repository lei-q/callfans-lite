import { $t } from '@vben/locales';

export const getRules = () => ({
  suiteName: [{ required: true, message: $t('netWorkConfig.setGrouping.pleaseEnterGroupName') }],
});
