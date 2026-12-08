/* eslint-disable @typescript-eslint/no-non-null-assertion */
import { flushPromises, mount } from '@vue/test-utils';

import ElementPlus from 'element-plus';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import AiBotChat from '../AiBotChat.vue';

const api = vi.hoisted(() => ({
  transcribeAiAudio: vi.fn(),
  activateAiModel: vi.fn(),
  confirmAiAction: vi.fn(),
  listAiModels: vi.fn(),
  resetAiConversation: vi.fn(),
  sendAiMessage: vi.fn(),
}));
vi.mock('#/api/core/ai-bot', () => api);
vi.mock('@vben/locales', () => ({ $t: (k: string) => k }));

const pendingTurn = {
  conversationId: 'c1',
  error: null,
  reply: '请确认绑定',
  steps: [{ message: 'ok', ok: true, tool: 'find_devices' }],
  pending: [
    {
      args: { account_id: '202', device_id: '101' },
      details: {
        account: 'second_acc',
        device: '172.25.1.21（dev-a）',
        platform: 'TikTok',
      },
      id: 'a1',
      tool: 'bind_account',
    },
  ],
};

function mountChat() {
  return mount(AiBotChat, { global: { plugins: [ElementPlus] } });
}

describe('aiBotChat', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    api.listAiModels.mockResolvedValue({
      activeId: 'm1',
      fileState: 'OK',
      models: [
        {
          baseUrl: 'x',
          id: 'm1',
          keyConfigured: true,
          model: 'gpt',
          name: 'M1',
          provider: 'openai',
        },
      ],
    });
  });

  it('没有配置模型时显示「先配置模型」入口', async () => {
    api.listAiModels.mockResolvedValue({
      activeId: null,
      fileState: 'MISSING',
      models: [],
    });
    const w = mountChat();
    await flushPromises();
    expect(w.find('[data-testid="ai-go-settings"]').exists()).toBe(true);
    await w.find('[data-testid="ai-go-settings"]').trigger('click');
    expect(w.emitted('openSettings')).toBeTruthy();
  });

  it('写操作先显示待确认卡片，点确认才调用 confirm；确认后显示结果', async () => {
    api.sendAiMessage.mockResolvedValue(pendingTurn);
    api.confirmAiAction.mockResolvedValue({
      conversationId: 'c1',
      error: null,
      pending: [],
      reply: '已完成',
      steps: [{ message: 'executed', ok: true, tool: 'bind_account' }],
    });
    const w = mountChat();
    await flushPromises();
    await w
      .find('textarea')
      .setValue('172.25.1.21 这台设备绑定 tiktok 的第二个账号');
    await w.find('[data-testid="ai-send"]').trigger('click');
    await flushPromises();

    expect(api.sendAiMessage).toHaveBeenCalledWith(
      '172.25.1.21 这台设备绑定 tiktok 的第二个账号',
      undefined,
    );
    const card = w.find('[data-testid="ai-pending"]');
    expect(card.exists()).toBe(true);
    expect(card.text()).toContain('second_acc');
    expect(card.text()).toContain('172.25.1.21');
    expect(card.text()).toContain('"account_id": "202"');
    expect(api.confirmAiAction).not.toHaveBeenCalled();

    await w.find('[data-testid="ai-confirm"]').trigger('click');
    await flushPromises();
    expect(api.confirmAiAction).toHaveBeenCalledWith('c1', 'a1', true);
    expect(w.text()).toContain('已完成');
    expect(w.find('[data-testid="ai-confirm"]').exists()).toBe(false); // 不能重复点
  });

  it('点取消会以 approve=false 提交，且之后同一会话带着 conversationId 继续', async () => {
    api.sendAiMessage.mockResolvedValueOnce(pendingTurn).mockResolvedValueOnce({
      conversationId: 'c1',
      error: null,
      pending: [],
      reply: 'ok',
      steps: [],
    });
    api.confirmAiAction.mockResolvedValue({
      conversationId: 'c1',
      error: null,
      pending: [],
      reply: '已取消',
      steps: [],
    });
    const w = mountChat();
    await flushPromises();
    await w.find('textarea').setValue('绑定');
    await w.find('[data-testid="ai-send"]').trigger('click');
    await flushPromises();
    await w.find('[data-testid="ai-decline"]').trigger('click');
    await flushPromises();
    expect(api.confirmAiAction).toHaveBeenCalledWith('c1', 'a1', false);
    await w.find('textarea').setValue('再查一下');
    await w.find('[data-testid="ai-send"]').trigger('click');
    await flushPromises();
    expect(api.sendAiMessage).toHaveBeenLastCalledWith('再查一下', 'c1');
  });

  it('后端返回错误时显示错误气泡；模型输出里的 HTML 不会被当成标签渲染', async () => {
    api.sendAiMessage.mockResolvedValue({
      conversationId: 'c2',
      error: 'max_rounds',
      pending: [],
      reply: '<img src=x onerror=alert(1)>hi',
      steps: [],
    });
    const w = mountChat();
    await flushPromises();
    await w.find('textarea').setValue('x');
    await w.find('[data-testid="ai-send"]').trigger('click');
    await flushPromises();
    expect(w.find('.ai-msg-error').text()).toBe('aiBot.chat.tooManySteps');
    expect(w.find('img').exists()).toBe(false);
    expect(w.text()).toContain('<img src=x onerror=alert(1)>hi');
  });

  it('新对话会通知后端重置并清空界面', async () => {
    api.sendAiMessage.mockResolvedValue({
      conversationId: 'c3',
      error: null,
      pending: [],
      reply: 'hello',
      steps: [],
    });
    api.resetAiConversation.mockResolvedValue(undefined);
    const w = mountChat();
    await flushPromises();
    await w.find('textarea').setValue('hi');
    await w.find('[data-testid="ai-send"]').trigger('click');
    await flushPromises();
    const btn = w
      .findAll('button')
      .find((b) => b.text() === 'aiBot.chat.newChat')!;
    await btn.trigger('click');
    expect(api.resetAiConversation).toHaveBeenCalledWith('c3');
    expect(w.findAll('.ai-msg').length).toBe(0);
  });

  it('重新打开（重新挂载）后恢复文字记录；新对话会清掉记录', async () => {
    api.sendAiMessage.mockResolvedValue({
      conversationId: 'c9',
      error: null,
      pending: [],
      reply: '你好，我是小法',
      steps: [],
    });
    api.resetAiConversation.mockResolvedValue(undefined);
    const w1 = mountChat();
    await flushPromises();
    await w1.find('textarea').setValue('hi');
    await w1.find('[data-testid="ai-send"]').trigger('click');
    await flushPromises();
    w1.unmount();

    const w2 = mountChat();
    await flushPromises();
    expect(w2.text()).toContain('hi');
    expect(w2.text()).toContain('你好，我是小法');
    const btn = w2
      .findAll('button')
      .find((b) => b.text() === 'aiBot.chat.newChat')!;
    await btn.trigger('click');
    await flushPromises();
    w2.unmount();
    expect(mountChat().text()).not.toContain('你好，我是小法');
  });

  it('点示例只填进输入框，不会自动发送', async () => {
    const w = mountChat();
    await flushPromises();
    await w.findAll('[data-testid="ai-example"]')[0]!.trigger('click');
    expect((w.find('textarea').element as HTMLTextAreaElement).value).toBe(
      'aiBot.chat.example1',
    );
    expect(api.sendAiMessage).not.toHaveBeenCalled();
  });

  it('语音输入：录音结束后识别出的文字放进输入框，不会自动发送', async () => {
    const stopTrack = vi.fn();
    class FakeRecorder {
      static instance: FakeRecorder;
      mimeType = 'audio/webm';
      ondataavailable: ((e: any) => void) | null = null;
      onstop: (() => void) | null = null;
      state = 'inactive';
      constructor() {
        FakeRecorder.instance = this;
      }
      start() {
        this.state = 'recording';
      }
      stop() {
        this.state = 'inactive';
        this.ondataavailable?.({ data: new Blob([new Uint8Array(2000)]) });
        this.onstop?.();
      }
    }
    vi.stubGlobal('MediaRecorder', FakeRecorder);
    Object.defineProperty(navigator, 'mediaDevices', {
      configurable: true,
      value: {
        getUserMedia: vi
          .fn()
          .mockResolvedValue({ getTracks: () => [{ stop: stopTrack }] }),
      },
    });
    api.transcribeAiAudio.mockResolvedValue('172.25.1.21 去养号');
    const w = mountChat();
    await flushPromises();
    const btn = w.find('[data-testid="ai-voice"]');
    expect(btn.exists()).toBe(true);
    await btn.trigger('click');
    await flushPromises();
    expect(w.text()).toContain('aiBot.chat.voiceRecording');
    await btn.trigger('click');
    await new Promise((r) => setTimeout(r, 50));
    await flushPromises();
    expect(api.transcribeAiAudio).toHaveBeenCalled();
    expect((w.find('textarea').element as HTMLTextAreaElement).value).toBe(
      '172.25.1.21 去养号',
    );
    expect(api.sendAiMessage).not.toHaveBeenCalled();
    expect(stopTrack).toHaveBeenCalled();
    vi.unstubAllGlobals();
  });
});
