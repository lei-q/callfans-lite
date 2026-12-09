import { describe, expect, it } from 'vitest';

import {
  formatContext,
  groupCatalog,
  groupOf,
  PROVIDER,
} from '../ai-models-utils';

const m = (mode: string, protocol: any) => ({
  contextWindow: 0,
  family: '',
  id: 'x',
  mode,
  ownedBy: '',
  protocol,
});

describe('ai-models-utils', () => {
  it('只有 CallFans AI 一个供应商', () => {
    expect(PROVIDER.name).toBe('CallFans AI');
    expect(PROVIDER.apiBase).toBe('https://api.callfansai.com/v1');
    expect(PROVIDER.keyPage).toBe('https://account.callfansai.com/#/api-key');
  });

  it('按类型分类', () => {
    expect(groupOf(m('chat', 'anthropic'))).toBe('chat-anthropic');
    expect(groupOf(m('chat', 'openai'))).toBe('chat-openai');
    expect(groupOf(m('chat', null))).toBe('chat-openai');
    expect(groupOf(m('audio_transcription', 'openai'))).toBe('transcription');
    const g = groupCatalog([
      m('chat', 'openai'),
      m('image_generation', 'openai'),
      m('video_generation', 'openai'),
      m('audio_speech', 'openai'),
    ]);
    expect(g.chatOpenai).toHaveLength(1);
    expect(g.other).toBe(3);
  });

  it('上下文长度', () => {
    expect(formatContext(1_000_000)).toBe('1M');
    expect(formatContext(200_000)).toBe('200K');
    expect(formatContext(0)).toBe('');
  });
});
