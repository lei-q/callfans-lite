import type { ComplianceHit, HitSource, RiskLevel } from './types';

/** 词库命中的固定解释，AI 只能补充说明，不能推翻 */
export const LEXICON_REASON = '硬红线词，平台零容忍，AI 无权推翻';

/**
 * 词库与 AI 合并后的展示项。
 * 同一片段两边都命中时只保留一项，避免重复打扰。
 */
export interface ComplianceItem {
  /** AI 原始结论，合并项保留用于展示补充说明 */
  aiHit?: ComplianceHit;
  /** AI 备选替换 */
  alternatives?: string[];
  /** 条款号或平台规则名 */
  basis: string;
  /** 展示用类别名 */
  category: string;
  /** 文本结束下标（不含） */
  end: number;
  /** AI 结果对应的原文区间已变化，不可再执行替换/删除 */
  expired?: boolean;
  /** 稳定标识，用于选中、已处理去重 */
  key: string;
  /** 风险级别，词库命中固定 critical */
  level: RiskLevel;
  /** 词库原始命中，合并项保留用于替换 */
  lexiconHit?: ComplianceHit;
  /** 法律/监管风险结论，仅 AI 复核提供 */
  legalRisk?: string;
  /** 需补充信息才能判定，AI 专用 */
  missingInfo?: string;
  /** 平台社区规范风险结论，仅 AI 复核提供 */
  platformRisk?: string;
  /** 为什么判为这个级别 */
  reason: string;
  /** 首选替换；为空表示无安全替换，应删除 */
  replacement?: string;
  /** 原文片段 */
  snippet: string;
  /** 来源，合并项同时包含两者 */
  sources: HitSource[];
  /** 文本开始下标 */
  start: number;
}

export function aiItemKey(hit: ComplianceHit): string {
  return `ai:${hit.start}:${hit.end}`;
}

/**
 * 展示层统一按 AI 复核的级别体系渲染：词库的 critical 映射为 high。
 * 数据层仍保留 critical，反馈与统计不受影响。
 */
export function displayLevel(level: RiskLevel): RiskLevel {
  return level === 'critical' ? 'high' : level;
}

function overlaps(
  a: { end: number; start: number },
  b: { end: number; start: number },
) {
  return a.start < b.end && b.start < a.end;
}

function isUsable(hit: ComplianceHit, textLength: number) {
  return (
    hit.start >= 0 &&
    hit.end <= textLength &&
    hit.start < hit.end &&
    Boolean(hit.snippet)
  );
}

const LEVEL_WEIGHTS: Record<RiskLevel, number> = {
  critical: 4,
  high: 3,
  medium: 2,
  low: 1,
};

/**
 * AI 命中互相重叠时只保留一条，保证一键替换的区间互不相交。
 * 优先长片段，其次级别高者，最后靠前者。
 */
function dedupeAiHits(
  hits: readonly ComplianceHit[],
  textLength: number,
): ComplianceHit[] {
  const sorted = hits
    .filter((hit) => isUsable(hit, textLength))
    .sort(
      (a, b) =>
        b.end -
        b.start -
        (a.end - a.start) ||
        LEVEL_WEIGHTS[b.level] - LEVEL_WEIGHTS[a.level] ||
        a.start - b.start,
    );
  const kept: ComplianceHit[] = [];
  for (const hit of sorted) {
    if (kept.some((current) => overlaps(current, hit))) continue;
    kept.push(hit);
  }
  return kept;
}

/**
 * 冲突裁决（需求 §4.4）：词库命中优先，AI 同片段只作补充。
 * 越界或倒序的结果直接丢弃，避免脏数据打乱高亮区间。
 */
export function buildComplianceItems(
  lexiconHits: readonly ComplianceHit[],
  aiHits: readonly ComplianceHit[],
  textLength: number,
): ComplianceItem[] {
  const items: ComplianceItem[] = [];
  const usableLexicon = lexiconHits.filter((hit) => isUsable(hit, textLength));
  const cleanAi = dedupeAiHits(aiHits, textLength);
  const usedAi = new Set<number>();

  for (const hit of usableLexicon) {
    const aiIndex = cleanAi.findIndex(
      (candidate, index) => !usedAi.has(index) && overlaps(candidate, hit),
    );
    const aiHit = aiIndex === -1 ? undefined : cleanAi[aiIndex];
    if (aiIndex !== -1) usedAi.add(aiIndex);
    items.push({
      key: `lexicon:${hit.start}:${hit.end}`,
      start: hit.start,
      end: hit.end,
      snippet: hit.snippet,
      level: 'critical',
      sources: aiHit ? ['lexicon', 'ai'] : ['lexicon'],
      category: hit.category,
      reason: aiHit
        ? `${LEXICON_REASON}；AI 补充：${aiHit.reason}`
        : LEXICON_REASON,
      basis: hit.basis,
      replacement: hit.replacement,
      lexiconHit: hit,
      aiHit,
      legalRisk: aiHit?.legalRisk,
      platformRisk: aiHit?.platformRisk,
    });
  }

  cleanAi.forEach((hit, index) => {
    if (usedAi.has(index)) return;
    // 词库已覆盖的区间不再重复展示，避免同一片段出现两条
    if (usableLexicon.some((lexicon) => overlaps(lexicon, hit))) return;
    items.push({
      key: aiItemKey(hit),
      start: hit.start,
      end: hit.end,
      snippet: hit.snippet,
      level: hit.level,
      sources: ['ai'],
      category: hit.category,
      reason: hit.reason,
      basis: hit.basis,
      replacement: hit.replacement,
      alternatives: hit.alternatives,
      missingInfo: hit.missingInfo,
      legalRisk: hit.legalRisk,
      platformRisk: hit.platformRisk,
      aiHit: hit,
    });
  });

  return items.sort((a, b) => a.start - b.start);
}