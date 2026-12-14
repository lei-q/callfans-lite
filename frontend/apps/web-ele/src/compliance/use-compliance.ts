import type { Ref } from 'vue';

import type {
  ComplianceFeedbackAction,
  ComplianceFeedbackRecord,
} from '#/api/core/compliance';

import type { ComplianceItem } from './items';
import type { ComplianceHit, RuleDomain } from './types';

import { computed, onScopeDispose, ref, watch } from 'vue';

import { reportComplianceFeedbackApi } from '#/api/core/compliance';

import { $t } from '@vben/locales';

import { buildComplianceItems } from './items';
import { detectDomain } from './platform';
import { useAiReview } from './use-ai-review';
import { useLexiconMatch } from './use-lexicon-match';

const FEEDBACK_ENABLED_KEY = 'callfans:compliance:feedback-enabled';

function readFeedbackEnabled() {
  try {
    return localStorage.getItem(FEEDBACK_ENABLED_KEY) !== '0';
  } catch {
    return true;
  }
}

/** 结果分组：词库与 AI 的 high 合并为「高风险」，避免同级别分两栏 */
export const COMPLIANCE_GROUPS = [
  { key: 'high', label: 'compliance.group.high', levels: ['critical', 'high'] },
  { key: 'medium', label: 'compliance.group.medium', levels: ['medium'] },
  { key: 'low', label: 'compliance.group.low', levels: ['low'] },
] as const;

export type ComplianceGroupKey = (typeof COMPLIANCE_GROUPS)[number]['key'];

export interface ComplianceGroup {
  items: ComplianceItem[];
  key: ComplianceGroupKey;
  label: string;
}

export interface ComplianceReviewOptions {
  /** 词库匹配防抖，测试可传 0 */
  debounceMs?: number;
  /** 规则域：由应用 appArea 自动决定 */
  domain?: Readonly<Ref<RuleDomain>>;
  /** 入口标识，随反馈一起回传 */
  entry?: string;
  /** 投放平台，用于提示词上下文 */
  platform?: Readonly<Ref<string | undefined>>;
}

/**
 * 合规检测总入口：词库随输入实时匹配，AI 仅手动触发，合并后统一展示。
 * 用户忽略/标为误判的片段记入本地集合，同一片段不再重复提示。
 */
