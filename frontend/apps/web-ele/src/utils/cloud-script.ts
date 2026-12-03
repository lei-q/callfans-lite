import {
  postDeviceCloudPhoneScriptApi,
  postDeviceCloudScreenshotAlbumApi,
} from '#/api/core/cloud';

/**
 * 云机「非文件流」操作的统一入口。
 *
 * 这些操作底层走的后端接口并不完全一样（截图有专门的 /device/cloud/screenshot/album，
 * 其余 shell 命令走 /device/cloud/phone/script），但对调用方暴露的接口完全相同：
 * 一次传入所有云机 deviceIds + operation + payload，一次请求覆盖全部云机。
 *
 * 使用方：
 *  - 群控层（indexAll / MatrixScrcpyFloatLayer / 推广群控 / 网络测试群控）
 *  - 单设备 WebAdb.runByName（单台也传数组，统一接口）
 */

export const DEFAULT_GO_URL = 'https://ping0.cc/';

/**
 * 云机清理后台：杀死所有后台进程并回到桌面。
 * 云机 script 接口只能一次下发一条命令，无法像真机 clearTasks 那样
 * 先读取 taskAffinity 再逐包 force-stop，因此用 am kill-all 等价清理后台。
 */
export const CLOUD_CLEAR_TASKS_SCRIPT =
  'am kill-all; input keyevent KEYCODE_HOME';

/**
 * 解析云机接口要求的平台设备编号（mobile_device.id）。
 *
 * `deviceId` 是权威字段（VMAOS 取票据也用 `device.deviceId`）；
 * `id` 仅在部分接口行里才是设备 id，账号 / 日程 / 任务行里它是账号 id，
 * 因此只能作为兜底，不能优先于 `deviceId`，否则会把账号 id 当成设备 id 下发，
 * 表现「云机群控打到了非预期设备」。
 */
export function resolveCloudDeviceId(
  device?: null | Record<string, any>,
): string {
  if (!device) return '';
  const raw = device.deviceId ?? device.deviceID ?? device.id;
  if (raw === undefined || raw === null) return '';
  const normalized = String(raw).trim();
  return normalized;
}

/** 归一化：去下划线/空格并转大写，兼容 SetUp / SET_UP / SETUP 等写法 */
function normalizeOp(op: string): string {
  return String(op ?? '')
    .replace(/[\s_-]/g, '')
    .toUpperCase();
}

/**
 * 构建云机 shell 命令（仅用于 script 接口路由）。
 * 返回 null 表示该操作不走 script（截图等有专门接口）。
 */
export function buildCloudScript(
  op: string,
  payload: Record<string, any> | undefined,
): string | null {
  switch (normalizeOp(op)) {
    case 'CLEARTASKS': {
      return CLOUD_CLEAR_TASKS_SCRIPT;
    }
    case 'GOBACK': {
      return 'input keyevent KEYCODE_BACK';
    }
    case 'GOHOME': {
      return 'input keyevent KEYCODE_HOME';
    }
    // 归一化后 GO_URL / GoUrl 都是 GOURL，不能写成 GOUR
    case 'GOURL': {
      const url = (payload?.url as string) || DEFAULT_GO_URL;
      return `am start -a android.intent.action.VIEW -d ${url}`;
    }
    case 'LONGSCREENSHOT': {
      // 唤起系统截图 UI（KEYCODE_SYSRQ），由用户在云机画面里手动截取长图
      return 'input keyevent 120';
    }
    case 'MULTITASK': {
      return 'input keyevent KEYCODE_APP_SWITCH';
    }
    case 'RESOLUTIONRATIO': {
      const ratio =
        (payload?.ratioValue as string | undefined) ??
        (payload?.resolution as string | undefined);
      if (!ratio) return null;
      const [w, h] = ratio.split('x');
      return w && h ? `wm size ${w}x${h}` : null;
    }
    case 'RESTORERESOLUTION': {
      return 'wm size reset';
    }
    case 'SETUP': {
      return 'am start -a android.settings.SETTINGS';
    }
    case 'VOLUMEDOWN': {
      return 'input keyevent KEYCODE_VOLUME_DOWN';
    }
    case 'VOLUMEUP': {
      return 'input keyevent KEYCODE_VOLUME_UP';
    }
    default:
      return null;
  }
}

