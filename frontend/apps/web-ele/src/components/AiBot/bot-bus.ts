/**
 * 页面 → 悬浮 AI 机器人的打开通道。
 *
 * 机器人是全局悬浮球（BasicLayout 里挂载一次），业务页面没法直接拿它的 ref；
 * 这里用一个模块级回调：AiBotFloat 挂载时注册打开方法，页面调用 openAiBot(prompt)
 * 即可展开窗口并（可选）自动把 prompt 发出去，用于「AI 诊断」「AI 问数」这类入口。
 */
type OpenHandler = (prompt?: string) => void;

let handler: OpenHandler | null = null;

/** 由 AiBotFloat 在挂载时调用；返回注销函数，组件卸载时调用 */
export function registerAiBot(h: OpenHandler): () => void {
  handler = h;
  return () => {
    if (handler === h) handler = null;
  };
}

/** 打开机器人窗口；传 prompt 时自动作为一条用户消息发出去 */
export function openAiBot(prompt?: string): void {
  handler?.(prompt);
}
