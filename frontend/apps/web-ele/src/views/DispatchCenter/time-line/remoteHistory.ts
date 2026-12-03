/**
 * 时间轴撤销 / 重做（后端版）
 *
 * 撤销栈由后端维护（POST /dispatch/revokeEvent、/dispatch/redoEvent），
 * 前端只负责：调用接口 → 成功后重新拉取事件列表 → 同步选中状态。
 * 不再回放本地快照（本地回放无法恢复已被后端删除的事件）。
 */
import { ref } from 'vue';

export type HistoryKind = 'redo' | 'undo';

/**
 * 后端栈空时返回 AjaxResult.success(key)，msg 经 messageSource 本地化：
 * 能解析到文案则为本地化文本，否则回落为字面键。两种形态都要识别。
 */
const EMPTY_KEYS: Record<HistoryKind, string> = {
  undo: 'dispatch.event.revoke.empty',
  redo: 'dispatch.event.redo.empty',
};
const EMPTY_TEXTS: Record<HistoryKind, string[]> = {
  undo: [
    '没有可撤销的操作',
    '沒有可撤銷的操作',
    'Nothing to undo',
    'ไม่มีการดำเนินการที่ย้อนกลับได้',
    'Không có thao tác nào để hoàn tác',
  ],
  redo: [
    '没有可重做的操作',
    '沒有可重做的操作',
    'Nothing to redo',
    'ไม่มีการดำเนินการที่ทำซ้ำได้',
    'Không có thao tác nào để làm lại',
  ],
};

/** 接口响应（{code,msg,data}）是否表示「撤销/重做栈为空」 */
export function isHistoryEmptyResponse(kind: HistoryKind, res: unknown): boolean {
  if (!res || typeof res !== 'object') return false;
  const msg = (res as { msg?: unknown }).msg;
  if (typeof msg !== 'string' || !msg) return false;
  if (msg.includes(EMPTY_KEYS[kind])) return true;
  return EMPTY_TEXTS[kind].some((t) => msg === t || msg.includes(t));
}

export interface RemoteHistoryDeps {
  /** 调用后端撤销 / 重做接口 */
  call: (kind: HistoryKind, projectId: string) => Promise<unknown>;
  /** 成功后重新拉取事件列表并刷新视图 */
  refetch: (projectId: string) => Promise<void>;
  /** 后端栈空（无可撤销/重做）：仅提示，不重新拉取 */
  onEmpty?: (kind: HistoryKind) => void;
  onSuccess: (kind: HistoryKind) => void;
  onError: (kind: HistoryKind, error: unknown) => void;
}

/**
 * 创建撤销/重做执行器。
 * busy 期间重复触发（连点按钮 / 快捷键连按）会被忽略，避免对后端栈多次弹出。
 */
export function useRemoteHistory(deps: RemoteHistoryDeps) {
  const busy = ref(false);

  async function run(kind: HistoryKind, projectId: null | string | undefined) {
    if (!projectId || busy.value) return false;
    busy.value = true;
    let res: unknown;
    try {
      res = await deps.call(kind, projectId);
    } catch (error) {
      deps.onError(kind, error);
      busy.value = false;
      return false;
    }
    if (isHistoryEmptyResponse(kind, res)) {
      busy.value = false;
      deps.onEmpty?.(kind);
      return false;
    }
    try {
      await deps.refetch(projectId);
    } catch (error) {
      // 后端已执行，仅列表刷新失败：同样提示失败，用户可手动刷新
      deps.onError(kind, error);
      busy.value = false;
      return false;
    }
    busy.value = false;
    deps.onSuccess(kind);
    return true;
  }

  return { busy, run };
}

/** 重新拉取后，若选中事件已不存在则返回 null，否则保持 */
export function pruneSelection(
  selectedId: null | string,
  events: Array<{ eventId: string }>,
): null | string {
  if (!selectedId) return null;
  return events.some((e) => e.eventId === selectedId) ? selectedId : null;
}
