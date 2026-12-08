/* eslint-disable @typescript-eslint/no-non-null-assertion */
import { flushPromises, mount } from '@vue/test-utils';

import ElementPlus from 'element-plus';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import AiModelCard from '../AiModelCard.vue';

const api = vi.hoisted(() => ({
  activateAiModel: vi.fn(),
  deleteAiModel: vi.fn(),
  listAiModels: vi.fn(),
  saveAiModel: vi.fn(),
  testAiModel: vi.fn(),
}));
vi.mock('#/api/core/ai-bot', () => api);
vi.mock('@vben/locales', () => ({ $t: (k: string) => k }));

const list = (extra: any[] = []) => ({
  activeId: 'm1',
  fileState: 'OK',
  models: [
    {
      baseUrl: 'https://api.openai.com/v1',
      id: 'm1',
      keyConfigured: true,
      model: 'gpt-4o-mini',
      name: 'GPT',
      provider: 'openai',
    },
    ...extra,
  ],
});

describe('aiModelCard', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    api.listAiModels.mockResolvedValue(list());
  });

  it('列表只显示「已设置」，页面里永远没有 key 明文', async () => {
    const w = mount(AiModelCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    expect(w.find('[data-testid="ai-model-table"]').text()).toContain(
      'aiBot.settings.keySet',
    );
    expect(w.html()).not.toContain('sk-');
  });

  it('新增模型：key 用密码框、保存后输入框被清空；key 只出现在提交参数里', async () => {
    api.saveAiModel.mockResolvedValue(
      list([
        {
          baseUrl: 'http://127.0.0.1:11434/v1',
          id: 'm2',
          keyConfigured: true,
          model: 'qwen',
          name: 'Q',
          provider: 'openai',
        },
      ]),
    );
    const w = mount(AiModelCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    await w.find('[data-testid="ai-add"]').trigger('click');
    const inputs = w.findAll('.ai-form input');
    await inputs[0]!.setValue('Q');
    await inputs[1]!.setValue('http://127.0.0.1:11434/v1');
    await inputs[2]!.setValue('qwen');
    const key = w.find('[data-testid="ai-key-input"]');
    expect(key.attributes('type')).toBe('password');
    await key.setValue('sk-secret-123');
    await w.find('[data-testid="ai-save"]').trigger('click');
    await flushPromises();
    expect(api.saveAiModel).toHaveBeenCalledWith(
      expect.objectContaining({
        apiKey: 'sk-secret-123',
        model: 'qwen',
        name: 'Q',
      }),
    );
    expect(w.html()).not.toContain('sk-secret-123');
    expect(w.find('.ai-form').exists()).toBe(false);
  });

  it('测试连接：显示结果；修改已有模型时 key 留空会带上 id 让后端用已保存的 key', async () => {
    api.testAiModel.mockResolvedValue({ message: 'OK 120ms', ok: true });
    const w = mount(AiModelCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    await w
      .findAll('button')
      .find((b) => b.text() === 'aiBot.settings.edit')!
      .trigger('click');
    await w.find('[data-testid="ai-test"]').trigger('click');
    await flushPromises();
    expect(api.testAiModel).toHaveBeenCalledWith(
      expect.objectContaining({ apiKey: '', id: 'm1' }),
    );
    expect(w.find('[data-testid="ai-test-result"]').text()).toContain(
      'OK 120ms',
    );
  });

  it('切换当前模型', async () => {
    api.listAiModels.mockResolvedValue(
      list([
        {
          baseUrl: 'https://x.com/v1',
          id: 'm2',
          keyConfigured: false,
          model: 'other',
          name: 'O',
          provider: 'openai',
        },
      ]),
    );
    api.activateAiModel.mockResolvedValue({ ...list(), activeId: 'm2' });
    const w = mount(AiModelCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    await w.find('[data-testid="ai-activate"]').trigger('click');
    expect(api.activateAiModel).toHaveBeenCalledWith('m2');
  });
});
