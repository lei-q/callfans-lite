import { describe, expect, it } from 'vitest';

import { resolveViewerKind } from '../viewer-kind';

describe('resolveViewerKind', () => {
  it('chipCode=CLOUD_PHONE 识别为云机', () => {
    expect(resolveViewerKind({ chipCode: 'CLOUD_PHONE' })).toBe('vmaos');
  });

  it('chipCode 大小写与前后空白不敏感', () => {
    expect(resolveViewerKind({ chipCode: 'cloud_phone' })).toBe('vmaos');
    expect(resolveViewerKind({ chipCode: '  Cloud_Phone ' })).toBe('vmaos');
  });

  it('deviceType=CLOUD 作为兼容信号同样识别为云机', () => {
    expect(resolveViewerKind({ deviceType: 'CLOUD' })).toBe('vmaos');
    expect(resolveViewerKind({ deviceType: 'cloud' })).toBe('vmaos');
  });

  it('chipCode 命中时优先于 deviceType=REAL', () => {
    expect(
      resolveViewerKind({ chipCode: 'CLOUD_PHONE', deviceType: 'REAL' }),
    ).toBe('vmaos');
  });

  it('真机 chipCode 保持 adb', () => {
    expect(resolveViewerKind({ chipCode: 'AIBOX_L02' })).toBe('adb');
    expect(resolveViewerKind({ chipCode: 'AIBOX_L02', deviceType: 'REAL' })).toBe(
      'adb',
    );
  });

  it('未设置或未知取值一律回退 adb', () => {
    expect(resolveViewerKind({})).toBe('adb');
    expect(resolveViewerKind({ chipCode: '' })).toBe('adb');
    expect(resolveViewerKind({ chipCode: 'UNKNOWN' })).toBe('adb');
    expect(resolveViewerKind({ chipCode: undefined })).toBe('adb');
    expect(resolveViewerKind({ deviceType: 'UNKNOWN' })).toBe('adb');
    expect(resolveViewerKind({ deviceType: null })).toBe('adb');
  });

  it('device 缺省时回退 adb', () => {
    expect(resolveViewerKind(undefined)).toBe('adb');
    expect(resolveViewerKind(null)).toBe('adb');
  });
});
