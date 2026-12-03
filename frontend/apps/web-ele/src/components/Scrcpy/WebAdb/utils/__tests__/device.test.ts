import { describe, expect, it } from 'vitest';

import { mergeDeviceDetail, syncDetailToDeviceRow } from '../device';

describe('mergeDeviceDetail', () => {
  it('列表行是云机、详情缺 chipCode 时保留 CLOUD_PHONE', () => {
    const merged = mergeDeviceDetail(
      { deviceId: '1' },
      { chipCode: 'CLOUD_PHONE', deviceId: '2117450746055131138' },
    );
    expect(merged.chipCode).toBe('CLOUD_PHONE');
  });

  it('详情返回空串 chipCode 时不覆盖列表行', () => {
    const merged = mergeDeviceDetail(
      { chipCode: '', deviceId: '1' },
      { chipCode: 'CLOUD_PHONE', deviceId: '2117450746055131138' },
    );
    expect(merged.chipCode).toBe('CLOUD_PHONE');
  });

  it('详情携带 chipCode 时以详情为准', () => {
    const merged = mergeDeviceDetail(
      { chipCode: 'AIBOX_L02', deviceId: '1' },
      { chipCode: 'CLOUD_PHONE', deviceId: '2' },
    );
    expect(merged.chipCode).toBe('AIBOX_L02');
  });

  it('列表行是云机、详情缺 deviceType 时保留 CLOUD', () => {
    const merged = mergeDeviceDetail(
      { deviceId: '1', deviceType: undefined },
      { deviceId: '2117450746055131138', deviceType: 'CLOUD' },
    );
    expect(merged.deviceType).toBe('CLOUD');
  });

  it('详情返回空串 deviceType 时不覆盖列表行', () => {
    const merged = mergeDeviceDetail(
      { deviceId: '1', deviceType: '' },
      { deviceId: '2117450746055131138', deviceType: 'CLOUD' },
    );
    expect(merged.deviceType).toBe('CLOUD');
  });

  it('详情携带 deviceType 时以详情为准', () => {
    const merged = mergeDeviceDetail(
      { deviceId: '1', deviceType: 'REAL' },
      { deviceId: '2', deviceType: 'CLOUD' },
    );
    expect(merged.deviceType).toBe('REAL');
  });

  it('保持原有 deviceId 与 serial 优先级', () => {
    const merged = mergeDeviceDetail(
      { connIp: '10.0.0.2', deviceId: 'from-detail' },
      { connIp: '10.0.0.1', deviceId: 'from-row', deviceIp: '10.0.0.9' },
    );
    expect(merged.deviceId).toBe('from-detail');
    expect(merged.serial).toBe('10.0.0.9');
  });

  it('都没有 deviceIp 时 serial 回退 connIp', () => {
    const merged = mergeDeviceDetail({ connIp: '10.0.0.2' }, {});
    expect(merged.serial).toBe('10.0.0.2');
  });
});

describe('syncDetailToDeviceRow', () => {
  it('详情携带 chipCode / deviceType 时回写列表行', () => {
    const target: Record<string, any> = {};
    syncDetailToDeviceRow(
      { chipCode: 'CLOUD_PHONE', deviceType: 'CLOUD' },
      target,
    );
    expect(target.chipCode).toBe('CLOUD_PHONE');
    expect(target.deviceType).toBe('CLOUD');
  });

  it('详情无 chipCode 时不抹掉列表行已有值', () => {
    const target: Record<string, any> = { chipCode: 'CLOUD_PHONE' };
    syncDetailToDeviceRow({ deviceStatus: 'ONLINE' }, target);
    expect(target.chipCode).toBe('CLOUD_PHONE');
    expect(target.deviceStatus).toBe('ONLINE');
  });

  it('详情携带 deviceType 时回写列表行', () => {
    const target: Record<string, any> = {};
    syncDetailToDeviceRow({ deviceType: 'CLOUD' }, target);
    expect(target.deviceType).toBe('CLOUD');
  });

  it('详情无 deviceType 时不抹掉列表行已有值', () => {
    const target: Record<string, any> = { deviceType: 'CLOUD' };
    syncDetailToDeviceRow({ deviceStatus: 'ONLINE' }, target);
    expect(target.deviceType).toBe('CLOUD');
    expect(target.deviceStatus).toBe('ONLINE');
  });
});
