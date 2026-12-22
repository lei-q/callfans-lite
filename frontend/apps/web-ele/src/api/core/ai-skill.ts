import { createBackendClient } from '#/api/request';

/** AI 技能（Lite 本机后端 /lite/ai/skills） */
const client = createBackendClient('/lite/ai/skills');

export interface AiSkillSummary {
  name: string;
  title: string;
  description: string;
  module: string;
  source: 'auto' | 'builtin' | 'user' | string;
  status: 'active' | 'deprecated' | string;
  enabled: boolean;
  active: boolean;
  builtin: boolean;
  deprecated: boolean;
  keywords: string[];
  operations: string[];
  menus: string[];
  updatedAt?: string;
  file?: string;
}

export interface AiSkillDetail extends AiSkillSummary {
  body: string;
}

export interface AiSkillSnapshot {
  hash?: string;
  builtAt?: string;
  operationCount?: number;
  menuCount?: number;
  exists?: boolean;
}

export interface AiSkillLearnResult {
  changed: boolean;
  upToDate: boolean;
  created: number;
  updated: number;
  unchanged: number;
  skipped: number;
  deprecated: number;
  enriched: number;
  hash?: string;
  previousHash?: string;
  operationCount?: number;
  menuCount?: number;
  learnedAt?: string;
}

export interface AiSkillList {
  skills: AiSkillSummary[];
  snapshot: AiSkillSnapshot;
  lastLearn?: AiSkillLearnResult;
}

const unwrap = (r: any) => r?.data ?? r;

export async function listAiSkills(): Promise<AiSkillList> {
  return unwrap(await client.get(''));
}

export async function getAiSkillDetail(name: string): Promise<AiSkillDetail> {
  return unwrap(await client.get(`/${encodeURIComponent(name)}`));
}

export async function setAiSkillEnabled(
  name: string,
  enabled: boolean,
): Promise<AiSkillSummary> {
  return unwrap(
    await client.put(`/${encodeURIComponent(name)}/enabled`, { enabled }),
  );
}

export async function deleteAiSkill(
  name: string,
): Promise<{ deleted: boolean; name: string }> {
  return unwrap(await client.delete(`/${encodeURIComponent(name)}`));
}

export async function learnAiSkills(force = false): Promise<AiSkillLearnResult> {
  return unwrap(await client.post('/learn', { force }, { timeout: 180_000 }));
}
