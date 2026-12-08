/**
 * 应用更新（桌面外壳 window.callfansDesktop 提供；浏览器里打开时没有，页面不显示更新入口）。
 * 状态由主进程推送：每天自动检测一次，也可手动检测；下载后等空闲再安装。
 */
export interface AppUpdateState {
  current: string;
  error: string;
  lastCheck: number;
  latest: string;
  notes: string;
  progress: number;
  releaseUrl: string;
  status:
    | 'available'
    | 'checking'
    | 'downloaded'
    | 'downloading'
    | 'error'
    | 'idle'
    | 'installing';
  supported: boolean;
  waitingForIdle: boolean;
}

interface UpdateBridge {
  checkUpdate: () => Promise<AppUpdateState | null>;
  downloadUpdate: () => Promise<AppUpdateState | null>;
  getUpdateState: () => Promise<AppUpdateState | null>;
  installUpdateNow: () => Promise<{ ok: boolean; reason?: string }>;
  onUpdateState: (cb: (s: AppUpdateState) => void) => () => void;
  skipUpdate: () => Promise<AppUpdateState | null>;
}

export function getUpdateBridge(): null | UpdateBridge {
  const d = (globalThis as any).callfansDesktop;
  return d && typeof d.getUpdateState === 'function'
    ? (d as UpdateBridge)
    : null;
}
