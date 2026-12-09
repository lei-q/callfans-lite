import { createBackendClient } from '#/api/request';

/**
 * 平台 AI 机器人（Lite 本机后端 /lite/ai/*）。
 * 模型配置的 API key 只会提交给本机后端，保存后永不回显（只有 keyConfigured）。
 * 成功体 {code:200,data}，业务错误 HTTP 400 {code:400,msg}（由请求拦截器弹出）。
 */
const modelClient = createBackendClient('/lite/ai/models');
const chatClient = createBackendClient('/lite/ai/chat');

const KEEP_EMPTY = { headers: { isFilterEmptyParams: false } } as const;

export interface AiModel {
  baseUrl: string;
  id: string;
  keyConfigured: boolean;
  model: string;
  name: string;
  provider: string;
  remark?: null | string;
  sttModel?: null | string;
  website?: null | string;
}

export interface AiModelList {
  activeId: null | string;
  voiceId?: null | string;
  fileState: 'CORRUPT' | 'INSECURE' | 'MISSING' | 'OK';
  models: AiModel[];
}

export interface AiModelInput {
  activate?: boolean;
  apiKey?: string; // 留空表示不修改
  baseUrl: string;
  id?: string;
  model: string;
  name: string;
  provider?: string;
  remark?: string;
  sttModel?: string;
  website?: string;
  useForVoice?: boolean;
}

export interface AiModelTestResult {
  message: string;
  ok: boolean;
}

export interface AiPendingAction {
  args: Record<string, any>;
  details: Record<string, string>;
  id: string;
  tool: string;
}

export interface AiStep {
  message: string;
  ok: boolean;
  tool: string;
}

export interface AiTurn {
  conversationId: string;
  error: null | string;
  pending: AiPendingAction[];
  reply: null | string;
  steps: AiStep[];
}

const unwrap = (r: any) => r?.data ?? r;

export async function listAiModels(): Promise<AiModelList> {
  return unwrap(await modelClient.get(''));
}

export async function saveAiModel(body: AiModelInput): Promise<AiModelList> {
  return unwrap(await modelClient.put('', body, KEEP_EMPTY));
}

export async function deleteAiModel(id: string): Promise<AiModelList> {
  return unwrap(await modelClient.delete(`/${encodeURIComponent(id)}`));
}

export async function activateAiModel(id: string): Promise<AiModelList> {
  return unwrap(await modelClient.post('/active', { id }));
}

export async function testAiModel(
  body: Partial<AiModelInput>,
): Promise<AiModelTestResult> {
  return unwrap(
    await modelClient.post('/test', body, { ...KEEP_EMPTY, timeout: 70_000 }),
  );
}

export async function sendAiMessage(
  text: string,
  conversationId?: string,
): Promise<AiTurn> {
  return unwrap(
    await chatClient.post(
      '/message',
      { conversationId: conversationId ?? '', text },
      { ...KEEP_EMPTY, timeout: 150_000 },
    ),
  );
}

export async function confirmAiAction(
  conversationId: string,
  actionId: string,
  approve: boolean,
): Promise<AiTurn> {
  return unwrap(
    await chatClient.post(
      '/confirm',
      { actionId, approve, conversationId },
      { ...KEEP_EMPTY, timeout: 150_000 },
    ),
  );
}

export async function resetAiConversation(
  conversationId: string,
): Promise<void> {
  await chatClient.post('/reset', { conversationId });
}

/** 语音输入：把录音（base64）交给后端转成文字；文字放进输入框由用户确认后再发送 */
export async function transcribeAiAudio(
  audioBase64: string,
  mime: string,
): Promise<string> {
  const r = unwrap(
    await chatClient.post(
      '/transcribe',
      { audio: audioBase64, mime },
      { ...KEEP_EMPTY, timeout: 90_000 },
    ),
  );
  return r?.text ?? '';
}

export interface AiCatalogModel {
  contextWindow: number;
  family: string;
  id: string;
  mode: string;
  ownedBy: string;
  protocol: 'anthropic' | 'openai' | null;
}

/** 获取 CallFans AI 的模型目录（后端代查，公开接口，不需要 key） */
export async function fetchAiCatalog(): Promise<AiCatalogModel[]> {
  const r = unwrap(await modelClient.post('/catalog', {}, { timeout: 30_000 }));
  return r?.models ?? [];
}

export async function transcribeAiAudio(
  audioBase64: string,
  mime: string,
): Promise<string> {
  const r = unwrap(
    await chatClient.post(
      '/transcribe',
      { audio: audioBase64, mime },
      { ...KEEP_EMPTY, timeout: 90_000 },
    ),
  );
  return r?.text ?? '';
}

export interface AiCatalogModel {
  contextWindow: number;
  family: string;
  id: string;
  mode: string;
  ownedBy: string;
  protocol: 'anthropic' | 'openai' | null;
}

/** 查询服务商的模型目录（后端代查，key 不经过前端以外的地方） */
export async function fetchAiCatalog(body: {
  apiKey?: string;
  baseUrl?: string;
  id?: string;
}): Promise<AiCatalogModel[]> {
  const r = unwrap(
    await modelClient.post('/catalog', body, {
      ...KEEP_EMPTY,
      timeout: 30_000,
    }),
  );
  return r?.models ?? [];
}
