/**
 * 前端最近报错/接口失败/控制台错误环形缓冲（最多 20 条），提交异常给 CallFans AI 时自动附带，
 * 便于 AI 直接看到前端报错，无需让用户复制控制台。所有内容写入前脱敏并限长。
 */
const MAX_LOGS = 20;
const MAX_ENTRY = 300;

const logs: string[] = [];
let installed = false;

export function redactLogText(input: string): string {
  let s = String(input ?? '')
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/g, ' ')
    .replace(/(Bearer\s+)[A-Za-z0-9._-]{8,}/gi, '$1***')
    .replace(/(:\/\/[^:/@\s]+):[^@/\s]+@/gi, '$1:***@')
    .replace(
      /((?:password|passwd|pwd|token|api[_-]?key|access[_-]?key|secret|authorization|cookie|username)\s*["']?\s*[=:]\s*["']?)[^\s"',;}]+/gi,
      '$1***',
    );
  if (s.length > MAX_ENTRY) s = `${s.slice(0, MAX_ENTRY)}…`;
  return s;
}

export function recordClientLog(kind: string, text: string): void {
  const content = redactLogText(text).trim();
  if (!content) return;
  let time = '';
  try {
    time = new Date().toLocaleTimeString('zh-CN', { hour12: false });
  } catch {
    time = '';
  }
  logs.push(`[${time}] [${kind}] ${content}`);
  while (logs.length > MAX_LOGS) logs.shift();
}

export function recentClientLogs(): string[] {
  return [...logs];
}

function stringifyArg(arg: any): string {
  if (typeof arg === 'string') return arg;
  if (arg instanceof Error) return `${arg.name}: ${arg.message}`;
  try {
    return JSON.stringify(arg);
  } catch {
    return String(arg);
  }
}

export function installClientLogCapture(): void {
  if (installed || typeof window === 'undefined') return;
  installed = true;
  const originalError = console.error.bind(console);
  console.error = (...args: any[]) => {
    try {
      recordClientLog('console', args.map(stringifyArg).join(' '));
    } catch {
      // 忽略日志收集异常，不影响正常控制台输出
    }
    originalError(...args);
  };
  window.addEventListener('error', (event) => {
    recordClientLog(
      'error',
      `${event.message || '脚本错误'} ${event.filename || ''}:${event.lineno || 0}`,
    );
  });
  window.addEventListener('unhandledrejection', (event) => {
    const reason = (event as PromiseRejectionEvent).reason;
    recordClientLog(
      'rejection',
      reason instanceof Error ? `${reason.name}: ${reason.message}` : stringifyArg(reason),
    );
  });
}

installClientLogCapture();
