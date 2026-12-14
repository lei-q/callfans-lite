import type { Ref } from 'vue';

import type { ComplianceHit, ComplianceLayerStatus, RuleDomain } from './types';

import { computed, ref } from 'vue';

import { reviewComplianceApi } from '#/api/core/compliance';

export interface AiReviewOptions {
  domain: Readonly<Ref<RuleDomain>>;
  locale?: string;
  platform?: Readonly<Ref<string | undefined>>;
}

/** 复核上下文：把当前文本对应的词库命中一并提交，供 AI 补充说明 */
export interface AiReviewContext {
  lexiconHits?: readonly ComplianceHit[];
  lexiconVersion?: string;
}

export const AI_GUIDE_SEEN_KEY = 'callfans:compliance:ai-guide-seen';

function readGuideSeen() {
  try {
    return localStorage.getItem(AI_GUIDE_SEEN_KEY) === '1';
  } catch {
    return false;
  }
}

/**
 * AI 语义复核：仅由用户手动触发，不随输入自动调用。
 * 内容改动后结果不清空，逐条按区间文本是否变化标记「已过期」。
 */
export function useAiReview(text: Ref<string>, options: AiReviewOptions) {
  const hits = ref<ComplianceHit[]>([]);
  const status = ref<ComplianceLayerStatus>('idle');
  const model = ref('');
  const reviewId = ref('');
  const reviewedAt = ref('');
  const unableToJudge = ref(false);
  const reviewedText = ref('');
  const guideSeen = ref(readGuideSeen());

  /** 复核完成后文本又变了，提示上次结果可能失效 */
  const dirty = computed(
    () => status.value === 'done' && reviewedText.value !== text.value,
  );

  /** 单条命中：区间内文本已变化即视为过期，过期项不可执行替换/删除 */
  function isExpired(hit: ComplianceHit) {
    if (status.value !== 'done') return false;
    return text.value.slice(hit.start, hit.end) !== hit.snippet;
  }

  async function run(context: AiReviewContext = {}) {
    if (status.value === 'checking') return false;
    const snapshot = text.value;
    if (!snapshot.trim()) return false;
    const currentDomain = options.domain.value;
    // 只提交与本次快照完全对得上的词库命中，避免文本在等待词库时变化导致下标错位
    const lexiconHits = (context.lexiconHits ?? []).filter(
      (hit) =>
        hit.start >= 0 &&
        hit.end <= snapshot.length &&
        hit.start < hit.end &&
        snapshot.slice(hit.start, hit.end) === hit.snippet,
    );
    status.value = 'checking';
    try {
      const res = await reviewComplianceApi({
        domain: options.domain.value,
        locale:
          options.locale ??
          (typeof navigator === 'undefined' ? 'zh-CN' : navigator.language),
        lexiconHits: lexiconHits.length ? lexiconHits : undefined,
        lexiconVersion: context.lexiconVersion || undefined,
        platform: options.platform?.value,
        text: snapshot,
      });
      if (snapshot !== text.value || currentDomain !== options.domain.value) {
        status.value = 'idle';
        return false;
      }
      hits.value = res?.hits ?? [];
      model.value = res?.model ?? '';
      reviewId.value = res?.reviewId ?? '';
      reviewedAt.value = res?.reviewedAt ?? '';
      unableToJudge.value = Boolean(res?.unableToJudge);
      reviewedText.value = snapshot;
      status.value = 'done';
      return true;
    } catch {
      status.value = 'failed';
      return false;
    }
  }

  function reset() {
    hits.value = [];
    status.value = 'idle';
    model.value = '';
    reviewId.value = '';
    reviewedAt.value = '';
    unableToJudge.value = false;
    reviewedText.value = '';
  }

  /** 表单级统一复核把本字段的结果回填进来 */
  function applyResult(
    nextHits: ComplianceHit[],
    meta: {
      model?: string;
      reviewId?: string;
      reviewedAt?: string;
      reviewedText: string;
      unableToJudge?: boolean;
    },
  ) {
    hits.value = nextHits;
    status.value = 'done';
    model.value = meta.model ?? '';
    reviewId.value = meta.reviewId ?? '';
    reviewedAt.value = meta.reviewedAt ?? '';
    unableToJudge.value = Boolean(meta.unableToJudge);
    reviewedText.value = meta.reviewedText;
  }

  function markGuideSeen() {
    guideSeen.value = true;
    try {
      localStorage.setItem(AI_GUIDE_SEEN_KEY, '1');
    } catch {
      // 隐私模式下不可写，忽略
    }
  }

  return {
    applyResult,
    dirty,
    guideSeen,
    hits,
    isExpired,
    markGuideSeen,
    model,
    reset,
    reviewId,
    reviewedAt,
    run,
    status,
    unableToJudge,
  };
}