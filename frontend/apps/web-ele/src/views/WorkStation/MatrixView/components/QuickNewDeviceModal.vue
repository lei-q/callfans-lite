<script lang="ts" setup>
/**
 * 一键新机弹窗 — 对齐后台容器池 quick-new-device-modal
 * 接口：/asset/device/detail、/asset/new-device、/asset/update-device-info 等
 * 表单 schema、常量与默认值见 ../data/quick-new-device.ts
 */
import { computed, reactive, ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';
import { $t } from '@vben/locales';
import { ElMessage, ElMessageBox } from 'element-plus';

import { useVbenForm } from '#/adapter/form';
import {
  type AssetOperatorItem,
  getAssetDeviceDetailApi,
  getAssetOperatorListApi,
  getMccDeviceBrandListApi,
  getSocialDeviceCloudImageListApi,
  getSocialDeviceCloudModelListApi,
  type MobileDeviceBrandItem,
  newDeviceApi,
  type SocialDeviceCloudImageItem,
  type SocialDeviceCloudModelNode,
  updateAssetOperatorApi,
  updateDeviceInfoApi,
} from '#/api';

import {
  AIBOX_CHIP_CODE,
  BASIC_CHIP_CODE,
  buildCloudSchema,
  buildDeviceSchema,
  CLOUD_PHONE_CHIP,
  createDefaultDeviceMeta,
  createDefaultFormValues,
  QUICK_NEW_CHIP_CODES,
  type QuickNewBrandItem,
  type QuickNewFormValues,
  type QuickNewListRow,
  type QuickNewModelItem,
  type QuickNewProductMode,
} from '../data';

const emit = defineEmits<{
  (e: 'success-after'): void;
}>();

const listRow = ref<null | QuickNewListRow>(null);
const loading = ref(false);
const submitting = ref(false);
const saving = ref(false);
const chipCode = ref('');
const productMode = ref<QuickNewProductMode>('cloud');
const productType = computed(() =>
  String(chipCode.value ?? '')
    .trim()
    .toUpperCase(),
);
const isCloudPhone = computed(() => productType.value === CLOUD_PHONE_CHIP);
const showQuickNew = computed(() =>
  QUICK_NEW_CHIP_CODES.includes(productType.value),
);
const brandList = ref<QuickNewBrandItem[]>([]);
const modelList = ref<QuickNewModelItem[]>([]);
const operatorList = ref<AssetOperatorItem[]>([]);
const imageList = ref<SocialDeviceCloudImageItem[]>([]);

/** 表单未展示但提交需要的字段 */
const deviceMeta = reactive(createDefaultDeviceMeta());

const schemaDeps = {
  brandList,
  modelList,
  operatorList,
  imageList,
  productType,
  productMode,
  onBrandChange,
  onOperatorChange,
};

const formOptions = reactive({
  commonConfig: { labelWidth: 100 },
  handleSubmit: onSubmit,
  schema: [] as any[],
  showDefaultActions: false,
});

const [Form, formApi] = useVbenForm(formOptions);

/** 云机 / 基础机 / aibox 的字段结构不同，仅在结构变化时重建 schema */
let schemaKey = '';
function syncSchema() {
  const key = isCloudPhone.value
    ? 'cloud'
    : `device-${productMode.value}-${productType.value}`;
  if (key === schemaKey) return;
  schemaKey = key;
  formOptions.schema = isCloudPhone.value
    ? buildCloudSchema(schemaDeps)
    : buildDeviceSchema(schemaDeps);
}

function resetState() {
  listRow.value = null;
  chipCode.value = '';
  productMode.value = 'cloud';
  schemaKey = '';
  brandList.value = [];
  modelList.value = [];
  operatorList.value = [];
  imageList.value = [];
  Object.assign(deviceMeta, createDefaultDeviceMeta());
}

async function applyDetail(detail: Record<string, any>) {
  deviceMeta.nodeId = detail.nodeId ?? '';
  deviceMeta.armId = detail.armId ?? '';
  await formApi.setValues({
    deviceIp: detail.deviceIp ?? '',
    brand: detail.brand ?? '',
    // 云机型号与品牌联动，不回填设备旧型号，避免出现与品牌不匹配的默认值
    category: isCloudPhone.value ? '' : (detail.category ?? ''),
    phoneNumber: detail.phoneNumber ?? '',
    serialNumber: detail.serialNumber ?? '',
    imei: detail.imei ?? '',
    imsi: detail.imsi ?? '',
    sn: detail.sn ?? '',
    iccid: detail.iccid ?? '',
    netOperator: detail.netOperator ?? '',
    image: detail.image ?? '',
  });
}

/** 云机 models 元素兼容字符串与对象，统一成 displayName 展示与取值 */
function toCloudModelOptions(
  models?: QuickNewBrandItem['models'],
): QuickNewModelItem[] {
  return (models ?? [])
    .map((model) => {
      const name =
        typeof model === 'string'
          ? model
          : (model.displayName ??
            model.model ??
            model.name ??
            model.title ??
            '');
      return { displayName: name };
    })
    .filter((model) => model.displayName);
}

/**
 * 按品牌刷新型号列表。
 * @param autoSelect 当前型号不在列表中时是否自动选中第一个型号（云机不自动选中，避免凭空出现默认型号）
 */
async function updateModelList(autoSelect = true, brand?: string) {
  const values = await formApi.getValues<QuickNewFormValues>();
  const item = brandList.value.find((b) => b.brand === (brand ?? values.brand));
  // 云机型号取自品牌节点的 models（与 brand/brandLabel 同级），其他设备取自 MCC 的 categories
  modelList.value =
    (isCloudPhone.value
      ? toCloudModelOptions(item?.models)
      : item?.categories) ?? [];
  if (!autoSelect || modelList.value.length === 0) return;
  if (!modelList.value.some((c) => c.model === values.category)) {
    const first = modelList.value[0];
    await formApi.setFieldValue(
      'category',
      first?.displayName ?? first?.model ?? '',
    );
  }
}

async function onBrandChange(value?: string) {
  if (productMode.value === 'basic') return;
  await formApi.setFieldValue('category', '');
  await updateModelList(!isCloudPhone.value, value);
}

function hasValue(value: any): boolean {
  return value !== null && value !== undefined;
}

async function applyGeneratedInfo(data: Record<string, any>) {
  const patch: QuickNewFormValues = {};
  if (hasValue(data.phoneNum)) patch.phoneNumber = data.phoneNum;
  if (hasValue(data.serialNumber)) patch.serialNumber = data.serialNumber;
  if (hasValue(data.imei)) patch.imei = data.imei;
  if (hasValue(data.imsi)) patch.imsi = data.imsi;
  if (hasValue(data.sn)) patch.sn = data.sn;
  if (hasValue(data.iccid)) patch.iccid = data.iccid;
  if (hasValue(data.areaCodeZone)) deviceMeta.areaCodeZone = data.areaCodeZone;
  await formApi.setValues(patch);
}

async function onOperatorChange(value?: string) {
  const values = await formApi.getValues<QuickNewFormValues>();
  const netOperator = value ?? values.netOperator;
  const selected = operatorList.value.find(
    (o) => o.operatorEnName === netOperator,
  );
  if (!selected?.id) return;
  deviceMeta.areaCodeZone = selected.areaCodeZone ?? '';
  try {
    const res: any = await updateAssetOperatorApi({ operatorId: selected.id });
    if (res?.code === 100000 && res.data) {
      await applyGeneratedInfo(res.data);
    }
  } catch (error) {
    console.error('[MatrixView] 根据运营商回填设备信息失败:', error);
  }
}

async function loadCloudPhoneOptions() {
  const [modelRes, imageRes]: any[] = await Promise.all([
    getSocialDeviceCloudModelListApi(),
    getSocialDeviceCloudImageListApi(),
  ]);
  brandList.value =
    modelRes?.code === 200 && Array.isArray(modelRes.data)
      ? modelRes.data.filter((node: SocialDeviceCloudModelNode) => node.brand)
      : [];
  imageList.value =
    imageRes?.code === 200 && Array.isArray(imageRes.data) ? imageRes.data : [];
  if (brandList.value.length === 0) modelList.value = [];
}

async function loadBrandModels(chip: string) {
  const normalized = String(chip ?? '')
    .trim()
    .toUpperCase();
  if (normalized === BASIC_CHIP_CODE) {
    productMode.value = 'basic';
    brandList.value = [];
    modelList.value = [];
    return;
  }
  if (normalized === CLOUD_PHONE_CHIP) {
    productMode.value = 'cloud';
    await loadCloudPhoneOptions();
    return;
  }
  productMode.value = normalized === AIBOX_CHIP_CODE ? 'aibox' : 'cloud';
  // 品牌统一走 MCC 手机品牌接口（含品牌 + 型号集合），成功码为 200
  const res: any = await getMccDeviceBrandListApi();
  if (res?.code !== 200) {
    brandList.value = [];
    modelList.value = [];
    return;
  }
  brandList.value = (res.data?.mobileDeviceModels ?? []).filter(
    (b: MobileDeviceBrandItem) => b.brand,
  );
}

async function loadDeviceData(row: QuickNewListRow) {
  loading.value = true;
  try {
    const [detailRes, operatorRes]: any[] = await Promise.all([
      getAssetDeviceDetailApi(row.deviceId),
      getAssetOperatorListApi(),
    ]);
    if (operatorRes?.code === 100000 && Array.isArray(operatorRes.data)) {
      operatorList.value = operatorRes.data.filter(
        (o: AssetOperatorItem) => o.id,
      );
    } else {
      operatorList.value = [];
    }
    if (detailRes?.code === 100000) {
      const detail = detailRes.data ?? {};
      const chip = row.chipCode || detail.chipCode || '';
      if (chip) {
        chipCode.value = chip;
        await loadBrandModels(chip);
      }
      // 机型解析后可能切换表单结构（基础机 / aibox）
      syncSchema();
      await applyDetail(detail);
      if (productMode.value !== 'basic') {
        await updateModelList(!isCloudPhone.value);
      }
    }
  } catch (error) {
    console.error('[MatrixView] 一键新机加载失败:', error);
  } finally {
    loading.value = false;
  }
}

const [Modal, modalApi] = useVbenModal({
  title: $t('matrixView.quickNew.title'),
  class: 'w-[560px]',
  closeOnClickModal: false,
  confirmText: $t('common.save'),
  cancelText: $t('common.cancel'),
  onCancel() {
    modalApi.close();
  },
  onConfirm: async () => {
    await formApi.validateAndSubmitForm();
  },
  onOpenChange: async (isOpen: boolean) => {
    if (isOpen) {
      const data = modalApi.getData<{ row?: QuickNewListRow }>();
      resetState();
      const row = data?.row;
      if (row?.chipCode) chipCode.value = row.chipCode;
      syncSchema();
      await formApi.setValues(createDefaultFormValues());
      if (row?.deviceId) {
        listRow.value = row;
        await loadDeviceData(row);
      }
    } else {
      resetState();
    }
  },
});

async function onQuickNew() {
  if (!listRow.value?.deviceId || submitting.value) return;
  try {
    await ElMessageBox.confirm(
      $t('matrixView.quickNew.confirmBody'),
      $t('matrixView.quickNew.confirmTitle'),
      {
        type: 'warning',
        confirmButtonText: $t('common.confirm'),
        cancelButtonText: $t('common.cancel'),
      },
    );
  } catch {
    return;
  }

  const values = await formApi.getValues<QuickNewFormValues>();
  submitting.value = true;
  modalApi.lock();
  try {
    const res: any = await newDeviceApi(
      isCloudPhone.value
        ? {
            deviceId: listRow.value.deviceId,
            brand: values.brand,
            category: values.category,
            image: values.image,
          }
        : {
            deviceId: listRow.value.deviceId,
            armId: deviceMeta.armId,
            nodeId: deviceMeta.nodeId,
            brand: values.brand,
            category: values.category,
            phoneNumber: values.phoneNumber,
            imei: values.imei,
            serialNumber: values.serialNumber,
            netOperator: values.netOperator,
            areaCodeZone: deviceMeta.areaCodeZone,
            imsi: values.imsi,
            sn: values.sn,
            iccid: values.iccid,
            chipCode: chipCode.value,
          },
    );
    if (res?.code === 100000) {
      ElMessage.success(res.msg || $t('matrixView.quickNew.createSuccess'));
      modalApi.close();
      emit('success-after');
    }
  } catch (error) {
    console.error('[MatrixView] 一键新机提交失败:', error);
  } finally {
    submitting.value = false;
    modalApi.unlock();
  }
}

async function onSubmit(values: QuickNewFormValues) {
  if (!listRow.value?.deviceId || saving.value || loading.value) return;
  saving.value = true;
  modalApi.lock();
  try {
    const res: any = await updateDeviceInfoApi({
      deviceIds: [listRow.value.deviceId],
      operation: 'MODIFY',
      modifyDeviceInfoReq: isCloudPhone.value
        ? {
            brand: values.brand,
            category: values.category,
            image: values.image,
          }
        : {
            brand: values.brand,
            category: values.category,
            phoneNumber: values.phoneNumber,
            imei: values.imei,
            serialNumber: values.serialNumber,
            netOperator: values.netOperator,
            imsi: values.imsi,
            sn: values.sn,
            iccid: values.iccid,
            areaCodeZone: deviceMeta.areaCodeZone,
          },
    });
    if (res?.code === 100000) {
      ElMessage.success(res.msg || $t('matrixView.common.saveSuccess'));
      modalApi.close();
      emit('success-after');
    }
  } catch (error) {
    console.error('[MatrixView] 保存设备信息失败:', error);
    ElMessage.error($t('matrixView.quickNew.saveFailed'));
  } finally {
    saving.value = false;
    modalApi.unlock();
  }
}
</script>

<template>
  <Modal :confirm-loading="saving">
    <div v-loading="loading" class="quick-new-device-body">
      <Form />
    </div>
    <template #prepend-footer>
      <el-button
        v-if="showQuickNew"
        type="primary"
        plain
        :loading="submitting"
        :disabled="loading"
        @click="onQuickNew"
      >
        {{ $t('matrixView.quickNew.title') }}
      </el-button>
    </template>
  </Modal>
</template>

<style scoped>
.quick-new-device-body {
  min-height: 200px;
}

.quick-new-device-body :deep(.el-form-item) {
  margin-bottom: 10px;
}
</style>
