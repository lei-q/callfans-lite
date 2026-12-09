/* eslint-disable @typescript-eslint/no-non-null-assertion */
import { flushPromises, mount } from '@vue/test-utils';

import ElementPlus from 'element-plus';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import AiModelCard from '../AiModelCard.vue';

const api = vi.hoisted(() => ({
  activateAiModel: vi.fn(),
  deleteAiModel: vi.fn(),
  fetchAiCatalog: vi.fn(),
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

const catalog = [
  {
    contextWindow: 1_000_000,
    family: 'c',
    id: 'claude-fable-5',
    mode: 'chat',
    ownedBy: 'anthropic',
    protocol: 'anthropic',
  },
  {
    contextWindow: 128_000,
    family: 'd',
    id: 'deepseek-v4',
    mode: 'chat',
    ownedBy: 'openai',
    protocol: 'openai',
  },
  {
    contextWindow: 0,
    family: '',
    id: 'qwen-asr',
    mode: 'audio_transcription',
    ownedBy: 'openai',
    protocol: 'openai',
  },
  {
    contextWindow: 0,
    family: '',
    id: 'gpt-image-2',
    mode: 'image_generation',
    ownedBy: 'openai',
    protocol: 'openai',
  },
];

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

  it('新增：默认选中 CallFans AI 预设；点预设自动填地址与接口类型', async () => {
    const w = mount(AiModelCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    await w.find('[data-testid="ai-add"]').trigger('click');
    expect(
      (w.find('[data-testid="ai-url-input"]').element as HTMLInputElement)
        .value,
    ).toBe('https://api.callfansai.com/v1');
    await w.find('[data-testid="ai-preset-anthropic"]').trigger('click');
    expect(
      (w.find('[data-testid="ai-url-input"]').element as HTMLInputElement)
        .value,
    ).toBe('https://api.anthropic.com');
    expect(w.find('[data-testid="ai-protocol"] .is-active').text()).toContain(
      'Anthropic',
    );
  });

  it('获取模型列表：按类型分类，选 Anthropic 协议的模型自动切换接口类型并去掉 /v1，图片类模型被隐藏', async () => {
    api.fetchAiCatalog.mockResolvedValue(catalog);
    api.saveAiModel.mockResolvedValue(list());
    const w = mount(AiModelCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    await w.find('[data-testid="ai-add"]').trigger('click');
    await w.find('[data-testid="ai-key-input"]').setValue('sk-secret-123');
    await w.find('[data-testid="ai-catalog"]').trigger('click');
    await flushPromises();
    expect(api.fetchAiCatalog).toHaveBeenCalledWith(
      expect.objectContaining({
        apiKey: 'sk-secret-123',
        baseUrl: 'https://api.callfansai.com/v1',
      }),
    );
    expect(w.text()).toContain('aiBot.settings.catalogSummary');

    const select = w.findComponent({ name: 'ElSelect' });
    select.vm.$emit('update:modelValue', 'claude-fable-5');
    select.vm.$emit('change', 'claude-fable-5');
    await flushPromises();
    expect(
      (w.find('[data-testid="ai-url-input"]').element as HTMLInputElement)
        .value,
    ).toBe('https://api.callfansai.com');
    expect(w.find('[data-testid="ai-protocol"] .is-active').text()).toContain(
      'Anthropic',
    );

    await w.find('[data-testid="ai-save"]').trigger('click');
    await flushPromises();
    expect(api.saveAiModel).toHaveBeenCalledWith(
      expect.objectContaining({
        apiKey: 'sk-secret-123',
        baseUrl: 'https://api.callfansai.com',
        model: 'claude-fable-5',
        provider: 'anthropic',
      }),
    );
    expect(w.html()).not.toContain('sk-secret-123');
  });

  it('测试连接：编辑已有模型时 key 留空会带上 id', async () => {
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
