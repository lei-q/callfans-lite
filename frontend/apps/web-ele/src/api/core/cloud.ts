import { socialClient } from '#/api/request';

/**
 * 请求体：向后端申请 connection-ticket
 * 后端接口：POST /social/device/cloud/connection-ticket
 */
export interface CloudConnectionTicketRequest {
  /** 目标设备 ID 列表 */
  deviceIds: string[];
  /** 票据有效期（毫秒），默认 300000 (5 分钟)，范围 5000 ~ 300000 */
  durationMs?: number;
}

/**
 * 后端返回的 connection-ticket 响应体（socialClient 拦截 code 成功码后返回 responseData）
 * 注意：social 接口用 code=200 表示成功，不是 200000000
 */
export interface CloudConnectionTicketResponse {
  code: number;
  msg: string;
  data: {
    followerGroups: unknown[];
    main: {
      deviceId: string;
      phoneCode: string;
      ticket: {
        deviceId: string;
        expiresAt: string;
        phoneCode: string;
        roomId: string;
        signalServerUrl: string;
        token: string;
        turnServerUris: string[];
      };
    };
  };
  error?: boolean;
}

/**
 * 申请云机 WebRTC connection-ticket
 * @param deviceIds 目标设备 ID 数组（注意：即使只连一台也用数组）
 * @param durationMs 票据有效期，默认 300000
 */
export async function postDeviceCloudConnectionTicketApi(
  deviceIds: string[],
  durationMs: number = 300_000,
): Promise<CloudConnectionTicketResponse> {
  return socialClient.post<CloudConnectionTicketResponse>(
    '/device/cloud/connection-ticket',
    { deviceIds, durationMs } satisfies CloudConnectionTicketRequest,
  );
}

/**
 * 请求体：向后端申请从控截图预览凭证
 * 后端接口：POST /social/device/cloud/screenshot-token
 * 与 OpenAPI 的 /open-api/phone/screenshot-token 对应
 */
export interface CloudScreenshotTokenRequest {
  deviceIds: string[];
  /** 截图授权有效期（毫秒），官方群控示例使用 1200000 (20 分钟) */
  durationMs?: number;
}

export interface CloudScreenshotPreview {
  deviceId?: string;
  phoneCode?: string;
  previewUrl: string;
}

export interface CloudScreenshotTokenResponse {
  code: number;
  msg: string;
  data: {
    previews: CloudScreenshotPreview[];
  };
  error?: boolean;
}

/**
 * 申请云机实时截图预览地址（群控从控画面）
 * @param deviceIds 从控设备 ID 数组
 * @param durationMs 授权有效期，默认 1200000 (20 分钟)
 */
export async function postDeviceCloudScreenshotTokenApi(
  deviceIds: string[],
  durationMs: number = 1_200_000,
): Promise<CloudScreenshotTokenResponse> {
  return socialClient.post<CloudScreenshotTokenResponse>(
    '/device/cloud/screenshot-token',
    { deviceIds, durationMs } satisfies CloudScreenshotTokenRequest,
  );
}

// ──────────────────────────────────────────────────────────────────────────────
// 云机脚本执行（adb shell 等价能力）
// 后端接口：POST /social/device/cloud/phone/script
// ──────────────────────────────────────────────────────────────────────────────

/** 请求体：向云机下发 shell 脚本 */
export interface CloudPhoneScriptRequest {
  /** 目标设备 ID 列表 */
  deviceIds: string[];
  /** 要执行的 adb shell 命令字符串，如 "ls -lL /sdcard" */
  script: string;
}

