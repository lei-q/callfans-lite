import { createBackendClient } from '#/api/request';

/** 运行环境检测与一键安装（Lite 本机后端 /lite/env/*）：adb、Node.js、Appium、Python 脚本环境。 */
const client = createBackendClient('/lite/env');

export interface EnvItem {
  canInstall: boolean;
  detail: string;
  guide: string;
  installed: boolean;
  key: 'adb' | 'appium' | 'node' | 'python';
  name: string;
  required: boolean;
  url: string;
  version: string;
}

export interface EnvCheck {
  items: EnvItem[];
  missingRequired: string[];
}

export interface EnvJob {
  log: string[];
  message: string;
  restartRequired?: boolean;
  state: 'done' | 'failed' | 'idle' | 'running';
}

const unwrap = (r: any) => r?.data ?? r;

export async function checkEnv(): Promise<EnvCheck> {
  return unwrap(await client.get('/check'));
}

/** source 对 python / node 生效：mirror（国内镜像）/ official（官方源）；下载过慢时可切换 */
export async function installEnv(
  key: string,
  source?: 'mirror' | 'official',
): Promise<EnvJob> {
  return unwrap(
    await client.post(
      `/install/${encodeURIComponent(key)}`,
      {},
      source ? { params: { source } } : undefined,
    ),
  );
}

export async function envInstallStatus(key: string): Promise<EnvJob> {
  return unwrap(await client.get(`/install/${encodeURIComponent(key)}`));
}
