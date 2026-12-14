import type { InjectionKey, Ref } from 'vue';

import type { ComplianceHit, ComplianceLayerStatus, RuleDomain } from './types';

/** 单次统一复核回填到某个字段的结果 */
export interface UnifiedAiResult {
  model: string;
  reviewId: string;
  reviewedAt: string;
  /** 复核时的字段文本快照，用于判断命中是否过期 */
  reviewedText: string;
  unableToJudge: boolean;
}

/** 参与统一复核的内容字段 */
export interface UnifiedAiField {
  clearAi: () => void;
  /** 当前字段最新的词库命中，用于随统一复核一起提交给 AI */
  getLexiconHits: () => ComplianceHit[];
  id: symbol;
  label: string;
  /** 复核前确认词库输出对应当前文本，避免提交过期命中 */
  ensureLexicon: () => Promise<void>;
  setAi: (hits: ComplianceHit[], result: UnifiedAiResult) => void;
  text: Readonly<Ref<string>>;
}

/** 表单级统一 AI 复核控制器 */
export interface UnifiedAiController {
  dirty: Readonly<Ref<boolean>>;
  /** 由应用 appArea 自动决定的规则域 */
  domain: Readonly<Ref<RuleDomain>>;
  guideSeen: Ref<boolean>;
  markGuideSeen: () => void;
  model: Readonly<Ref<string>>;
  register: (field: UnifiedAiField) => void;
  /** 清空表单级复核状态，并丢弃所有字段已回填的 AI 结果 */
  reset: () => void;
  /** 只清除指定字段的 AI 结果，不影响其他字段 */
  clearField: (id: symbol) => void;
  reviewedAt: Readonly<Ref<string>>;
  run: () => Promise<void>;
  status: Readonly<Ref<ComplianceLayerStatus>>;
  unableToJudge: Readonly<Ref<boolean>>;
  unregister: (id: symbol) => void;
}

export const complianceUnifiedKey: InjectionKey<UnifiedAiController> =
  Symbol('complianceUnifiedAi');