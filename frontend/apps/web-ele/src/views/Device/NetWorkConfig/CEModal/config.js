import { $t } from '@vben/locales';

import dayjs from 'dayjs';

import { isIpOrDomain } from '#/utils/network-host';

export const getRules = () => ({
  ip: [
    { required: true, message: $t('netWorkConfig.pleaseInputIp') },
    {
      validator: (_rule, value, callback) => {
        if (!value || isIpOrDomain(value)) {
          callback();
          return;
        }
        callback(new Error($t('netWorkConfig.ipFormatError')));
      },
      trigger: 'blur',
    },
  ],
  area: [{ required: true, message: $t('netWorkConfig.pleaseInputArea') }],
  agreement: [
    { required: true, message: $t('netWorkConfig.pleaseSelectProtocol') },
  ],
  expirationTime: [
    { required: true, message: $t('netWorkConfig.pleaseSelectExpirationTime') },
  ],
  networkLink: [
    { required: true, message: $t('netWorkConfig.pleaseInputLink') },
  ],
});

export const disabledDate = (currentDate) => {
  if (!currentDate) return false;
  return dayjs(currentDate).endOf('day').isBefore(dayjs());
};
