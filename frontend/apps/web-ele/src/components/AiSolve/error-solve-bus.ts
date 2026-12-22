/**
 * 全局请求异常 → 「交给 CallFans AI 解决」的通道。
 * request.ts 捕获接口异常后推给 ErrorSolveNotifier 显示可操作的通知；
 * 没有挂载通知组件（或登录页等非业务页面）时回退到原来的 ElMessage.error。
 */
export interface ErrorSolveContext {
  message: string;
  pagePath?: string;
  pageTitle?: string;
  method?: string;
  apiPath?: string;
  httpStatus?: number;
  bizCode?: string;
  requestId?: string;
  params?: Record<string, any>;
  time?: string;
  /** 最近的前端控制台报错 / 接口失败（已脱敏，最多 20 条） */
  clientLogs?: string[];
}

type Handler = (ctx: ErrorSolveContext) => void;

let handler: Handler | null = null;
let opener: Handler | null = null;

export function registerErrorSolve(h: Handler): () => void {
  handler = h;
  return () => {
    if (handler === h) handler = null;
  };
}

/** 注册「直接打开 AI 处理面板」的入口（投屏异常等页面内的 AI 恢复按钮使用） */
export function registerErrorSolveDirect(o: Handler): () => void {
  opener = o;
  return () => {
    if (opener === o) opener = null;
  };
}

export function hasErrorSolveHandler(): boolean {
  return !!handler;
}

export function emitErrorSolve(ctx: ErrorSolveContext): void {
  handler?.(ctx);
}

/** 直接打开 AI 异常处理面板；未注册时退回普通错误通知 */
export function openErrorSolve(ctx: ErrorSolveContext): boolean {
  const target = opener || handler;
  if (!target) return false;
  target(ctx);
  return true;
}
