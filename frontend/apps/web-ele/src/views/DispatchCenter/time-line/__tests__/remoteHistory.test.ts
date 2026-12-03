import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

import { describe, expect, it, vi } from 'vitest';

import {
  isHistoryEmptyResponse,
  pruneSelection,
  useRemoteHistory,
} from '../remoteHistory';
import { isEditableTarget, resolveUndoRedoShortcut } from '../shortcuts';

function setup(overrides: Record<string, any> = {}) {
  const deps = {
    call: vi.fn().mockResolvedValue({}),
    refetch: vi.fn().mockResolvedValue(undefined),
    onSuccess: vi.fn(),
    onError: vi.fn(),
    onEmpty: vi.fn(),
    ...overrides,
  } as any;
  return { deps, h: useRemoteHistory(deps) };
}

describe('useRemoteHistory（后端撤销/重做）', () => {
  it('撤销成功后调用 revoke 并重新拉取事件列表', async () => {
    const { deps, h } = setup();
    expect(await h.run('undo', 'p1')).toBe(true);
    expect(deps.call).toHaveBeenCalledWith('undo', 'p1');
    expect(deps.refetch).toHaveBeenCalledWith('p1');
    expect(deps.onSuccess).toHaveBeenCalledWith('undo');
    expect(deps.onError).not.toHaveBeenCalled();
    // 调用顺序：call 先于 refetch
    expect(deps.call.mock.invocationCallOrder[0]).toBeLessThan(
      deps.refetch.mock.invocationCallOrder[0]!,
    );
  });

  it('重做走 redo', async () => {
    const { deps, h } = setup();
    await h.run('redo', 'p1');
    expect(deps.call).toHaveBeenCalledWith('redo', 'p1');
    expect(deps.onSuccess).toHaveBeenCalledWith('redo');
  });

  it('后端失败：提示错误且不重新拉取', async () => {
    const err = new Error('boom');
    const { deps, h } = setup({ call: vi.fn().mockRejectedValue(err) });
    expect(await h.run('undo', 'p1')).toBe(false);
    expect(deps.onError).toHaveBeenCalledWith('undo', err);
    expect(deps.refetch).not.toHaveBeenCalled();
    expect(deps.onSuccess).not.toHaveBeenCalled();
    expect(h.busy.value).toBe(false);
  });

  it('重新拉取失败也提示错误并释放 busy', async () => {
    const { deps, h } = setup({
      refetch: vi.fn().mockRejectedValue(new Error('net')),
    });
    expect(await h.run('undo', 'p1')).toBe(false);
    expect(deps.onError).toHaveBeenCalledTimes(1);
    expect(h.busy.value).toBe(false);
  });

  it('防重复点击：进行中的再次触发被忽略，完成后可再次执行', async () => {
    let resolveCall!: () => void;
    const { deps, h } = setup({
      call: vi.fn(
        () => new Promise<void>((r) => (resolveCall = r)),
      ),
    });
    const p1 = h.run('undo', 'p1');
    expect(h.busy.value).toBe(true);
    expect(await h.run('undo', 'p1')).toBe(false);
    expect(await h.run('redo', 'p1')).toBe(false);
    expect(deps.call).toHaveBeenCalledTimes(1);
    resolveCall();
    await p1;
    expect(h.busy.value).toBe(false);
    deps.call.mockResolvedValue({});
    await h.run('redo', 'p1');
    expect(deps.call).toHaveBeenCalledTimes(2);
  });

  it('无项目时不调用接口', async () => {
    const { deps, h } = setup();
    expect(await h.run('undo', null)).toBe(false);
    expect(deps.call).not.toHaveBeenCalled();
  });

  it('清空时间轴后仍可撤销（不依赖本地历史栈）', async () => {
    const { deps, h } = setup();
    // 模拟：清空成功后事件列表为空，直接撤销 → 后端恢复 → 重新拉取
    expect(await h.run('undo', 'p1')).toBe(true);
    expect(deps.refetch).toHaveBeenCalled();
  });
});

describe('pruneSelection', () => {
  it('选中事件仍存在则保留，不存在则清空', () => {
    const evs = [{ eventId: 'a' }, { eventId: 'b' }];
    expect(pruneSelection('a', evs)).toBe('a');
    expect(pruneSelection('x', evs)).toBeNull();
    expect(pruneSelection(null, evs)).toBeNull();
  });
});

describe('快捷键映射', () => {
  const k = (key: string, o: Record<string, boolean> = {}) =>
    ({ key, ctrlKey: false, metaKey: false, shiftKey: false, ...o }) as any;
  it('Shift+Z 浏览器上报大写 Z 也识别为重做', () => {
    expect(resolveUndoRedoShortcut(k('Z', { ctrlKey: true, shiftKey: true }))).toBe('redo');
    expect(resolveUndoRedoShortcut(k('Z', { metaKey: true, shiftKey: true }))).toBe('redo');
  });
  it('Ctrl/Cmd+Z 撤销，无修饰键不触发', () => {
    expect(resolveUndoRedoShortcut(k('z', { ctrlKey: true }))).toBe('undo');
    expect(resolveUndoRedoShortcut(k('z'))).toBeNull();
  });
  it('输入控件内不触发时间轴撤销', () => {
    expect(isEditableTarget({ tagName: 'INPUT' })).toBe(true);
    expect(isEditableTarget({ tagName: 'textarea' })).toBe(true);
    expect(isEditableTarget({ tagName: 'DIV', isContentEditable: true })).toBe(true);
    expect(isEditableTarget({ tagName: 'DIV' })).toBe(false);
    expect(isEditableTarget(null)).toBe(false);
  });
});

