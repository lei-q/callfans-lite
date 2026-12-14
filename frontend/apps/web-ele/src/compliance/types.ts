export type RuleDomain = 'domestic' | 'overseas';
export type RiskLevel = 'critical' | 'high' | 'low' | 'medium';
export type HitSource = 'ai' | 'lexicon';

/** 单层检测状态：未运行 / 检测中 / 已完成 / 词库不可用 / 请求失败 */
export type ComplianceLayerStatus =
  | 'checking'
  | 'done'
  | 'failed'
  | 'idle'
  | 'unavailable';

/** 后端返回的单条命中，词库与 AI 共用同一结构 */
export interface ComplianceHit {
  alternatives?: string[];
  basis: string;
  category: string;
  end: number;
  level: RiskLevel;
  /** 法律/监管层面风险结论，仅 AI 复核提供 */
  legalRisk?: string;
  missingInfo?: string;
  /** 平台社区规范层面风险结论，仅 AI 复核提供 */
  platformRisk?: string;
  reason: string;
  replacement?: string;
  snippet: string;
  source: HitSource;
  start: number;
}

/** 词库匹配结果 */
export interface ComplianceMatchResult {
  hits: ComplianceHit[];
  lexiconVersion: string;
  /** 词库未加载或该域无词库，必须显示「未检测」 */
  unavailable: boolean;
}

/** AI 复核结果 */
export interface ComplianceReviewResult {
  domain: RuleDomain;
  hits: ComplianceHit[];
  model: string;
  reviewId: string;
  reviewedAt: string;
  unableToJudge: boolean;
}