export function useComplianceReview(
  text: Ref<string>,
  options: ComplianceReviewOptions = {},
) {
  const domain = computed<RuleDomain>(
    () => options.domain?.value ?? detectDomain(options.platform?.value).domain,
  );

  const lexicon = useLexiconMatch(text, {
    domain,
    debounceMs: options.debounceMs,
    platform: options.platform,
  });
  const ai = useAiReview(text, {
    domain,
    platform: options.platform,
  });

  /** 已忽略/误判的片段标识，按命中原文去重 */
  const suppressed = ref<Set<string>>(new Set());
  const items = ref<ComplianceItem[]>([]);
  /** 替换后需要复检的区间，用于提示「替换后仍有风险」 */
  const recheckRegions = ref<Array<{ end: number; start: number }>>([]);
  const recheckWarning = ref('');

  /** 用户侧回传开关，关闭后不产生任何反馈请求 */
  const feedbackEnabled = ref(readFeedbackEnabled());
  let feedbackQueue: ComplianceFeedbackRecord[] = [];
  let feedbackTimer: ReturnType<typeof setTimeout> | undefined;

  function setFeedbackEnabled(value: boolean) {
    feedbackEnabled.value = value;
    try {
      localStorage.setItem(FEEDBACK_ENABLED_KEY, value ? '1' : '0');
    } catch {
      // 隐私模式不可写，忽略
    }
  }

  function buildFeedback(
    item: ComplianceItem,
    action: ComplianceFeedbackAction,
    finalText?: string,
  ): ComplianceFeedbackRecord {
    const source = item.sources.includes('ai') ? 'ai' : 'lexicon';
    return {
      action,
      category: item.category,
      domain: domain.value,
      entry: options.entry,
      finalText,
      level: item.level,
      lexiconVersion: lexicon.lexiconVersion.value || undefined,
      model: source === 'ai' ? ai.model.value || undefined : undefined,
      platform: options.platform?.value,
      reviewId: source === 'ai' ? ai.reviewId.value || undefined : undefined,
      source,
      suggestion: item.replacement,
      type: source === 'lexicon' ? 'LEXICON' : 'AI_REVIEW',
      word: item.snippet,
    };
  }

  function flushFeedback() {
    if (feedbackTimer) {
      clearTimeout(feedbackTimer);
      feedbackTimer = undefined;
    }
    const records = feedbackQueue;
    feedbackQueue = [];
    if (!records.length) return;
    // 失败静默，不回滚用户操作
    void reportComplianceFeedbackApi(records).catch(() => {});
  }

  function enqueueFeedback(
    item: ComplianceItem,
    action: ComplianceFeedbackAction,
    finalText?: string,
  ) {
    if (!feedbackEnabled.value) return;
    feedbackQueue.push(buildFeedback(item, action, finalText));
    if (feedbackTimer) clearTimeout(feedbackTimer);
    feedbackTimer = setTimeout(flushFeedback, 800);
  }

  onScopeDispose(() => {
    if (feedbackTimer) clearTimeout(feedbackTimer);
    flushFeedback();
  });

  function rebuild() {
    items.value = buildComplianceItems(
      lexicon.hits.value,
      ai.hits.value,
      text.value.length,
    )
      .filter((item) => !suppressed.value.has(item.snippet))
      .map((item) => ({
        ...item,
        expired: Boolean(item.aiHit && item.aiHit.source === 'ai' && ai.isExpired(item.aiHit)),
      }));
  }

  watch([lexicon.hits, ai.hits], rebuild);
  watch(suppressed, rebuild);
  // 文本变化只更新过期标记，保持已就地平移的区间位置不动
  watch(text, () => {
    items.value = items.value.map((item) => ({
      ...item,
      expired: Boolean(
        item.aiHit && item.aiHit.source === 'ai' && ai.isExpired(item.aiHit),
      ),
    }));
  });
  watch(lexicon.hits, (hits) => {
    if (!recheckRegions.value.length) return;
    const regions = recheckRegions.value;
    recheckRegions.value = [];
    const risky = hits.some((hit) =>
      regions.some((region) => hit.start < region.end && region.start < hit.end),
    );
    recheckWarning.value = risky ? $t('compliance.recheck') : '';
  });
  // 切换规则域：词库立即复检，旧域 AI 结论作废
  watch(domain, () => {
    ai.reset();
    recheckWarning.value = '';
    void lexicon.runNow();
  });

  rebuild();

  const loading = computed(
    () => lexicon.status.value === 'checking' || ai.status.value === 'checking',
  );
  const checked = computed(
    () =>
      lexicon.status.value !== 'idle' ||
      ai.status.value !== 'idle' ||
      items.value.length > 0,
  );
  const bothLayersDone = computed(
    () => lexicon.status.value === 'done' && ai.status.value === 'done',
  );

  const groups = computed<ComplianceGroup[]>(() =>
    COMPLIANCE_GROUPS.map((group) => ({
      key: group.key,
      label: group.label,
      items: items.value.filter((item) =>
        (group.levels as readonly string[]).includes(item.level),
      ),
    })).filter((group) => group.items.length > 0),
  );

  const replaceable = computed(() =>
    items.value.filter((item) => Boolean(item.replacement) && !item.expired),
  );

  const error = computed(() => {
    const failures: string[] = [];
    if (lexicon.status.value === 'failed') {
      failures.push($t('compliance.error.lexiconUnavailable'));
    }
    if (lexicon.status.value === 'unavailable') {
      failures.push($t('compliance.error.lexiconNotLoaded'));
    }
    if (ai.status.value === 'failed') {
      failures.push($t('compliance.error.aiUnavailable'));
    }
    if (failures.length === 2) {
      return $t('compliance.error.noneChecked', {
        failures: failures.join(', '),
      });
    }
    if (failures.length === 1) {
      return $t('compliance.error.oneLayer', { failure: failures[0] });
    }
    return '';
  });

  /**
   * 方案一：复核前先确保词库命中对应当前文本，再把命中片段交给 AI 补充说明。
   * 词库不可用时仍继续复核，只提交空命中。
   */
  async function runAi() {
    await lexicon.ensureCurrent();
    return ai.run({
      lexiconHits: lexicon.hits.value,
      lexiconVersion: lexicon.lexiconVersion.value || undefined,
    });
  }

  /** 单条删除或替换，返回是否执行成功 */
  function applyOne(item: ComplianceItem, mode: 'delete' | 'replace') {
    if (item.expired) return false;
    if (mode === 'replace' && !item.replacement) return false;
    // 命中区间必须落在当前文本内，避免脏数据拼坏正文
    if (
      item.start < 0 ||
      item.end > text.value.length ||
      item.start >= item.end
    ) {
      return false;
    }
    const replacement = mode === 'replace' ? (item.replacement ?? '') : '';
    const next =
      text.value.slice(0, item.start) +
      replacement +
      text.value.slice(item.end);
    const delta = replacement.length - (item.end - item.start);

    text.value = next;
    // 同步移除已处理的命中，并平移其后的区间，避免旧结果以「已过期」形式重新出现
    if (item.lexiconHit) {
      lexicon.hits.value = lexicon.hits.value.filter(
        (hit) => hit !== item.lexiconHit,
      );
    }
    ai.hits.value = ai.hits.value
      .filter((hit) => hit !== item.aiHit)
      .map((hit) =>
        hit.start >= item.end
          ? { ...hit, start: hit.start + delta, end: hit.end + delta }
          : hit,
      );
    items.value = items.value
      .filter((current) => current.key !== item.key)
      .map((current) =>
        current.start >= item.end
          ? { ...current, start: current.start + delta, end: current.end + delta }
          : current,
      );

    if (mode === 'replace' && replacement) {
      recheckWarning.value = '';
      recheckRegions.value = [
        { start: item.start, end: item.start + replacement.length },
      ];
      void lexicon.runNow();
    }
    enqueueFeedback(
      item,
      'adopt',
      mode === 'replace' ? replacement : '',
    );
    return true;
  }

  /** 一键替换：从后往前改，保证前面的区间不偏移 */
  function applyAll() {
    const targets = [...replaceable.value]
      .filter(
        (item) =>
          item.start >= 0 &&
          item.end <= text.value.length &&
          item.start < item.end,
      )
      .sort((a, b) => b.start - a.start);
    if (!targets.length) return 0;
    let next = text.value;
    for (const target of targets) {
      next =
        next.slice(0, target.start) +
        target.replacement +
        next.slice(target.end);
    }
    const applied = new Set(targets.map((target) => target.key));
    text.value = next;
    for (const target of targets) {
      const delta = (target.replacement ?? '').length - (target.end - target.start);
      if (target.lexiconHit) {
        lexicon.hits.value = lexicon.hits.value.filter(
          (hit) => hit !== target.lexiconHit,
        );
      }
      ai.hits.value = ai.hits.value
        .filter((hit) => hit !== target.aiHit)
        .map((hit) =>
          hit.start >= target.end
            ? { ...hit, start: hit.start + delta, end: hit.end + delta }
            : hit,
        );
    }
    items.value = items.value.filter((item) => !applied.has(item.key));
    for (const target of targets) {
      enqueueFeedback(target, 'adopt', target.replacement);
    }
    recheckWarning.value = '';
    return targets.length;
  }

  /** 忽略/标为误判：本地抑制同一片段，后续实时匹配不再提示 */
  function suppress(
    item: ComplianceItem,
    action: 'false_positive' | 'ignore' = 'ignore',
  ) {
    suppressed.value = new Set(suppressed.value).add(item.snippet);
    items.value = items.value.filter((current) => current.key !== item.key);
    enqueueFeedback(item, action);
  }

  /** 接收表单级统一复核回填到本字段的 AI 结果 */
  function setExternalAi(
    hitsValue: ComplianceHit[],
    meta: {
      model?: string;
      reviewId?: string;
      reviewedAt?: string;
      reviewedText: string;
      unableToJudge?: boolean;
    },
  ) {
    ai.applyResult(hitsValue, meta);
    rebuild();
  }

  /** 统一复核开始前清空本字段旧的 AI 结果 */
  function clearExternalAi() {
    ai.reset();
    rebuild();
  }

  function reset() {
    lexicon.reset();
    ai.reset();
    items.value = [];
    recheckRegions.value = [];
    recheckWarning.value = '';
  }

  return {
    aiDirty: ai.dirty,
    aiGuideSeen: ai.guideSeen,
    aiStatus: ai.status,
    applyAll,
    applyOne,
    bothLayersDone,
    checked,
    clearExternalAi,
    domain,
    ensureLexicon: lexicon.ensureCurrent,
    error,
    feedbackEnabled,
    groups,
    items,
    lexiconHits: lexicon.hits,
    lexiconStatus: lexicon.status,
    lexiconVersion: lexicon.lexiconVersion,
    loading,
    markAiGuideSeen: ai.markGuideSeen,
    matchNow: lexicon.runNow,
    model: ai.model,
    recheckWarning,
    replaceable,
    reset,
    reviewedAt: ai.reviewedAt,
    runAi,
    setExternalAi,
    setFeedbackEnabled,
    suppress,
    unableToJudge: ai.unableToJudge,
  };
}