import { $t } from '@vben/locales';

export const getRules = () => ({
  phones: [{ required: true, message: $t('netWorkConfig.pleaseInputNodeIpBind') }],
});