describe('页面接线（源码检查）', () => {
  const src = readFileSync(resolve(__dirname, '../index.vue'), 'utf8');
  it('撤销/重做走后端接口，不再调用本地 undo/redo', () => {
    expect(src).toContain('revokeEventApi');
    expect(src).toContain('redoEventApi');
    expect(src).not.toMatch(/timelineRef\.value\?\.(undo|redo)\(/);
  });
  it('清空成功后不再重置历史栈', () => {
    expect(src).not.toMatch(/resetHistory\?\.\(\)/);
  });
});

describe('isHistoryEmptyResponse（栈空识别）', () => {
  const mk = (msg: unknown) => ({ code: 200, msg });
  it('字面键（撤销/重做各自对应）', () => {
    expect(isHistoryEmptyResponse('undo', mk('dispatch.event.revoke.empty'))).toBe(true);
    expect(isHistoryEmptyResponse('redo', mk('dispatch.event.redo.empty'))).toBe(true);
  });
  it('后端本地化文案（五种语言）', () => {
    expect(isHistoryEmptyResponse('undo', mk('没有可撤销的操作'))).toBe(true);
    expect(isHistoryEmptyResponse('undo', mk('Nothing to undo'))).toBe(true);
    expect(isHistoryEmptyResponse('undo', mk('沒有可撤銷的操作'))).toBe(true);
    expect(isHistoryEmptyResponse('undo', mk('ไม่มีการดำเนินการที่ย้อนกลับได้'))).toBe(true);
    expect(isHistoryEmptyResponse('undo', mk('Không có thao tác nào để hoàn tác'))).toBe(true);
    expect(isHistoryEmptyResponse('redo', mk('没有可重做的操作'))).toBe(true);
    expect(isHistoryEmptyResponse('redo', mk('Nothing to redo'))).toBe(true);
  });
  it('包含键即可；撤销键不会误判重做', () => {
    expect(isHistoryEmptyResponse('undo', mk('xx dispatch.event.revoke.empty yy'))).toBe(true);
    expect(isHistoryEmptyResponse('redo', mk('dispatch.event.revoke.empty'))).toBe(false);
  });
  it('正常成功 msg（本地化「成功」）/ 空 / 非对象 → false', () => {
    expect(isHistoryEmptyResponse('undo', mk('操作成功'))).toBe(false);
    expect(isHistoryEmptyResponse('undo', mk('success'))).toBe(false);
    expect(isHistoryEmptyResponse('undo', mk(''))).toBe(false);
    expect(isHistoryEmptyResponse('undo', mk(undefined))).toBe(false);
    expect(isHistoryEmptyResponse('undo', null)).toBe(false);
    expect(isHistoryEmptyResponse('undo', {})).toBe(false);
    expect(isHistoryEmptyResponse('undo', 'dispatch.event.revoke.empty')).toBe(false);
  });
});

describe('useRemoteHistory 栈空', () => {
  it('撤销栈空：提示 onEmpty，不重新拉取、不 onSuccess/onError，释放 busy', async () => {
    const { deps, h } = setup({
      call: vi.fn().mockResolvedValue({ code: 200, msg: 'dispatch.event.revoke.empty' }),
    });
    expect(await h.run('undo', 'p1')).toBe(false);
    expect(deps.onEmpty).toHaveBeenCalledWith('undo');
    expect(deps.refetch).not.toHaveBeenCalled();
    expect(deps.onSuccess).not.toHaveBeenCalled();
    expect(deps.onError).not.toHaveBeenCalled();
    expect(h.busy.value).toBe(false);
  });
  it('重做栈空（本地化文案）同样不拉取', async () => {
    const { deps, h } = setup({
      call: vi.fn().mockResolvedValue({ code: 200, msg: 'Nothing to redo' }),
    });
    expect(await h.run('redo', 'p1')).toBe(false);
    expect(deps.onEmpty).toHaveBeenCalledWith('redo');
    expect(deps.refetch).not.toHaveBeenCalled();
  });
  it('正常 msg（成功类文案）仍拉取并 onSuccess', async () => {
    const { deps, h } = setup({
      call: vi.fn().mockResolvedValue({ code: 200, msg: '操作成功' }),
    });
    expect(await h.run('undo', 'p1')).toBe(true);
    expect(deps.refetch).toHaveBeenCalledWith('p1');
    expect(deps.onSuccess).toHaveBeenCalledWith('undo');
    expect(deps.onEmpty).not.toHaveBeenCalled();
  });
  it('未提供 onEmpty 时栈空也不抛错', async () => {
    const { deps, h } = setup({
      call: vi.fn().mockResolvedValue({ msg: 'dispatch.event.redo.empty' }),
      onEmpty: undefined,
    });
    expect(await h.run('redo', 'p1')).toBe(false);
    expect(deps.refetch).not.toHaveBeenCalled();
  });
});
