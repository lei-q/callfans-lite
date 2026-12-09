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

  it('只有 CallFans AI 一个供应商；打开表单自动获取模型目录', async () => {
    api.fetchAiCatalog.mockResolvedValue(catalog);
    const w = mount(AiModelCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    expect(api.fetchAiCatalog).not.toHaveBeenCalled();
    await w.find('[data-testid="ai-add"]').trigger('click');
    await flushPromises();
    expect(api.fetchAiCatalog).toHaveBeenCalledTimes(1);
    expect(w.text()).toContain('aiBot.settings.singleProvider');
    expect(w.find('[data-testid="ai-presets"]').exists()).toBe(false);
    expect(w.find('[data-testid="ai-url-input"]').exists()).toBe(false);
    expect(w.text()).toContain('aiBot.settings.catalogSummary');
  });

  it('key 下方有「获取 API Key」链接，打开账户中心', async () => {
    const open = vi.spyOn(window, 'open').mockReturnValue(null);
    const w = mount(AiModelCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    await w.find('[data-testid="ai-add"]').trigger('click');
    await w.find('[data-testid="ai-get-key"]').trigger('click');
    expect(open).toHaveBeenCalledWith(
      'https://account.callfansai.com/#/api-key',
      '_blank',
      'noopener',
    );
    open.mockRestore();
  });

  it('选 Anthropic 协议的模型自动切换接口类型；图片类模型被隐藏；保存固定用 CallFans AI 地址', async () => {
    api.fetchAiCatalog.mockResolvedValue(catalog);
    api.saveAiModel.mockResolvedValue(list());
    const w = mount(AiModelCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    await w.find('[data-testid="ai-add"]').trigger('click');
    await flushPromises();
    await w.find('[data-testid="ai-key-input"]').setValue('sk-secret-123');
    expect(w.find('[data-testid="ai-protocol"]').text()).toContain('OpenAI');
    const select = w.findComponent({ name: 'ElSelect' });
    select.vm.$emit('update:modelValue', 'claude-fable-5');
    select.vm.$emit('change', 'claude-fable-5');
    await flushPromises();
    expect(w.find('[data-testid="ai-protocol"]').text()).toContain('Anthropic');

    await w.find('[data-testid="ai-save"]').trigger('click');
    await flushPromises();
    expect(api.saveAiModel).toHaveBeenCalledWith(
      expect.objectContaining({
        apiKey: 'sk-secret-123',
        baseUrl: 'https://api.callfansai.com/v1',
        model: 'claude-fable-5',
        name: 'CallFans AI',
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
