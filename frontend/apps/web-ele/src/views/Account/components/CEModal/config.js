import { $t } from '@vben/locales';

export function getFormSchema(
  loginStatusOptions = [],
  riskOptions = [],
  isEdit = false,
) {
  return [
    {
      label: $t('account.modal.accountId'),
      prop: 'id',
      show: isEdit,
      disabled: true,
    },
    {
      label: $t('account.modal.appName'),
      prop: 'appName',
      disabled: true,
      required: true,
    },
    { label: $t('account.modal.userNickname'), prop: 'nickName' },
    {
      label: $t('account.modal.userAccount'),
      prop: 'appAccount',
      required: true,
    },
    {
      label: $t('account.modal.accountPassword'),
      prop: 'accountPasswd',
      required: true,
      type: 'password',
    },
    { label: $t('account.modal.email'), prop: 'emailAddr', required: true },
    {
      label: $t('account.modal.emailPassword'),
      prop: 'emailPasswd',
      type: 'password',
    },
    { label: $t('account.modal.safeEmailAddr'), prop: 'safeEmailAddr' },
    {
      label: $t('account.modal.safeEmailPasswd'),
      prop: 'safeEmailPasswd',
      type: 'password',
    },
    { label: $t('account.modal.twoFactorAuth'), prop: 'twiceCheck' },
    {
      label: $t('account.modal.riskLevel'),
      prop: 'riskLevel',
      required: true,
      type: 'select',
      options: riskOptions.map((item) => ({
        label: item.content,
        value: item.name,
      })),
    },
    {
      label: $t('account.modal.loginStatus'),
      prop: 'loginStatus',
      type: 'select',
      options: loginStatusOptions.map((item) => ({
        label: item.content,
        value: item.name,
      })),
    },
    { label: $t('account.modal.area'), prop: 'area' },
  ];
}