export type CloudDeviceResult = {
  deviceId?: string;
  phoneCode?: string;
  success?: boolean;
  status?: number;
  remark?: string;
  message?: string;
};

export type CloudBatchActionResult = {
  /** 接口层成功的云机数量（HTTP 层没问题） */
  successCount: number;
  /** 按设备返回的执行结果 */
  deviceResults: CloudDeviceResult[];
  /** 若接口本身调用失败（HTTP 异常），这里记录错误对象 */
  error?: unknown;
};

/**
 * 统一批量执行云机操作：按 operation 自动路由到对应后端接口。
 *
 * 路由表：
 *   SCREENSHOT_TO_ALBUM → POST /device/cloud/screenshot/album
 *   ROTATE              → 读自动旋转开关 + 写回（两次 script 调用）
 *   其余脚本类          → POST /device/cloud/phone/script（命令由 buildCloudScript 构建）
 *
 * @param cloudDeviceIds 所有目标云机的 id 数组；空数组直接返回空结果
 * @param op             操作名（原始即可，内部会归一化）
 * @param payload        操作参数（分辨率、url 等）
 * @returns              统一结果对象；接口抛错时 error 字段填充，其余字段保持空数组/0
 */
export async function batchRunCloudAction(
  cloudDeviceIds: string[],
  op: string,
  payload: Record<string, any> | undefined,
): Promise<CloudBatchActionResult> {
  if (cloudDeviceIds.length === 0) {
    return { successCount: 0, deviceResults: [] };
  }

  try {
    const normalized = normalizeOp(op);

    // 截图 → 专门接口
    if (normalized === 'SCREENSHOTTOALBUM') {
      const res = await postDeviceCloudScreenshotAlbumApi(cloudDeviceIds);
      return {
        successCount: cloudDeviceIds.length,
        deviceResults: (res?.data ?? []) as CloudDeviceResult[],
      };
    }

    // 旋转：云机没有按键通道，需要先读自动旋转开关再写回，单条脚本无法完成
    if (normalized === 'ROTATE') {
      const deviceResults = await Promise.all(
        cloudDeviceIds.map(async (deviceId) => {
          const current = await postDeviceCloudPhoneScriptApi(
            [deviceId],
            'settings get system accelerometer_rotation',
          );
          const item = current?.data?.[0];
          if (!item || item.success === false) {
            return { deviceId, remark: item?.remark, success: false };
          }
          const next = item.output?.trim() === '1' ? '0' : '1';
          const updated = await postDeviceCloudPhoneScriptApi(
            [deviceId],
            `settings put system accelerometer_rotation ${next}`,
          );
          return updated?.data?.[0] ?? { deviceId, success: false };
        }),
      );
      return { successCount: cloudDeviceIds.length, deviceResults };
    }

    // 其他脚本类 → script 接口
    const script = buildCloudScript(op, payload);
    if (!script) {
      // 这个操作没有对应的云机实现（APK 安装、物理按键等），调用方自行处理
      return { successCount: 0, deviceResults: [] };
    }
    const res = await postDeviceCloudPhoneScriptApi(cloudDeviceIds, script);
    return {
      successCount: cloudDeviceIds.length,
      deviceResults: (res?.data ?? []) as CloudDeviceResult[],
    };
  } catch (err) {
    return {
      successCount: 0,
      deviceResults: [],
      error: err,
    };
  }
}

/** 兼容旧命名：buildCloudScript 的前置判断 + batchRunCloudScript 组合，已由 batchRunCloudAction 取代 */
export function isCloudScriptOp(op: string): boolean {
  const script = buildCloudScript(op, undefined);
  return script !== null;
}
