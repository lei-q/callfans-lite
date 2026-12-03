// @vitest-environment happy-dom
import { ref } from 'vue';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { resolveUndoRedoShortcut } from '../shortcuts';
import {
  shouldWriteZoomLevel,
  SLIDER_ZOOM_KEY,
  sliderValueFromZoom,
  useSliderZoomSync,
} from '../useSliderZoomSync';

const key = (k: string, o: Partial<KeyboardEvent> = {}) =>
  ({
    key: k,
    ctrlKey: false,
    metaKey: false,
    shiftKey: false,
    ...o,
  }) as KeyboardEvent;

describe('resolveUndoRedoShortcut', () => {
  it('撤销 / 重做 / 无关按键', () => {
    expect(resolveUndoRedoShortcut(key('z', { ctrlKey: true }))).toBe('undo');
    expect(resolveUndoRedoShortcut(key('z', { metaKey: true }))).toBe('undo');
    expect(resolveUndoRedoShortcut(key('y', { ctrlKey: true }))).toBe('redo');
    expect(
      resolveUndoRedoShortcut(key('z', { ctrlKey: true, shiftKey: true })),
    ).toBe('redo');
    expect(resolveUndoRedoShortcut(key('z'))).toBeNull();
    expect(resolveUndoRedoShortcut(key('a', { ctrlKey: true }))).toBeNull();
  });
});

describe('缩放同步纯函数', () => {
  it('shouldWriteZoomLevel：差异 > 0.01 才写', () => {
    expect(shouldWriteZoomLevel(1, 100)).toBe(false);
    expect(shouldWriteZoomLevel(1, 100.5)).toBe(false);
    expect(shouldWriteZoomLevel(1, 102)).toBe(true);
  });
  it('sliderValueFromZoom：差异 > 1 才回写', () => {
    expect(sliderValueFromZoom(1.004, 100)).toBeNull();
    expect(sliderValueFromZoom(1.01, 100)).toBeNull(); // 差 1 不回写
    expect(sliderValueFromZoom(1.02, 100)).toBe(102);
  });
});

describe('useSliderZoomSync', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    localStorage.clear();
  });
  afterEach(() => vi.useRealTimers());

  it('slider 变化写入时间轴并持久化；时间轴缩放被轮询同步回 slider', async () => {
    localStorage.setItem(SLIDER_ZOOM_KEY, '150');
    const tl = ref<any>({ zoomLevel: 1 });
    const s = useSliderZoomSync(tl);
    expect(s.sliderZoom.value).toBe(150);
    expect(tl.value.zoomLevel).toBe(1.5); // immediate watch 写入
    s.startSliderSync();
    tl.value.zoomLevel = 2; // 用户滚轮缩放
    vi.advanceTimersByTime(300);
    expect(s.sliderZoom.value).toBe(200);
    await vi.waitFor(() =>
      expect(localStorage.getItem(SLIDER_ZOOM_KEY)).toBe('200'),
    );
    s.stopSliderSync();
  });

  it('组件重挂载：重新应用缓存缩放并跳过一次同步', async () => {
    localStorage.setItem(SLIDER_ZOOM_KEY, '150');
    const tl = ref<any>(null);
    const s = useSliderZoomSync(tl);
    s.startSliderSync();
    tl.value = { zoomLevel: 1 }; // 新实例默认 1.0
    await Promise.resolve();
    await Promise.resolve();
    expect(tl.value.zoomLevel).toBe(1.5);
    vi.advanceTimersByTime(300);
    expect(s.sliderZoom.value).toBe(150); // 未被默认值覆盖
    s.stopSliderSync();
  });
});
