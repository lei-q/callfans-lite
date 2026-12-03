import { describe, expect, it } from 'vitest';

import { normalizeGroupBundle } from '#/utils/group-ticket';

function ticket(roomId: string, overrides: Record<string, any> = {}) {
  return {
    expiresAt: new Date(Date.now() + 60_000).toISOString(),
    roomId,
    signalServerUrl: 'wss://signal.example.com/ws',
    token: `token-${roomId}`,
    turnServerUris: ['turn:turn.example.com:3478'],
    ...overrides,
  };
}

function socialResponse() {
  return {
    code: 200,
    data: {
      main: {
        deviceId: '1001',
        phoneCode: 'P1',
        ticket: ticket('room-main'),
      },
      followerGroups: [
        {
          signalServerUrl: 'wss://signal.example.com/ws',
          members: [
            {
              deviceId: '1002',
              phoneCode: 'P2',
              ticket: ticket('room-2'),
              previewUrl: 'https://preview.example.com/p2.png',
            },
            { deviceId: '1003', phoneCode: 'P3', ticket: ticket('room-3') },
          ],
        },
      ],
    },
    msg: 'ok',
  };
}

describe('normalizeGroupBundle', () => {
  it('解析 social 响应：主控 connectConfig + 从控成员', () => {
    const bundle = normalizeGroupBundle(socialResponse());

    expect(bundle.main.phoneCode).toBe('P1');
    expect(bundle.main.deviceId).toBe('1001');
    expect(bundle.mainConnectConfig).toMatchObject({
      hostTurn: ['turn:turn.example.com:3478'],
      roomId: 'room-main',
      signalServerUrl: 'wss://signal.example.com/ws',
      token: 'token-room-main',
    });
    expect(bundle.followers).toHaveLength(2);
    expect(bundle.followers[0]).toMatchObject({
      deviceId: '1002',
      phoneCode: 'P2',
      previewUrl: 'https://preview.example.com/p2.png',
      roomId: 'room-2',
    });
    expect(bundle.followers[0]?.signalServerUrl).toBe(
      'wss://signal.example.com/ws',
    );
  });

  it('兼容 OpenAPI envelope 与 data 层', () => {
    const data = socialResponse().data;
    expect(normalizeGroupBundle(data).followers).toHaveLength(2);
    expect(
      normalizeGroupBundle({ code: 2_000_000_000, data }).followers,
    ).toHaveLength(2);
  });

  it('从控票据缺失 token 时抛错', () => {
    const response = socialResponse();
    const member = response.data.followerGroups[0]?.members[0];
    if (!member) throw new Error('测试数据缺少从控成员');
    member.ticket = {
      ...ticket('room-2'),
      token: '',
    };
    expect(() => normalizeGroupBundle(response)).toThrow(/从控 P2 票据缺少/);
  });

  it('从控票据过期时默认抛错', () => {
    const response = socialResponse();
    const member = response.data.followerGroups[0]?.members[1];
    if (!member) throw new Error('测试数据缺少从控成员');
    member.ticket = {
      ...ticket('room-3'),
      expiresAt: new Date(Date.now() - 1000).toISOString(),
    };
    expect(() => normalizeGroupBundle(response)).toThrow(/已过期/);
  });
});
