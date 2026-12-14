import type {
  ComplianceHit,
  ComplianceMatchResult,
  ComplianceReviewResult,
  HitSource,
  RiskLevel,
  RuleDomain,
} from '#/compliance/types';

import { socialClient } from '#/api/request';

/** 词库匹配入参：domain 由投放平台推导后显式传入，避免后端误用默认规则域 */
export interface ComplianceMatchParams {
  domain?: RuleDomain;
  platform?: string;
  text: string;
}

/** AI 复核入参：两套规则域互不通用，必须显式传 domain */
export interface ComplianceReviewParams {
  /** 应用 id，用于从平台模型配置中匹配 AI_REVIEW 场景模型 */
  appId?: string;
  domain: RuleDomain;
  locale?: string;
  /**
   * 词库已命中的片段（下标相对本次提交的 text）。
   * 方案一：交给 AI 做补充说明，同一片段不再重复判定；后端忽略时不影响原有流程。
   */
  lexiconHits?: ComplianceHit[];
  /** 词库版本，便于把复核结论和词库版本关联起来 */
  lexiconVersion?: string;
  platform?: string;
  text: string;
}

/** 用户对单条命中的处理动作 */
export type ComplianceFeedbackAction = 'adopt' | 'false_positive' | 'ignore';

/** 回传记录：只含命中片段与局部改写结果，不上报完整正文 */
export interface ComplianceFeedbackRecord {
  action: ComplianceFeedbackAction;
  category: string;
  domain: RuleDomain;
  /** 入口：batch_posting / batch_operation / task */
  entry?: string;
  /** 用户最终采用的片段文本 */
  finalText?: string;
  level: RiskLevel;
  lexiconVersion?: string;
  model?: string;
  platform?: string;
  reviewId?: string;
  source: HitSource;
  suggestion?: string;
  /** AI 能力类型：合规复核为 AI_REVIEW，词库命中为 LEXICON */
  type: 'AI_REVIEW' | 'AI_SELF_HEAL' | 'CHATBOT' | 'LEXICON';
  word: string;
}

/**
 * 词库匹配（确定性判定，高频调用）。
 * 失败时由调用方按「未检测」处理，不得当作通过。
 */
export async function matchComplianceApi(
  data: ComplianceMatchParams,
): Promise<ComplianceMatchResult> {
  const res: any = await socialClient.post('/compliance/match', data);
  return (
    res?.data ?? { hits: [], lexiconVersion: '', unavailable: true }
  );
}

/** AI 复核（语义判定，用户手动触发），耗时较长单独放宽超时 */
export async function reviewComplianceApi(
  data: ComplianceReviewParams,
): Promise<ComplianceReviewResult> {
  const res: any = await socialClient.post('/compliance/review', data, {
    timeout: 120_000,
  });
  return res?.data;
}

/** 批量回传用户动作，失败静默，不影响用户操作 */
export async function reportComplianceFeedbackApi(
  records: ComplianceFeedbackRecord[],
): Promise<void> {
  if (!records.length) return;
  await socialClient.post('/compliance/feedback', { records });
}