import { $t } from '@vben/locales';

export function getFormOptions(
  loginStatusOptions = [],
  fansMagnitudeOptions = [],
  suiteOptions = [],
  extraOptions = {},
) {
  return {
    collapsed: false,
    commonConfig: {
      // 中文标签两到四个字，140px 会把输入框推得很散，收紧到 84px
      labelWidth: 84,
    },
    schema: [
      {
        component: 'Input',
        fieldName: 'id',
        label: $t('account.search.accountId'),
        componentProps: { clearable: true },
      },
      {
        component: 'Input',
        fieldName: 'deviceIp',
        label: $t('account.search.device'),
        componentProps: {
          clearable: true,
          placeholder: $t('account.search.devicePlaceholder'),
        },
      },
      {
        component: 'Select',
        fieldName: 'loginStatus',
        label: $t('account.search.accountStatus'),
        componentProps: {
          clearable: true,
          filterable: true,
          options: loginStatusOptions.map((item) => ({
            label: item.content,
            value: item.name,
          })),
        },
      },
      {
        component: 'Input',
        fieldName: 'appAccount',
        label: $t('account.search.userAccount'),
        componentProps: { clearable: true },
      },
      {
        component: 'GroupSelect',
        fieldName: 'suiteIds',
        label: $t('account.search.accountGroup'),
        componentProps: {
          clearable: true,
          collapseTags: true,
          collapseTagsTooltip: true,
          filterable: true,
          multiple: true,
          labelField: 'suiteName',
          valueField: 'id',
          displayMode: 'doubleRow',
          options: suiteOptions,
        },
      },
      {
        component: 'Select',
        fieldName: 'fansMagnitude',
        label: $t('account.search.fansLevel'),
        componentProps: {
          clearable: true,
          filterable: true,
          options: fansMagnitudeOptions.map((item) => ({
            label: item.content,
            value: item.name,
          })),
        },
      },
    ],
    showCollapseButton: true,
    submitOnEnter: true,
    ...extraOptions,
  };
}

export function useColumns() {
  const columns = [
    { type: 'checkbox', width: 50, align: 'center' },
    {
      field: 'appName',
      minWidth: 150,
      slots: { default: 'platformName' },
      title: $t('account.modal.appName'),
    },
    {
      field: 'deviceIp',
      minWidth: 130,
      slots: { default: 'deviceIp' },
      title: $t('account.table.deviceIp'),
    },
    {
      field: 'deviceAliases',
      title: $t('account.table.deviceAlias'),
      minWidth: 120,
    },
    {
      field: 'id',
      minWidth: 120,
      slots: { default: 'id' },
      title: $t('account.table.accountId'),
      visible: false,
    },
    {
      field: 'nickName',
      title: $t('account.table.userNickname'),
      minWidth: 140,
    },
    {
      field: 'appAccount',
      minWidth: 140,
      slots: { default: 'appAccount' },
      title: $t('account.table.userAccount'),
    },
    {
      field: 'accountPasswd',
      minWidth: 120,
      slots: { default: 'accountPasswd' },
      title: $t('account.table.accountPassword'),
    },
    {
      field: 'emailAddr',
      minWidth: 160,
      slots: { default: 'emailAddr' },
      title: $t('account.table.email'),
    },
    {
      field: 'emailPasswd',
      minWidth: 100,
      showHeaderOverflow: true,
      slots: { default: 'emailPasswd' },
      title: $t('account.table.emailPassword'),
    },
    {
      field: 'safeEmailAddr',
      minWidth: 160,
      slots: { default: 'safeEmailAddr' },
      title: $t('account.table.safeEmailAddr'),
      visible: false,
    },
    {
      field: 'safeEmailPasswd',
      minWidth: 120,
      slots: { default: 'safeEmailPasswd' },
      title: $t('account.table.safeEmailPasswd'),
      visible: false,
    },
    {
      field: 'twiceCheck',
      minWidth: 100,
      title: $t('account.table.twoFactorAuth'),
    },
    {
      field: 'area',
      minWidth: 120,
      title: $t('account.table.area'),
    },
    {
      field: 'suiteName',
      minWidth: 180,
      formatter: ({ row }) => row.suiteName,
      // slots: { default: 'suiteName' },
      title: $t('account.table.accountGroup'),
    },
    {
      field: 'groupName',
      minWidth: 180,
      slots: { default: 'groupName' },
      title: $t('account.table.targetGroup'),
    },
    {
      field: 'loginStatus',
      minWidth: 120,
      slots: { default: 'loginStatus' },
      title: $t('account.table.accountStatus'),
    },
    {
      field: 'collectionSwitch',
      minWidth: 140,
      slots: { default: 'collectionSwitch' },
      title: $t('account.table.collectSwitch'),
    },
    {
      field: 'riskLevel',
      minWidth: 100,
      slots: { default: 'riskLevel' },
      title: $t('account.table.riskLevel'),
    },
    { field: 'totalFans', title: $t('account.table.totalFans'), minWidth: 120 },
    {
      field: 'totalPost',
      title: $t('account.table.totalPosts'),
      minWidth: 120,
    },
    {
      field: 'totalFollowers',
      title: $t('account.table.totalFollowers'),
      minWidth: 120,
    },
    {
      field: 'totalComments',
      title: $t('account.table.totalComments'),
      minWidth: 120,
    },
    {
      field: 'currentActiveTime',
      title: $t('account.table.todayActiveTime'),
      minWidth: 140,
    },
    {
      field: 'totalActiveTime',
      title: $t('account.table.totalActiveTime'),
      minWidth: 140,
    },
    {
      field: 'remark',
      title: $t('account.table.remark'),
      minWidth: 160,
      slots: { default: 'remark' },
    },
    { field: 'proxyIp', title: $t('account.table.proxyIp'), minWidth: 160 },
    {
      field: 'tags',
      title: $t('account.table.tags'),
      minWidth: 180,
      slots: { default: 'tags' },
    },
    {
      field: 'action',
      fixed: 'right',
      width: 360,
      minWidth: 360,
      align: 'center',
      headerAlign: 'center',
      slots: { default: 'action' },
      title: $t('account.table.operation'),
    },
  ];

  // 文本列统一左对齐（适配器默认整表居中，居中会让宽表读起来很散）；
  // 复选框列与「操作」列保持居中。
  return columns.map((column) =>
    column.type === 'checkbox' || column.field === 'action'
      ? column
      : { ...column, align: 'left', headerAlign: 'left' },
  );
}
