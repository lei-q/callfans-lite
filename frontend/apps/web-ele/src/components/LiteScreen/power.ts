/** 电源操作（开机 / 重启 / 关机）：AIBOX 走社媒原有的 /device/update（节点接口）；本机 USB/局域网真机只支持用 adb 重启。 */
import { ElMessage, ElMessageBox } from 'element-plus';

import { updateDeviceApi } from '#/api';

import { toolsPost } from './tools-api';

export type PowerOp = 'POWER_ON' | 'RESTART' | 'SHUTDOWN';

const LABEL: Record<PowerOp, string> = { POWER_ON: '开机', RESTART: '重启', SHUTDOWN: '关机' };

/** 返回 true = 指令已发出（不代表设备已经开好机） */
export async function powerAction(deviceId: number | string, op: PowerOp, local: boolean, name = ''): Promise<boolean> {
  const label = LABEL[op];
  if (op !== 'POWER_ON') {
    const ok = await ElMessageBox.confirm(
      `确定要${label}${name ? `「${name}」` : '这台设备'}吗？${op === 'SHUTDOWN' ? '关机后需要再点「开机」才能使用。' : '重启期间画面会中断。'}`,
      label,
      { type: 'warning' },
    ).then(() => true).catch(() => false);
    if (!ok) return false;
  }
  try {
    if (local) {
      if (op !== 'RESTART') {
        ElMessage.warning('本机 USB / 局域网真机不支持远程开机、关机');
        return false;
      }
      const r = await toolsPost(deviceId, '/action', { op: 'reboot_adb' });
      if (r.code !== 200) { ElMessage.error(r.msg || '重启失败'); return false; }
      ElMessage.success('重启指令已发送');
      return true;
    }
    const res: any = await updateDeviceApi({ deviceIds: [String(deviceId)], operation: op } as any);
    const code = Number(res?.code ?? 200);
    if (code !== 200) { ElMessage.error(String(res?.msg || `${label}失败`)); return false; }
    ElMessage.success(`${label}指令已发送${op === 'POWER_ON' ? '，设备启动需要一点时间' : ''}`);
    return true;
  } catch (error: any) {
    ElMessage.error(error?.message || `${label}失败`);
    return false;
  }
}
