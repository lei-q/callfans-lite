import { describe, expect, it, vi } from 'vitest';

import { failureOptions, failureRows, failureText } from '../task-failure';

vi.mock('@vben/locales', () => ({ $t: (key: string) => key }));

describe('task failure presentation', () => {
  it('keeps the code and gives the same explanation for the list and log', () => {
    expect(failureText({ failReason: 'AdbConnectError' })).toBe(
      'task.failureErrors.AdbConnectError (AdbConnectError)',
    );
    expect(failureText({ failReason: '导入失败' })).toBe('导入失败');
  });

  it('does not guess a reason or show historical JSON', () => {
    expect(
      failureText({
        taskStatusEnum: 'FAIL',
        failReason: '[{"log":"sensitive"}]',
      }),
    ).toBe('task.failureCategories.UNKNOWN');
    expect(failureText({ taskStatusEnum: 'TIMEOUT' })).toBe(
      'task.failureErrors.TimeoutError',
    );
    expect(failureText({ taskStatusEnum: 'SUCCESS' })).toBe('-');
  });

  it('keeps only nonempty categories in descending order', () => {
    expect(failureOptions()).toHaveLength(8);
    const rows = failureRows({
      DEVICE: 12,
      UNKNOWN: 4,
      ELEMENT: 22,
      SCRIPT: 0,
    });
    expect(rows.map((row) => row.value)).toEqual([
      'ELEMENT',
      'DEVICE',
      'UNKNOWN',
    ]);
    expect(rows.reduce((sum, row) => sum + row.count, 0)).toBe(38);
    expect(failureRows({})).toEqual([]);
  });
});
