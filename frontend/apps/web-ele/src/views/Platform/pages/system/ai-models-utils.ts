import type { AiCatalogModel } from '#/api/core/ai-bot';

export interface AiPreset {
  baseUrl: string;
  key: string;
  keyUrl?: string;
  label: string;
  name: string;
  protocol: 'anthropic' | 'openai';
  recommended?: boolean;
  website?: string;
}

/** 常用服务商预设（点一下自动填名称、地址、接口类型）。CallFans AI 是聚合服务，能按类型列出所有模型。 */
export const PRESETS: AiPreset[] = [
  {
    baseUrl: 'https://api.callfansai.com/v1',
    key: 'callfans',
    label: 'CallFans AI',
    name: 'CallFans AI',
    protocol: 'openai',
    recommended: true,
    website: 'https://api.callfansai.com',
  },
  {
    baseUrl: 'https://api.openai.com/v1',
    key: 'openai',
    keyUrl: 'https://platform.openai.com/api-keys',
    label: 'OpenAI',
    name: 'OpenAI',
    protocol: 'openai',
  },
  {
    baseUrl: 'https://api.anthropic.com',
    key: 'anthropic',
    keyUrl: 'https://console.anthropic.com/settings/keys',
    label: 'Anthropic',
    name: 'Anthropic',
    protocol: 'anthropic',
  },
  {
    baseUrl: 'https://api.deepseek.com/v1',
    key: 'deepseek',
    keyUrl: 'https://platform.deepseek.com/api_keys',
    label: 'DeepSeek',
    name: 'DeepSeek',
    protocol: 'openai',
  },
  {
    baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    key: 'qwen',
    keyUrl: 'https://bailian.console.aliyun.com/?apiKey=1',
    label: 'Qwen',
    name: 'Qwen',
    protocol: 'openai',
  },
  {
    baseUrl: 'http://127.0.0.1:11434/v1',
    key: 'ollama',
    label: 'Ollama',
    name: 'Ollama',
    protocol: 'openai',
  },
];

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

/** 选了某个模型后，把接口地址调整成对应协议要用的形式：OpenAI 协议以 /v1 结尾；Anthropic 协议不带 /v1（后端会补 /v1/messages）。 */
export function baseUrlForProtocol(
  baseUrl: string,
  protocol: 'anthropic' | 'openai',
): string {
  const b = baseUrl.trim().replace(/\/+$/, '');
  if (!b) return b;
  if (protocol === 'anthropic') return b.replace(/\/v1$/, '');
  return /\/v1$/.test(b) ? b : `${b}/v1`;
}

export function formatContext(n: number): string {
  if (!n) return '';
  if (n >= 1_000_000) return `${+(n / 1_000_000).toFixed(1)}M`;
  return `${Math.round(n / 1000)}K`;
}
