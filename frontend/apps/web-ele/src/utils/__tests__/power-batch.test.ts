import { describe, expect, it } from 'vitest';

import {
  isPowerBatchDeviceRetryable,
  QUEUED_RETRY_DELAY_MS,
  queuedElapsedMs,
} from '../power-batch';

function device(overrides: Record<string, unknown> = {}) {
  return {
    deviceId: '1',
    state: 'queued',
    reason: 'boxTaskBlocking',
    updatedAt: 1000,
    ...overrides,
  };
}

describe('isPowerBatchDeviceRetryable', () => {
  it('allows failed and ipTimeout immediately', () => {
    expect(
      isPowerBatchDeviceRetryable(
        device({ state: 'failed', reason: 'boxRejected', updatedAt: 1000 }),
        1000,
        1500,
      ),
    ).toBe(true);
    expect(
      isPowerBatchDeviceRetryable(
        device({ state: 'waitingIp', reason: 'ipTimeout', updatedAt: 1000 }),
        1000,
        1500,
      ),
    ).toBe(true);
  });

  it('waits 20s before allowing queued retry', () => {
    const queued = device({ state: 'queued', updatedAt: 1000 });
    expect(
      isPowerBatchDeviceRetryable(
        queued,
        1000,
        1000 + QUEUED_RETRY_DELAY_MS - 1,
      ),
    ).toBe(false);
    expect(
      isPowerBatchDeviceRetryable(queued, 1000, 1000 + QUEUED_RETRY_DELAY_MS),
    ).toBe(true);
  });

  it('falls back to batch start time when updatedAt is missing', () => {
    const queued = device({ state: 'queued', updatedAt: null });
    expect(queuedElapsedMs(queued, 5000, 25_000)).toBe(20_000);
    expect(isPowerBatchDeviceRetryable(queued, 5000, 25_000)).toBe(true);
  });

  it('does not allow retry for running or online states', () => {
    expect(
      isPowerBatchDeviceRetryable(
        device({ state: 'starting', reason: null }),
        1000,
        60_000,
      ),
    ).toBe(false);
    expect(
      isPowerBatchDeviceRetryable(
        device({ state: 'online', reason: null }),
        1000,
        60_000,
      ),
    ).toBe(false);
    expect(
      isPowerBatchDeviceRetryable(
        device({ state: 'waitingIp', reason: 'waitingIp' }),
        1000,
        60_000,
      ),
    ).toBe(false);
  });
});
