import type { AiCatalogModel } from '#/api/core/ai-bot';

/** 机器人只用 CallFans AI 的模型服务（聚合了 DeepSeek、Claude、Gemini 等各家模型） */
export const PROVIDER = {
  apiBase: 'https://api.callfansai.com/v1',
  baseUrl: 'https://api.callfansai.com',
  keyPage: 'https://account.callfansai.com/#/api-key',
  name: 'CallFans AI',
};

/** 模型下拉里的分组 */
export type CatalogGroup =
  | 'chat-anthropic'
  | 'chat-openai'
  | 'other'
  | 'transcription';

export function groupOf(m: AiCatalogModel): CatalogGroup {
  if (m.mode === 'audio_transcription') return 'transcription';
  if (m.mode === 'chat')
    return m.protocol === 'anthropic' ? 'chat-anthropic' : 'chat-openai';
  return 'other';
}

export interface CatalogGroups {
  chatAnthropic: AiCatalogModel[];
  chatOpenai: AiCatalogModel[];
  other: number;
  transcription: AiCatalogModel[];
}

/** 按类型分类；其他类型（图片/视频/语音合成/实时）机器人用不上，只统计数量。 */
export function groupCatalog(list: AiCatalogModel[]): CatalogGroups {
  const g: CatalogGroups = {
    chatAnthropic: [],
    chatOpenai: [],
    other: 0,
    transcription: [],
  };
  for (const m of list) {
    const k = groupOf(m);
    switch (k) {
      case 'chat-anthropic': {
        g.chatAnthropic.push(m);
        break;
      }
      case 'chat-openai': {
        g.chatOpenai.push(m);
        break;
      }
      case 'transcription': {
        g.transcription.push(m);
        break;
      }
      default: {
        g.other += 1;
      }
    }
  }
  return g;
}

export function formatContext(n: number): string {
  if (!n) return '';
  if (n >= 1_000_000) return `${+(n / 1_000_000).toFixed(1)}M`;
  return `${Math.round(n / 1000)}K`;
}
