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
  state: 'done' | 'failed' | 'idle' | 'running';
}

const unwrap = (r: any) => r?.data ?? r;

export async function checkEnv(): Promise<EnvCheck> {
  return unwrap(await client.get('/check'));
}

export async function installEnv(key: string): Promise<EnvJob> {
  return unwrap(await client.post(`/install/${encodeURIComponent(key)}`, {}));
}

export async function envInstallStatus(key: string): Promise<EnvJob> {
  return unwrap(await client.get(`/install/${encodeURIComponent(key)}`));
}
