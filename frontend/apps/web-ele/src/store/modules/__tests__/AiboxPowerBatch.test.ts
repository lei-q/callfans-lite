import { createPinia, setActivePinia } from 'pinia';
import { beforeEach, describe, expect, it, vi } from 'vitest';

const { getDevicePowerBatchApi, patchProjectionDeviceUpdate } = vi.hoisted(
  () => ({
    getDevicePowerBatchApi: vi.fn(),
    patchProjectionDeviceUpdate: vi.fn(),
  }),
);

vi.mock('#/api', () => ({
  getDevicePowerBatchApi,
  patchProjectionDeviceUpdate,
}));

import { useAiboxPowerBatchStore } from '../AiboxPowerBatch';

function view(
  batchId: string,
  status: 'finished' | 'running' | 'unknown',
  devices: Array<Record<string, unknown>>,
) {
  return {
    code: 200,
    data: {
      batchId,
      total: devices.length,
      success: devices.filter((d) =>
        ['online', 'started', 'waitingIp'].includes(String(d.state)),
      ).length,
      failed: devices.filter((d) => d.state === 'failed').length,
      running: devices.filter((d) => d.state === 'starting').length,
      pending: devices.filter((d) => ['pending', 'queued'].includes(String(d.state)))
        .length,
      status,
      devices,
    },
  };
}

describe('useAiboxPowerBatchStore', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    setActivePinia(createPinia());
    sessionStorage.clear();
    getDevicePowerBatchApi.mockReset();
    patchProjectionDeviceUpdate.mockReset();
  });

  it('polls progress, keeps request order and stops when finished', async () => {
    getDevicePowerBatchApi
      .mockResolvedValueOnce(
        view('b1', 'running', [
          {
            deviceId: '2',
            state: 'waitingIp',
            reason: 'waitingIp',
            boxMsg: null,
            vmSN: '1',
            deviceIp: null,
            updatedAt: 1000,
          },
          {
            deviceId: '1',
            state: 'online',
            reason: null,
            boxMsg: null,
            vmSN: '0',
            deviceIp: '172.25.58.6',
            updatedAt: 2000,
          },
        ]),
      )
      .mockResolvedValueOnce(
        view('b1', 'finished', [
          {
            deviceId: '1',
            state: 'online',
            reason: null,
            boxMsg: null,
            vmSN: '0',
            deviceIp: '172.25.58.6',
            updatedAt: 2000,
          },
          {
            deviceId: '2',
            state: 'online',
            reason: null,
            boxMsg: null,
            vmSN: '1',
            deviceIp: '172.25.58.7',
            updatedAt: 3000,
          },
        ]),
      );

    const store = useAiboxPowerBatchStore();
    store.startBatch(
      { batchId: 'b1', total: 2, deviceIds: ['1', '2'] },
      {
        rows: [
          { deviceId: '1', deviceName: 'Box-A' },
          { deviceId: '2', deviceName: 'Box-B' },
        ],
      },
    );

    expect(store.visible).toBe(true);
    expect(store.isLocked).toBe(true);

    await vi.advanceTimersByTimeAsync(0);
    expect(store.view?.status).toBe('running');
    expect(store.orderedDevices.map((device) => device.deviceId)).toEqual([
      '1',
      '2',
    ]);
    expect(store.orderedDevices[0]?.meta.name).toBe('Box-A');
    expect(store.onlineCount).toBe(1);

    await vi.advanceTimersByTimeAsync(1000);
    expect(store.phase).toBe('finished');
    expect(store.isLocked).toBe(false);
    expect(store.onlineCount).toBe(2);
    expect(getDevicePowerBatchApi).toHaveBeenCalledTimes(2);
    expect(sessionStorage.length).toBe(0);
  });

  it('stops and marks expired when batch is unknown', async () => {
    getDevicePowerBatchApi.mockResolvedValueOnce(
      view('missing', 'unknown', []),
    );

    const store = useAiboxPowerBatchStore();
    store.startBatch(
      { batchId: 'missing', total: 1, deviceIds: ['1'] },
      { rows: [{ deviceId: '1' }] },
    );

    await vi.advanceTimersByTimeAsync(0);
    expect(store.phase).toBe('expired');
    expect(store.isLocked).toBe(false);

    await vi.advanceTimersByTimeAsync(5000);
    expect(getDevicePowerBatchApi).toHaveBeenCalledTimes(1);
  });

  it('retries eligible devices with acceptWarn and starts a new batch', async () => {
    getDevicePowerBatchApi.mockResolvedValue(
      view('b2', 'running', [
        { deviceId: '2', state: 'pending', reason: null, updatedAt: 1000 },
      ]),
    );
    patchProjectionDeviceUpdate.mockResolvedValueOnce({
      code: 601,
      msg: 'partial failed',
      data: { batchId: 'b2', total: 1, deviceIds: ['2'] },
    });

    const store = useAiboxPowerBatchStore();
    store.startBatch(
      { batchId: 'b1', total: 1, deviceIds: ['2'] },
      { rows: [{ deviceId: '2', deviceName: 'Box-B' }] },
    );
    await vi.advanceTimersByTimeAsync(0);

    const result = await store.retryDevices(['2']);
    expect(result).toMatchObject({ ok: true, code: 601, msg: 'partial failed' });
    expect(patchProjectionDeviceUpdate).toHaveBeenCalledWith(
      ['2'],
      { operation: 'POWER_ON' },
      { acceptWarn: true },
    );
    expect(store.batchId).toBe('b2');
    expect(store.visible).toBe(true);
    expect(store.isLocked).toBe(true);
  });
});
