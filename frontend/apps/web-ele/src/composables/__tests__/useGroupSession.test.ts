import { effectScope } from 'vue';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { useGroupSession } from '../useGroupSession';

const { clients, postPreview, postTicket } = vi.hoisted(() => ({
  clients: [] as any[],
  postPreview: vi.fn(),
  postTicket: vi.fn(),
}));

vi.mock('@vmaos/webrtc-sdk', () => ({
  ControlGroupClient: class {
    options: any;
    sent: Array<[unknown, unknown]> = [];
    constructor(options: any) {
      this.options = options;
      clients.push(this);
    }
    on() {
      return this;
    }
    removeAllListeners() {}
    sendData(type: unknown, data: unknown) {
      this.sent.push([type, data]);
      return true;
    }
    start() {}
    stop() {}
  },
}));

vi.mock('#/api/core/cloud', () => ({
  postDeviceCloudConnectionTicketApi: (...args: any[]) => postTicket(...args),
  postDeviceCloudScreenshotTokenApi: (...args: any[]) => postPreview(...args),
}));

function ticket(roomId: string) {
  return {
    expiresAt: new Date(Date.now() + 60_000).toISOString(),
    roomId,
    signalServerUrl: 'wss://signal.example.com/ws',
    token: `token-${roomId}`,
    turnServerUris: ['turn:turn.example.com:3478'],
  };
}

/** 故意不返回 main.deviceId，验证页面自己兜底主控；从控顺序与请求一致 */
function groupResponse(deviceIds: string[] = ['1001', '1002', '1003']) {
  const [, ...followers] = deviceIds;
  return {
    code: 200,
    data: {
      main: { phoneCode: 'P1', ticket: ticket('room-main') },
      followerGroups: [
        {
          signalServerUrl: 'wss://signal.example.com/ws',
          members: followers.map((deviceId) => ({
            deviceId,
            phoneCode: `P-${deviceId}`,
            previewUrl: `https://preview.example.com/${deviceId}.png`,
            ticket: ticket(`room-${deviceId}`),
          })),
        },
      ],
    },
  };
}

function createSession() {
  const scope = effectScope();
  const session = scope.run(() => useGroupSession());
  if (!session) throw new Error('useGroupSession 初始化失败');
  return { scope, session };
}

describe('useGroupSession', () => {
  beforeEach(() => {
    clients.length = 0;
    postTicket.mockReset();
    postPreview.mockReset();
  });

  it('请求顺序第一台为主控，后端缺少 main.deviceId 时也能识别', async () => {
    postTicket.mockImplementation((ids: string[]) =>
      Promise.resolve(groupResponse(ids)),
    );
    postPreview.mockResolvedValue({
      data: { previews: [{ deviceId: '1002', previewUrl: 'https://new' }] },
    });

    const { scope, session } = createSession();
    const connected = await session.connect(['1001', '1002', '1003']);

    expect(connected).toBe(true);
    expect(postTicket).toHaveBeenCalledWith(
      ['1001', '1002', '1003'],
      expect.any(Number),
    );
    expect(session.roleOf('1001')).toBe('primary');
    expect(session.roleOf('1002')).toBe('follower');
    expect(session.roleOf('1003')).toBe('follower');
    expect(session.roleOf('9999')).toBe('none');
    expect(session.mainTicket.value).toBeDefined();

    await vi.waitFor(() => {
      expect(session.previewOf('1002')).toBe('https://new');
    });
    scope.stop();
  });

  it('forwardToFollowers 把主控输入发给每个从控客户端', async () => {
    postTicket.mockImplementation((ids: string[]) =>
      Promise.resolve(groupResponse(ids)),
    );
    postPreview.mockResolvedValue({ data: { previews: [] } });

    const { scope, session } = createSession();
    await session.connect(['1001', '1002', '1003']);

    session.forwardToFollowers('click' as any, { x: 1, y: 2 });
    // 一个房间一个客户端：两台从控各一条通道
    expect(clients).toHaveLength(2);
    expect(clients[0]?.sent).toEqual([['click', { x: 1, y: 2 }]]);
    expect(clients[1]?.sent).toEqual([['click', { x: 1, y: 2 }]]);
    scope.stop();
  });

  it('切换主控会重新取票，并把新主控排到第一位', async () => {
    postTicket.mockImplementation((ids: string[]) =>
      Promise.resolve(groupResponse(ids)),
    );
    postPreview.mockResolvedValue({ data: { previews: [] } });

    const { scope, session } = createSession();
    await session.connect(['1001', '1002', '1003']);

    postTicket.mockClear();
    await session.switchPrimary('1002');

    expect(postTicket).toHaveBeenCalledWith(
      ['1002', '1001', '1003'],
      expect.any(Number),
    );
    expect(session.roleOf('1002')).toBe('primary');
    expect(session.roleOf('1001')).toBe('follower');
    scope.stop();
  });

  it('追加从控只新建该房间的客户端，已在同步的从控保持原连接', async () => {
    // 每台设备各自一个房间，模拟真实取票：请求中的第一台会成为 main
    postTicket.mockImplementation((ids: string[]) =>
      Promise.resolve({
        code: 200,
        data: {
          main: {
            deviceId: ids[0],
            phoneCode: `P-${ids[0]}`,
            ticket: ticket(`room-${ids[0]}`),
          },
          followerGroups:
            ids.length > 1
              ? [
                  {
                    signalServerUrl: 'wss://signal.example.com/ws',
                    members: ids.slice(1).map((id) => ({
                      deviceId: id,
                      phoneCode: `P-${id}`,
                      ticket: ticket(`room-${id}`),
                    })),
                  },
                ]
              : [],
        },
      }),
    );
    postPreview.mockResolvedValue({ data: { previews: [] } });

    const { scope, session } = createSession();
    // 初始只让主控参与同步，从控先不建通道
    await session.connect(['1001', '1002', '1003'], '1001', {
      participantIds: ['1001'],
    });
    expect(clients).toHaveLength(0);

    await session.updateGroup(['1001', '1002', '1003'], ['1001', '1002']);
    expect(clients).toHaveLength(1);
    const firstFollower = clients[0];
    expect(firstFollower.options.roomTokens).toEqual({
      'room-1002': 'token-room-1002',
    });

    // 再勾选第三台：只应新增一个客户端，1002 的客户端不能被重建（票据一次性）
    await session.updateGroup(
      ['1001', '1002', '1003'],
      ['1001', '1002', '1003'],
    );
    expect(clients).toHaveLength(2);
    expect(clients[0]).toBe(firstFollower);
    expect(clients[1]?.options.roomTokens).toEqual({
      'room-1003': 'token-room-1003',
    });

    session.forwardToFollowers('click' as any, { x: 1, y: 2 });
    expect(firstFollower.sent).toHaveLength(1);
    expect(clients[1]?.sent).toHaveLength(1);
    scope.stop();
  });

  it('少于两台设备不发起群控请求', async () => {
    postTicket.mockClear();
    const { scope, session } = createSession();

    await expect(session.connect(['1001'])).resolves.toBe(false);
    expect(postTicket).not.toHaveBeenCalled();
    scope.stop();
  });
});
