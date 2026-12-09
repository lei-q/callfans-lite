/* eslint-disable @typescript-eslint/no-non-null-assertion */
import { describe, expect, it } from 'vitest';

import {
  baseUrlForProtocol,
  formatContext,
  groupCatalog,
  groupOf,
  PRESETS,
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
  it('按类型分类', () => {
    expect(groupOf(m('chat', 'anthropic'))).toBe('chat-anthropic');
    expect(groupOf(m('chat', 'openai'))).toBe('chat-openai');
    expect(groupOf(m('chat', null))).toBe('chat-openai'); // 标准 /models 没有协议信息 → 按 OpenAI 处理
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

  it('接口地址随协议调整', () => {
    expect(
      baseUrlForProtocol('https://api.callfansai.com/v1', 'anthropic'),
    ).toBe('https://api.callfansai.com');
    expect(baseUrlForProtocol('https://api.callfansai.com', 'openai')).toBe(
      'https://api.callfansai.com/v1',
    );
    expect(baseUrlForProtocol('https://api.callfansai.com/v1/', 'openai')).toBe(
      'https://api.callfansai.com/v1',
    );
  });

  it('上下文长度与预设', () => {
    expect(formatContext(1_000_000)).toBe('1M');
    expect(formatContext(200_000)).toBe('200K');
    expect(formatContext(0)).toBe('');
    expect(PRESETS[0]!.key).toBe('callfans');
    expect(PRESETS.every((p) => /^https?:\/\//.test(p.baseUrl))).toBe(true);
  });
});
