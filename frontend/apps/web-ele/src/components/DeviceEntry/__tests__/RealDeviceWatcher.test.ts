/* eslint-disable @typescript-eslint/no-non-null-assertion */
import { flushPromises, mount } from '@vue/test-utils';

import ElementPlus, { ElNotification } from 'element-plus';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import RealDeviceWatcher from '../RealDeviceWatcher.vue';

const api = vi.hoisted(() => ({
  acceptRealDevices: vi.fn(),
  fetchRealDevices: vi.fn(),
  ignoreRealDevices: vi.fn(),
}));
vi.mock('#/api/core/device-entry', () => api);
vi.mock('@vben/locales', () => ({
  $t: (k: string, p?: any) => (p ? `${k}:${JSON.stringify(p)}` : k),
}));

function mountWatcher() {
  return mount(RealDeviceWatcher, { global: { plugins: [ElementPlus] } });
}

function notification() {
  return document.body.querySelector('.el-notification');
}

describe('realDeviceWatcher', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    sessionStorage.clear();
    api.fetchRealDevices.mockResolvedValue({
      adbAvailable: true,
      devices: [],
      pending: [
        { lan: false, name: 'Pixel 8', serial: 'S1' },
        { lan: false, name: 'Pixel 9', serial: 'S2' },
      ],
    });
    api.acceptRealDevices.mockResolvedValue({ recorded: 2 });
    api.ignoreRealDevices.mockResolvedValue({ ok: true });
  });

  afterEach(() => {
    ElNotification.closeAll();
    document.body.innerHTML = '';
  });

  it('检测到待确认真机时弹窗，点「录入平台」调确认接口', async () => {
    const w = mountWatcher();
    await flushPromises();
    const n = notification();
    expect(n).toBeTruthy();
    expect(n!.textContent).toContain('deviceEntry.real.detectedTitle');
    expect(n!.textContent).toContain('S1');
    const button = [...n!.querySelectorAll('button')].find((b) =>
      b.textContent?.includes('deviceEntry.real.acceptAll'),
    );
    expect(button).toBeTruthy();
    button!.click();
    await flushPromises();
    expect(api.acceptRealDevices).toHaveBeenCalledWith(['S1', 'S2']);
    w.unmount();
  });

  it('点「暂不录入」记录忽略', async () => {
    const w = mountWatcher();
    await flushPromises();
    const n = notification();
    const button = [...n!.querySelectorAll('button')].find((b) =>
      b.textContent?.includes('deviceEntry.real.later'),
    );
    button!.click();
    await flushPromises();
    expect(api.ignoreRealDevices).toHaveBeenCalledWith(['S1', 'S2']);
    w.unmount();
  });

  it('同一次打开 Lite 期间只提醒一次，未操作后重新检查不重复弹窗', async () => {
    const w = mountWatcher();
    await flushPromises();
    expect(notification()).toBeTruthy();
    ElNotification.closeAll();
    document.body.innerHTML = '';
    w.unmount();

    const w2 = mountWatcher();
    await flushPromises();
    expect(notification()).toBeFalsy();
    w2.unmount();
  });

  it('没有待确认设备时不弹窗也不标记已提醒', async () => {
    api.fetchRealDevices.mockResolvedValue({
      adbAvailable: true,
      devices: [],
      pending: [],
    });
    const w = mountWatcher();
    await flushPromises();
    expect(notification()).toBeFalsy();
    expect(sessionStorage.getItem('callfans.lite.real-device-reminded')).toBeNull();
    w.unmount();
  });

  it('没有待确认设备时不弹窗', async () => {
    api.fetchRealDevices.mockResolvedValue({
      adbAvailable: true,
      devices: [],
      pending: [],
    });
    const w = mountWatcher();
    await flushPromises();
    expect(notification()).toBeFalsy();
    w.unmount();
  });
});
