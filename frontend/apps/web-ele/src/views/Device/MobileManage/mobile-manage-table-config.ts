import type { VbenFormProps } from '#/adapter/form';
import { $t } from '@vben/locales';

export type DictOption = {
  content: string;
  name: string;
};

export type SuiteOption = {
  id?: number;
  suiteDesc?: string;
  suiteName?: string;
  [key: string]: any;
};

export type DeviceRow = {
  deviceAliases?: string;
  deviceCategory?: string;
  deviceId: number;
  deviceIdx?: string;
  deviceIp?: string;
  deviceStatusName?: string;
  isLock?: boolean;
  phoneUsers?: Array<{ nickName: string }>;
  suiteName?: string[];
  systemVersion?: string;
  shared?: boolean;
  sharedSourceNode?: string;
  sharedConnectionType?: string;
  sharedLastHeartbeat?: number | string;
};

export const getFormOptions = (
  statusOptions: DictOption[] = [],
  brandOptions: DictOption[] = [],
  suiteOptions: SuiteOption[] = [],
  sharedSourceOptions: Array<{ nodeId: string; nodeName: string }> = [],
): VbenFormProps => ({
  collapsed: false,
  schema: [
    {
      component: 'Select',
      fieldName: 'sharedSourceNode',
      label: $t('mobileManage.sharedSourceNode'),
      componentProps: {
        clearable: true,
        filterable: true,
        options: sharedSourceOptions.map((item) => ({
          label: item.nodeName,
          value: item.nodeId,
        })),
        placeholder: $t('mobileManage.sharedSourcePlaceholder'),
      },
    },
    {
      component: 'Select',
      fieldName: 'deviceStatuses',
      label: $t('mobileManage.status'),
      componentProps: {
        clearable: true,
        filterable: true,
        multiple: true,
        options: statusOptions.map((item) => ({
          label: item.content,
          value: item.name,
        })),
        placeholder: $t('mobileManage.statusPlaceholder'),
        reserveKeyword: false,
      },
    },
    {
      component: 'Input',
      fieldName: 'deviceIdx',
      label: $t('mobileManage.device'),
      componentProps: {
        clearable: true,
        placeholder: $t('mobileManage.placeholderDevice'),
      },
    },
    {
      component: 'GroupSelect',
      fieldName: 'suiteId',
      label: $t('mobileManage.suite'),
      componentProps: {
        clearable: true,
        filterable: true,
        labelField: 'suiteName',
        valueField: 'id',
        displayMode: 'doubleRow',
        options: suiteOptions,
        placeholder: $t('mobileManage.suitePlaceholder'),
      },
    },
    {
      component: 'Select',
      fieldName: 'deviceCategories',
      label: $t('mobileManage.brand'),
      componentProps: {
        clearable: true,
        filterable: true,
        options: brandOptions.map((item) => ({
          label: item.content,
          value: item.name,
        })),
        placeholder: $t('mobileManage.brandPlaceholder'),
      },
    },
    {
      component: 'Input',
      fieldName: 'phoneUser',
      label: $t('mobileManage.phoneUser'),
      componentProps: {
        clearable: true,
        placeholder: $t('mobileManage.phoneUserPlaceholder'),
      },
    },
  ],
  showCollapseButton: true,
  submitOnChange: false,
  submitOnEnter: true,
});

export function useColumns() {
  return [
    { type: 'checkbox', width: 50, align: 'center' },
    // { field: 'deviceIdx', title: $t('mobileManage.deviceNumber'), minWidth: 140 },
    {
      field: 'phoneUsers',
      title: $t('mobileManage.phoneUsers'),
      minWidth: 160,
      formatter: ({ cellValue }: { cellValue: DeviceRow['phoneUsers'] }) =>
        Array.isArray(cellValue) && cellValue.length
          ? cellValue
              .map((item) => item?.nickName)
              .filter(Boolean)
              .join('、')
          : $t('mobileManage.empty'),
    },
    { field: 'deviceIp', title: $t('mobileManage.deviceIp'), minWidth: 140 },
    {
      field: 'deviceAliases',
      title: $t('mobileManage.deviceAliases'),
      minWidth: 140,
    },
    {
      field: 'sharedSourceNode',
      title: $t('mobileManage.sharedSourceNode'),
      minWidth: 160,
      formatter: ({ cellValue, row }: { cellValue: string; row: DeviceRow }) =>
        row?.shared && cellValue
          ? `${$t('mobileManage.sharedTag')} · ${cellValue}`
          : $t('mobileManage.empty'),
    },
    {
      field: 'sharedConnectionType',
      title: $t('mobileManage.sharedConnectionType'),
      minWidth: 100,
      formatter: ({ cellValue, row }: { cellValue: string; row: DeviceRow }) =>
        row?.shared && cellValue
          ? cellValue.toUpperCase()
          : $t('mobileManage.empty'),
    },
    {
      field: 'sharedLastHeartbeat',
      title: $t('mobileManage.sharedLastHeartbeat'),
      minWidth: 160,
      formatter: ({ cellValue, row }: { cellValue: number | string; row: DeviceRow }) => {
        if (!row?.shared || !cellValue) return $t('mobileManage.empty');
        const d = new Date(Number(cellValue));
        return Number.isNaN(d.getTime()) ? $t('mobileManage.empty') : d.toLocaleString();
      },
    },
    {
      field: 'deviceCategory',
      title: $t('mobileManage.deviceCategory'),
      minWidth: 160,
    },
    {
      field: 'deviceStatusName',
      title: $t('mobileManage.deviceStatusName'),
      minWidth: 120,
    },
    {
      field: 'systemVersion',
      title: $t('mobileManage.systemVersion'),
      minWidth: 120,
    },
    {
      field: 'suiteName',
      title: $t('mobileManage.suiteName'),
      minWidth: 220,
      formatter: ({ cellValue }: { cellValue: DeviceRow['suiteName'] }) =>
        Array.isArray(cellValue) && cellValue.length
          ? cellValue.join('、')
          : $t('mobileManage.empty'),
    },
  ];
}
