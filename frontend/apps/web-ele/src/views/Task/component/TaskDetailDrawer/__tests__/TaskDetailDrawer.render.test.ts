import { flushPromises, mount } from '@vue/test-utils';
import ElementPlus from 'element-plus';
import { describe, expect, it, vi } from 'vitest';

const api = vi.hoisted(() => ({
  getTaskLogPageApi: vi.fn(),
  summarizeAiTask: vi.fn(),
  getRecordingSettings: vi.fn(),
  listTaskRecordings: vi.fn(),
}));
vi.mock('#/api', () => ({ getTaskLogPageApi: api.getTaskLogPageApi }));
vi.mock('#/api/core/ai-bot', () => ({ summarizeAiTask: api.summarizeAiTask }));
vi.mock('#/api/core/recording-settings', () => ({ getRecordingSettings: api.getRecordingSettings }));
vi.mock('#/api/core/task-recording', () => ({ listTaskRecordings: api.listTaskRecordings }));
vi.mock('#/utils/asset-url', () => ({ formatProcessUrl: (u: string) => u }));

import TaskDetailDrawer from '../index.vue';

describe('TaskDetailDrawer render', () => {
  it('renders embedded detail page content', async () => {
    api.getTaskLogPageApi.mockResolvedValue({ data: { records: [], total: 0 } });
    api.getRecordingSettings.mockResolvedValue({ retentionDays: 7 });
    api.listTaskRecordings.mockResolvedValue([]);
    const w = mount(TaskDetailDrawer, {
      global: { plugins: [ElementPlus] },
      props: { task: { id: 1, title: 'demo-task', taskStatus: 'SUCCESS' } as any },
    });
    await flushPromises();
    expect(w.text()).toContain('demo-task');
  });
});
