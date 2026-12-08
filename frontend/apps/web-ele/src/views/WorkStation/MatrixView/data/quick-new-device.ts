import type { ComputedRef, Ref } from 'vue';

import type { VbenFormSchema } from '#/adapter/form';
import type { AssetOperatorItem, SocialDeviceCloudImageItem } from '#/api';

import { $t } from '@vben/locales';

/** 云机芯片编码 */
export const CLOUD_PHONE_CHIP = 'CLOUD_PHONE';
/** 基础机芯片编码 */
export const BASIC_CHIP_CODE = 'ARM_3588';
/** AIBOX 芯片编码 */
export const AIBOX_CHIP_CODE = 'AIBOX_L02';
/** 需要展示“一键新机”入口的芯片编码 */
export const QUICK_NEW_CHIP_CODES = [
  CLOUD_PHONE_CHIP,
  AIBOX_CHIP_CODE,
  'C_ARM_392000',
];

export type QuickNewProductMode = 'aibox' | 'basic' | 'cloud';

export type QuickNewListRow = {
  chipCode?: string;
  deviceId: string;
};

export type QuickNewFormValues = {
  brand?: string;
  category?: string;
  deviceIp?: string;
  iccid?: string;
  image?: string;
  imei?: string;
  imsi?: string;
  netOperator?: string;
  phoneNumber?: string;
  serialNumber?: string;
  sn?: string;
};

/** 表单未展示但提交需要的字段 */
export type QuickNewDeviceMeta = {
  areaCodeZone: string;
  armId: string;
  nodeId: string;
};

/** 品牌选项：MCC（title/brand + categories）或云机（brandLabel/brand + models） */
export type QuickNewBrandItem = {
  brand?: string;
  brandLabel?: string;
  categories?: QuickNewModelItem[];
  models?: Array<QuickNewModelItem | string>;
  title?: string;
};

/** 型号选项：MCC（deiceName/model）或云机（displayName，展示与取值一致） */
export type QuickNewModelItem = {
  deiceName?: string;
  displayName?: string;
  model?: string;
};

export interface QuickNewSchemaDeps {
  brandList: Ref<QuickNewBrandItem[]>;
  modelList: Ref<QuickNewModelItem[]>;
  operatorList: Ref<AssetOperatorItem[]>;
  imageList: Ref<SocialDeviceCloudImageItem[]>;
  productType: ComputedRef<string>;
  productMode: Ref<QuickNewProductMode>;
  onBrandChange: (value?: string) => Promise<void> | void;
  onOperatorChange: (value?: string) => Promise<void> | void;
}

export function createDefaultFormValues(): QuickNewFormValues {
  return {
    deviceIp: '',
    brand: '',
    category: '',
    netOperator: '',
    phoneNumber: '',
    serialNumber: '',
    imei: '',
    imsi: '',
    sn: '',
    iccid: '',
    image: '',
  };
}

export function createDefaultDeviceMeta(): QuickNewDeviceMeta {
  return {
    areaCodeZone: '',
    armId: '',
    nodeId: '',
  };
}

/** 云机：仅品牌、型号、镜像 */
export function buildCloudSchema(deps: QuickNewSchemaDeps): VbenFormSchema[] {
  return [
    {
      component: 'Select',
      fieldName: 'brand',
      label: $t('matrixView.quickNew.cloudBrand'),
      rules: 'required',
      componentProps: () => ({
        filterable: true,
        clearable: true,
        // 云机品牌：文案 brandLabel，取值 brand
        labelKey: 'brandLabel',
        valueKey: 'brand',
        options: deps.brandList.value,
        onChange: deps.onBrandChange,
      }),
    },
    {
      component: 'Select',
      fieldName: 'category',
      label: $t('matrixView.quickNew.cloudModel'),
      rules: 'required',
      componentProps: () => ({
        filterable: true,
        clearable: true,
        // 云机型号：文案与取值均为 displayName
        labelKey: 'displayName',
        valueKey: 'displayName',
        options: deps.modelList.value,
      }),
    },
    {
      component: 'Select',
      fieldName: 'image',
      label: $t('matrixView.quickNew.cloudImage'),
      rules: 'required',
      componentProps: () => ({
        filterable: true,
        clearable: true,
        // 云机镜像：文案与取值均为 tag
        labelKey: 'tag',
        valueKey: 'tag',
        options: deps.imageList.value,
      }),
    },
  ];
}

/** 其他设备：完整表单 */
export function buildDeviceSchema(deps: QuickNewSchemaDeps): VbenFormSchema[] {
  const isBasic = deps.productMode.value === 'basic';
  const isAibox = deps.productType.value === AIBOX_CHIP_CODE;

  const brandField: VbenFormSchema = isBasic
    ? {
        component: 'Input',
        fieldName: 'brand',
        label: $t('matrixView.quickNew.brand'),
        componentProps: { clearable: true },
      }
    : {
        component: 'Select',
        fieldName: 'brand',
        label: $t('matrixView.quickNew.brand'),
        componentProps: () => ({
          filterable: true,
          clearable: true,
          labelKey: 'title',
          valueKey: 'brand',
          options: deps.brandList.value,
          onChange: deps.onBrandChange,
        }),
      };

  const categoryField: VbenFormSchema = isBasic
    ? {
        component: 'Input',
        fieldName: 'category',
        label: $t('matrixView.quickNew.model'),
        componentProps: { clearable: true },
      }
    : {
        component: 'Select',
        fieldName: 'category',
        label: $t('matrixView.quickNew.model'),
        componentProps: () => ({
          filterable: true,
          clearable: true,
          labelKey: 'deiceName',
          valueKey: 'model',
          options: deps.modelList.value,
        }),
      };

  const operatorField: VbenFormSchema = isAibox
    ? {
        component: 'Select',
        fieldName: 'netOperator',
        label: $t('matrixView.quickNew.netOperator'),
        componentProps: () => ({
          filterable: true,
          clearable: true,
          labelKey: 'allName',
          valueKey: 'operatorEnName',
          options: deps.operatorList.value,
          onChange: deps.onOperatorChange,
        }),
      }
    : {
        component: 'Input',
        fieldName: 'netOperator',
        label: $t('matrixView.quickNew.netOperator'),
        componentProps: { clearable: true },
      };

  return [
    {
      component: 'Input',
      fieldName: 'deviceIp',
      label: $t('matrixView.quickNew.deviceIp'),
      componentProps: { disabled: true },
    },
    brandField,
    categoryField,
    operatorField,
    {
      component: 'Input',
      fieldName: 'phoneNumber',
      label: $t('matrixView.quickNew.phoneNumber'),
      rules: 'phone',
      componentProps: { clearable: true },
    },
    {
      component: 'Input',
      fieldName: 'serialNumber',
      label: $t('matrixView.quickNew.serialNumber'),
      componentProps: { clearable: true, disabled: true },
    },
    {
      component: 'Input',
      fieldName: 'imei',
      label: $t('matrixView.quickNew.imei'),
      componentProps: { clearable: true },
    },
    {
      component: 'Input',
      fieldName: 'imsi',
      label: $t('matrixView.quickNew.imsi'),
      componentProps: { clearable: true },
    },
    {
      component: 'Input',
      fieldName: 'sn',
      label: $t('matrixView.quickNew.sn'),
      componentProps: { clearable: true },
    },
    {
      component: 'Input',
      fieldName: 'iccid',
      label: $t('matrixView.quickNew.iccid'),
      componentProps: { clearable: true },
    },
  ];
}
