import { $t } from '@vben/locales';

export const getFormOptions = (agreements = [], statusOptions = []) => ({
  collapsed: false,
  schema: [
    {
      component: 'Input',
      fieldName: 'ip',
      label: $t('netWorkConfig.ip'),
      componentProps: {
        clearable: true,
        placeholder: $t('netWorkConfig.pleaseInputIp'),
      },
    },
    {
      component: 'Input',
      fieldName: 'area',
      label: $t('netWorkConfig.area'),
      componentProps: {
        clearable: true,
        placeholder: `${$t('common.pleaseInput')}${$t('netWorkConfig.area')}`,
      },
    },
    {
      component: 'Input',
      fieldName: 'phoneIp',
      label: $t('netWorkConfig.node'),
      componentProps: {
        clearable: true,
        placeholder: `${$t('common.pleaseInput')}${$t('netWorkConfig.node')}`,
      },
    },
    {
      component: 'Select',
      fieldName: 'agreement',
      label: $t('netWorkConfig.protocol'),
      componentProps: {
        clearable: true,
        filterable: true,
        options: agreements.map((item) => ({
          label: item.content,
          value: item.name,
        })),
        placeholder: `${$t('common.pleaseSelect')}${$t('netWorkConfig.protocol')}`,
      },
    },
    {
      component: 'Select',
      fieldName: 'networkStatus',
      label: $t('netWorkConfig.status'),
      componentProps: {
        clearable: true,
        filterable: true,
        options: statusOptions.map((item) => ({
          label: item.content,
          value: item.name,
        })),
        placeholder: `${$t('common.pleaseSelect')}${$t('netWorkConfig.status')}`,
      },
    },
    {
      component: 'Switch',
      fieldName: 'isNearExpire',
      label: $t('netWorkConfig.renewalStatus'),
      componentProps: {
        activeText: $t('netWorkConfig.pendingRenewal'),
      },
    },
  ],
  showCollapseButton: true,
  submitOnChange: false,
  submitOnEnter: true,
});

export const useColumns = () => [
  { type: 'checkbox', width: 50, align: 'center' },
  {
    field: 'ip',
    title: $t('netWorkConfig.ip'),
    minWidth: 140,
    align: 'center',
    showOverflow: 'tooltip',
  },
  {
    field: 'area',
    title: $t('netWorkConfig.area'),
    minWidth: 120,
    align: 'center',
  },
  {
    field: 'phoneIp',
    title: $t('netWorkConfig.node'),
    minWidth: 160,
    align: 'center',
    slots: { default: 'phoneIp' },
  },
  {
    field: 'remark',
    title: $t('netWorkConfig.remark'),
    minWidth: 180,
    align: 'center',
    slots: { default: 'remark' },
  },
  {
    field: 'agreement',
    title: $t('netWorkConfig.protocol'),
    minWidth: 120,
    align: 'center',
  },
  {
    field: 'networkStatus',
    title: $t('netWorkConfig.status'),
    minWidth: 120,
    align: 'center',
    slots: { default: 'networkStatus' },
  },
  {
    field: 'expirationTime',
    title: $t('netWorkConfig.expirationTime'),
    minWidth: 170,
    align: 'center',
    showOverflow: 'tooltip',
    slots: { default: 'expirationTime' },
  },
  {
    field: 'networkLink',
    title: $t('netWorkConfig.link'),
    minWidth: 260,
    align: 'center',
    slots: { default: 'networkLink' },
  },
  {
    field: 'proxyLinkPort',
    title: $t('netWorkConfig.port'),
    minWidth: 120,
    align: 'center',
    formatter: ({ row }) =>
      row.proxyLinkPort || row.port || row.proxyPort || '',
  },
  {
    field: 'username',
    title: $t('netWorkConfig.username'),
    minWidth: 120,
    align: 'center',
    formatter: ({ row }) => row.username || row.proxyUser || row.userName || '',
  },
  {
    field: 'password',
    title: $t('netWorkConfig.password'),
    minWidth: 140,
    align: 'center',
    formatter: ({ row }) =>
      row.password || row.proxyPassword || row.passWord || '',
  },
  {
    field: 'suiteName',
    title: $t('netWorkConfig.proxyGroup'),
    minWidth: 140,
    align: 'center',
    formatter: ({ row }) =>
      row.suiteName || row.suiteNames || row.groupName || '',
  },
  {
    field: 'appAccounts',
    title: $t('netWorkConfig.associatedAccounts'),
    minWidth: 180,
    align: 'center',
    formatter: ({ row }) => row.appAccounts || '-',
  },
  {
    field: 'riskTips',
    title: $t('netWorkConfig.riskAlert'),
    minWidth: 140,
    align: 'center',
    formatter: ({ row }) =>
      row.riskTips || row.riskLevelName || row.riskLevel || '-',
  },
  {
    field: 'action',
    title: $t('common.operation'),
    fixed: 'right',
    width: 260,
    minWidth: 260,
    slots: { default: 'action' },
    align: 'center',
  },
];