/** 单台云机脚本执行结果 */
export interface CloudPhoneScriptItem {
  /** 平台的设备编号（mobile_device.id） */
  deviceId?: string;
  /** 平台云机编号（云平台那边只认这个） */
  phoneCode?: string;
  /** 平台任务编号；平台未受理时为空 */
  taskId?: string;
  /** 任务状态：0 排队中、1 待执行、2 执行中、6 执行成功、-1 执行失败、-2 执行前取消、-3 执行超时；查不到时为空 */
  status?: number;
  /** 任务状态名称 */
  statusLabel?: string;
  /** 平台的任务执行消息；无消息时为空 */
  message?: string;
  /** 脚本退出码：0 成功、126 不可执行、127 命令不存在、128+ 信号编号、137 表示被超时强杀；平台没给结果时为空 */
  exitCode?: number;
  /** 脚本输出（标准输出与标准错误合并），最多 65536 字节，超出时平台截断并加 [output truncated] 标记 */
  output?: string;
  /** 任务创建时间（RFC 3339） */
  createdAt?: string;
  /** 任务开始执行时间（RFC 3339） */
  startedAt?: string;
  /** 任务执行结束时间（RFC 3339） */
  finishedAt?: string;
  /** 是否执行成功：只有任务成功且退出码为 0 才算成功 */
  success?: boolean;
  /** 失败原因或补充说明（比如退出码 137 是被平台超时强杀） */
  remark?: string;
  /** license 状态 */
  /** license 过期时间 */
}

/** 脚本执行响应（socialClient 拦截 code 成功码后返回 responseData） */
export interface CloudPhoneScriptResponse {
  code: number;
  msg: string;
  /** 每台设备一条执行结果 */
  data: CloudPhoneScriptItem[];
  error?: boolean;
}

/**
 * 向云机下发一条 adb shell 命令（等价于真机的 /adb/shell）。
 * 接口可能同步返回执行结果，也可能返回排队中状态需要后续轮询（后端暂无查询接口时暂用同步模式）。
 * @param deviceIds 目标设备 ID 数组（即使只有一台也用数组）
 * @param script    要执行的 shell 命令
 */
export async function postDeviceCloudPhoneScriptApi(
  deviceIds: string[],
  script: string,
): Promise<CloudPhoneScriptResponse> {
  return socialClient.post<CloudPhoneScriptResponse>(
    '/device/cloud/phone/script',
    { deviceIds, script } satisfies CloudPhoneScriptRequest,
  );
}

// ──────────────────────────────────────────────────────────────────────────────
// 云机截图到系统相册
// 后端接口：POST /social/device/cloud/screenshot/album
// 与 script 接口不同：后端直接落相册文件，无需前端处理路径
// ──────────────────────────────────────────────────────────────────────────────

/** 截图到相册响应：结构同脚本执行 */
export interface CloudScreenshotAlbumResponse {
  code: number;
  msg: string;
  data?: CloudPhoneScriptItem[];
  error?: boolean;
}

/**
 * 让云机执行「截图到系统相册」。
 * 后端直接在云机上生成屏幕截图并保存到相册，等价 adb 命令 `screencap -p /sdcard/...`。
 * @param deviceIds 目标设备 ID 数组（即使只有一台也用数组）
 */
export async function postDeviceCloudScreenshotAlbumApi(
  deviceIds: string[],
): Promise<CloudScreenshotAlbumResponse> {
  return socialClient.post<CloudScreenshotAlbumResponse>(
    '/device/cloud/screenshot/album',
    { deviceIds },
  );
}

// ──────────────────────────────────────────────────────────────────────────────
// 云机文件上传
// 后端接口：POST /social/device/cloud/phone/file/upload
// ──────────────────────────────────────────────────────────────────────────────

/** 上传响应：每台设备一条结果，结构同脚本执行 */
export interface CloudPhoneFileUploadResponse {
  code: number;
  msg: string;
  data?: CloudPhoneScriptItem[];
  error?: boolean;
}

/**
 * 上传文件到云机指定路径（multipart/form-data）。
 * @param deviceIds 目标设备 ID 数组（即使只有一台也用数组）
 * @param file      本地文件
 * @param filePath  云机上的目标绝对路径，如 /sdcard/a.png
 */
export async function postDeviceCloudPhoneFileUploadApi(
  deviceIds: string[],
  file: File | Blob,
  filePath: string,
): Promise<CloudPhoneFileUploadResponse> {
  const formData = new FormData();
  for (const id of deviceIds) {
    formData.append('deviceIds', id);
  }
  formData.append('file', file);
  formData.append('filePath', filePath);
  // 拦截器对 FormData 会自动去掉 Content-Type，交给浏览器带 boundary
  return socialClient.post<CloudPhoneFileUploadResponse>(
    '/device/cloud/phone/file/upload',
    formData,
  );
}
