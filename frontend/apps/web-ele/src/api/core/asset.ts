import { mccAppClient, platformClient, socialClient } from '#/api/request';

/** 查询设备详情 GET /asset/device/detail/{deviceId} */
export async function getAssetDeviceDetailApi(deviceId: string) {
  return platformClient.get(
    `/asset/device/detail/${encodeURIComponent(deviceId)}`,
  );
}

export interface MobileDeviceCategoryItem {
  model?: string;
  category?: string;
  deiceName?: string;
  title?: string;
  deviceName?: string;
  [key: string]: any;
}

export interface MobileDeviceBrandItem {
  brand?: string;
  title?: string;
  categories?: MobileDeviceCategoryItem[];
  [key: string]: any;
}

export interface MobileDeviceModelsData {
  mobileDeviceModels?: MobileDeviceBrandItem[];
}

/** 查询 cloud 设备产品列表 GET /asset/cloud-device */
export async function getAssetCloudDeviceModelsApi() {
  return platformClient.get<MobileDeviceModelsData>('/asset/cloud-device');
}

/** 查询 aibox 设备产品列表 GET /asset/aibox-device */
export async function getAssetAiboxDeviceModelsApi() {
  return platformClient.get<MobileDeviceModelsData>('/asset/aibox-device');
}

/** 查询未来云播设备产品列表（与后台一致走 cloud-device） */
export async function getAssetFutureDeviceModelsApi() {
  return platformClient.get<MobileDeviceModelsData>('/asset/cloud-device');
}

/**
 * 查询手机品牌列表（一键新机品牌下拉）
 * GET /mcc/api/device/brand/get，返回结构与 mobileDeviceModels 一致
 */
export async function getMccDeviceBrandListApi() {
  return mccAppClient.get<MobileDeviceModelsData>('device/brand/get');
}

// 云机品牌、型号（品牌节点，models 与 brand/brandLabel 同级）
export interface SocialDeviceCloudModelItem {
  /** 型号（展示与取值一致） */
  displayName?: string;
  model?: string;
  name?: string;
  title?: string;
  [key: string]: any;
}

export interface SocialDeviceCloudModelNode {
  /** 品牌编码 */
  brand?: string;
  /** 品牌展示文案 */
  brandLabel?: string;
  /** 该品牌下的型号列表 */
  models?: Array<SocialDeviceCloudModelItem | string>;
}
export interface SocialDeviceCloudImageItem {
  /** 镜像标识（展示与取值一致） */
  tag?: string;
}

/** 云机品牌型号树 GET /device/cloud/model/list（无入参，返回全量） */
export async function getSocialDeviceCloudModelListApi() {
  return socialClient.get<SocialDeviceCloudModelNode[]>(
    '/device/cloud/model/list',
  );
}

/** 云机镜像 GET /device/cloud/image/list（无入参，返回全量） */
export async function getSocialDeviceCloudImageListApi() {
  return socialClient.get<SocialDeviceCloudImageItem[]>(
    '/device/cloud/image/list',
  );
}

export interface AssetOperatorItem {
  id?: string;
  operatorZhName?: string;
  operatorEnName?: string;
  allName?: string;
  areaCodeZone?: string;
}

/** 查询运营商列表 GET /asset/operator */
export async function getAssetOperatorListApi() {
  return platformClient.get<AssetOperatorItem[]>('/asset/operator');
}

/** 更新运营商 PUT /asset/operator/update */
export async function updateAssetOperatorApi(params: {
  operatorId?: string;
  [key: string]: any;
}) {
  return platformClient.put('/asset/operator/update', params);
}

/** 更新设备信息 POST /asset/update-device-info */
export async function updateDeviceInfoApi(params: {
  deviceIds: string[];
  operation?: 'MODIFY' | string;
  modifyDeviceInfoReq?: Record<string, any>;
  [key: string]: any;
}) {
  return platformClient.post('/asset/update-device-info', params);
}

/** 新机 POST /asset/new-device */
export interface NewDeviceParams {
  deviceId?: string;
  armId?: string;
  nodeId?: string;
  brand?: string;
  category?: string;
  phoneNumber?: string;
  imei?: string;
  serialNumber?: string;
  battery?: string;
  netOperator?: string;
  areaCodeZone?: string;
  imsi?: string;
  sn?: string;
  iccid?: string;
  chipCode?: string;
  /** 云机镜像 */
  image?: string;
}

export async function newDeviceApi(params: NewDeviceParams) {
  return platformClient.post('/asset/new-device', params);
}

/** 批量新机 POST /asset/batch/new-device */
export interface BatchNewDeviceReqItem {
  deviceId: string;
  armId?: string;
  nodeId?: string;
  chipCode?: string;
}

export interface BatchNewDeviceBrandReqItem {
  brand: string;
  category?: string;
}

export interface BatchNewDeviceOperatorReqItem {
  netOperatorId?: string;
  netOperator?: string;
}

export interface BatchNewDeviceParams {
  deviceReqs?: BatchNewDeviceReqItem[];
  onClickNewBrandReqs?: BatchNewDeviceBrandReqItem[];
  operatorReqs?: BatchNewDeviceOperatorReqItem[];
}

export interface BatchNewDeviceResultItem {
  deviceIp?: string;
  success?: boolean;
  message?: string;
  duration?: number;
}

export interface BatchNewDeviceResultData {
  totalCount?: number;
  successCount?: number;
  failedCount?: number;
  totalDuration?: number;
  results?: BatchNewDeviceResultItem[];
}

export async function batchNewDeviceApi(params: BatchNewDeviceParams) {
  return platformClient.post<BatchNewDeviceResultData>(
    '/asset/batch/new-device',
    params,
  );
}
