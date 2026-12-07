import { beforeEach, describe, expect, it, vi } from 'vitest';

const { postTicketMock } = vi.hoisted(() => ({ postTicketMock: vi.fn() }));

vi.mock('#/api/core/cloud', () => ({
  postDeviceCloudConnectionTicketApi: postTicketMock,
}));

const { normalizeDeviceId, resolveVmaosConnectConfig } = await import(
  '../useVmaosTicket'
);

/** 构造一份未过期的合法票据响应 */
function buildResponse(overrides: Record<string, any> = {}) {
  return {
    code: 200,
    data: {
      main: {
        ticket: {
          signalServerUrl: 'wss://signal.example.com/ws',
          roomId: 'room-1',
          token: 'token-1',
          turnServerUris: ['turn:turn.example.com:3478'],
          expiresAt: new Date(Date.now() + 60_000).toISOString(),
          ...overrides,
        },
      },
    },
    msg: 'ok',
  };
}

const MANUAL_TICKET = {
  signalServerUrl: 'wss://manual.example.com/ws',
  roomId: 'room-manual',
  token: 'token-manual',
  turnServerUris: ['turn:manual.example.com:3478'],
  expiresAt: new Date(Date.now() + 60_000).toISOString(),
};

describe('normalizeDeviceId', () => {
  it('string 原样返回并去掉空白', () => {
    expect(normalizeDeviceId(' 2117450746055131138 ')).toBe(
      '2117450746055131138',
    );
  });

  it('安全整数 number 可接受', () => {
    expect(normalizeDeviceId(1001)).toBe('1001');
  });

  it('超出安全整数范围的 number 直接报错', () => {
    expect(() => normalizeDeviceId(2_117_450_746_055_131_138)).toThrow(
      /精度已丢失/,
    );
  });

  it('空值报错', () => {
    expect(() => normalizeDeviceId(undefined)).toThrow(/不能为空/);
    expect(() => normalizeDeviceId(null)).toThrow(/不能为空/);
    expect(() => normalizeDeviceId('   ')).toThrow(/不能为空/);
  });

  it('非法类型报错', () => {
    expect(() => normalizeDeviceId({})).toThrow(/类型不合法/);
  });
});

describe('resolveVmaosConnectConfig', () => {
  beforeEach(() => {
    postTicketMock.mockReset();
  });

  it('后端取票成功并映射为 connectConfig', async () => {
    postTicketMock.mockResolvedValue(buildResponse());

    const config = await resolveVmaosConnectConfig('2117450746055131138');

    expect(postTicketMock).toHaveBeenCalledWith(['2117450746055131138']);
    expect(config.roomId).toBe('room-1');
    expect(config.token).toBe('token-1');
    expect(config.hostTurn).toEqual(['turn:turn.example.com:3478']);
    expect(config.spareTurn).toEqual([]);
    expect(config.signAgain).toBe(false);
  });

  it('manualTicket 优先且不发起后端请求', async () => {
    const config = await resolveVmaosConnectConfig(undefined, MANUAL_TICKET);

    expect(postTicketMock).not.toHaveBeenCalled();
    expect(config.roomId).toBe('room-manual');
  });

  it('19 位雪花 ID 以 number 传入时报错且不发起请求', async () => {
    await expect(
      resolveVmaosConnectConfig(2_117_450_746_055_131_138),
    ).rejects.toThrow(/精度已丢失/);
    expect(postTicketMock).not.toHaveBeenCalled();
  });

  it('缺 deviceId 且无手动票据时报错', async () => {
    await expect(resolveVmaosConnectConfig()).rejects.toThrow(/不能为空/);
    expect(postTicketMock).not.toHaveBeenCalled();
  });

  it('后端业务失败时抛出错误', async () => {
    postTicketMock.mockResolvedValue({ code: 500, msg: 'boom' });
    await expect(resolveVmaosConnectConfig('1')).rejects.toThrow(/业务失败/);
  });

  it('响应缺少 ticket 字段时抛出错误', async () => {
    postTicketMock.mockResolvedValue({ code: 200 });
    await expect(resolveVmaosConnectConfig('1')).rejects.toThrow(
      /缺少 data\.main\.ticket/,
    );
  });

  it('ticket 为空对象时回退到字段校验', async () => {
    postTicketMock.mockResolvedValue({ code: 200, data: {} });
    await expect(resolveVmaosConnectConfig('1')).rejects.toThrow(
      /signalServerUrl/,
    );
  });

  it('票据早已过期（超出时钟误差容忍）时抛出错误', async () => {
    postTicketMock.mockResolvedValue(
      buildResponse({ expiresAt: new Date(Date.now() - 10 * 60_000).toISOString() }),
    );
    await expect(resolveVmaosConnectConfig('1')).rejects.toThrow(/已过期/);
  });

  it('本机时钟偏快几十秒时，刚签发的票据不会被当成已过期', async () => {
    // 服务器签发的 25 秒票据，本机时钟快 40 秒：本地看 expiresAt 已过去 15 秒，但仍应放行，由平台判定
    postTicketMock.mockResolvedValue(
      buildResponse({ expiresAt: new Date(Date.now() - 15_000).toISOString() }),
    );
    await expect(resolveVmaosConnectConfig('1')).resolves.toMatchObject({ token: 'token-1' });
  });

  it('云机未开机时后端返回空凭证，提示云机未运行而不是字段缺失', async () => {
    postTicketMock.mockResolvedValue({
      code: 200,
      data: { followerGroups: [], main: null },
      msg: 'ok',
    });
    await expect(resolveVmaosConnectConfig('1')).rejects.toThrow(/云机未开机或未运行/);
  });
});
