import type { Ref } from 'vue';

import type {
  ComplianceHit,
  ComplianceLayerStatus,
  RuleDomain,
} from './types';
import type {
  UnifiedAiController,
  UnifiedAiField,
  UnifiedAiResult,
} from './unified';

import { computed, ref } from 'vue';

import { ElMessage } from 'element-plus';

import { $t } from '@vben/locales';

import { reviewComplianceApi } from '#/api/core/compliance';

/** 统一复核首次引导按浏览器会话记录，关闭标签页后重新提示 */
const UNIFIED_AI_GUIDE_SEEN_KEY = 'compliance:unified-ai-guide-seen';

interface FieldRange {
  end: number;
  field: UnifiedAiField;
  start: number;
  /** 发起请求时的字段文本快照 */
  text: string;
}

function readGuideSeen() {
  try {
    return sessionStorage.getItem(UNIFIED_AI_GUIDE_SEEN_KEY) === '1';
  } catch {
    return false;
  }
}

/**
 * 表单级统一 AI 复核：把表单内所有内容字段拼成一份文本，只发一次请求，
 * 再把命中按下标回填到对应字段，避免每个字段各自调用模型导致结论割裂。
 */
export function useUnifiedAiReview(
  platform: Readonly<Ref<string | undefined>>,
  options: {
    /** 应用 id，用于平台模型配置匹配 */
    appId?: Readonly<Ref<string | undefined>>;
    /** 由应用 appArea 自动决定的规则域 */
    domain: Readonly<Ref<RuleDomain>>;
    locale?: string;
  },
): UnifiedAiController {
  const status = ref<ComplianceLayerStatus>('idle');
  const model = ref('');
  const reviewedAt = ref('');
  const unableToJudge = ref(false);
  const reviewedCombined = ref('');
  const guideSeen = ref(readGuideSeen());
  const fields = new Map<symbol, UnifiedAiField>();
  const version = ref(0);

  function register(field: UnifiedAiField) {
    fields.set(field.id, field);
    version.value += 1;
  }

  function unregister(id: symbol) {
    fields.delete(id);
    version.value += 1;
  }

  function buildCombined(list: UnifiedAiField[]) {
    let text = '';
    const ranges: FieldRange[] = [];
    const lexiconHits: ComplianceHit[] = [];
    list.forEach((field, index) => {
      text += `【字段${index + 1}：${field.label || '内容'}】\n`;
      const value = field.text.value;
      const start = text.length;
      text += value;
      // 方案一：把各字段的词库命中平移到合并文本的下标，随复核一起提交
      for (const hit of field.getLexiconHits()) {
        if (
          hit.start < 0 ||
          hit.end > value.length ||
          hit.start >= hit.end ||
          value.slice(hit.start, hit.end) !== hit.snippet
        ) {
          continue;
        }
        lexiconHits.push({
          ...hit,
          start: hit.start + start,
          end: hit.end + start,
        });
      }
      ranges.push({ field, start, end: text.length, text: value });
      text += '\n';
    });
    return { lexiconHits, ranges, text };
  }

  const combined = computed(() => {
    void version.value;
    return buildCombined([...fields.values()]).text;
  });
  const dirty = computed(
    () => status.value === 'done' && combined.value !== reviewedCombined.value,
  );

  async function run() {
    if (status.value === 'checking') return;
    void version.value;
    const list = [...fields.values()].filter((field) => field.text.value.trim());
    if (!list.length) {
      ElMessage.warning($t('compliance.msg.unifiedEmpty'));
      return;
    }
    status.value = 'checking';
    for (const field of fields.values()) {
      field.clearAi();
    }
    // 复核前确保各字段的词库命中对应当前文本，再统一提交
    await Promise.all(list.map((field) => field.ensureLexicon()));
    const snapshot = buildCombined(list);
    const fullSnapshot = buildCombined([...fields.values()]).text;
    const currentDomain = options.domain.value;
    try {
      const res = await reviewComplianceApi({
        appId: options.appId?.value,
        domain: options.domain.value,
        lexiconHits: snapshot.lexiconHits.length
          ? snapshot.lexiconHits
          : undefined,
        locale:
          options.locale ??
          (typeof navigator === 'undefined' ? 'zh-CN' : navigator.language),
        platform: platform.value,
        text: snapshot.text,
      });
      const meta = {
        model: res?.model ?? '',
        reviewId: res?.reviewId ?? '',
        reviewedAt: res?.reviewedAt ?? '',
        unableToJudge: Boolean(res?.unableToJudge),
      };
      // 复核期间规则域已切换，旧域结论不可回填
      if (currentDomain !== options.domain.value) {
        status.value = 'idle';
        return;
      }
      const grouped = new Map<symbol, ComplianceHit[]>();
      for (const hit of res?.hits ?? []) {
        const range = snapshot.ranges.find(
          (item) => hit.start >= item.start && hit.end <= item.end,
        );
        if (!range) continue;
        const localStart = hit.start - range.start;
        const localEnd = hit.end - range.start;
        const snippet = range.text.slice(localStart, localEnd) || hit.snippet;
        const localHit: ComplianceHit = {
          ...hit,
          start: localStart,
          end: localEnd,
          snippet,
        };
        const current = grouped.get(range.field.id) ?? [];
        current.push(localHit);
        grouped.set(range.field.id, current);
      }
      for (const range of snapshot.ranges) {
        // 字段已注销或文本已变化，旧区间结果不可用
        if (!fields.has(range.field.id)) continue;
        if (range.field.text.value !== range.text) continue;
        const own = (grouped.get(range.field.id) ?? []).sort(
          (a, b) => a.start - b.start,
        );
        const result: UnifiedAiResult = {
          ...meta,
          reviewedText: range.text,
        };
        range.field.setAi(own, result);
      }
      model.value = meta.model;
      reviewedAt.value = meta.reviewedAt;
      unableToJudge.value = meta.unableToJudge;
      reviewedCombined.value = fullSnapshot;
      status.value = 'done';
    } catch (error) {
      status.value = 'failed';
      // 业务/网络异常已由请求拦截器提示后端 msg（例如内容过长、建议减少内容或更换模型），避免重复提示
      const handledByInterceptor =
        Boolean((error as any)?.isBusinessError) ||
        Boolean((error as any)?.isAxiosError) ||
        Boolean((error as any)?.response);
      if (!handledByInterceptor) {
        ElMessage.error($t('compliance.msg.unifiedFailed'));
      }
    }
  }

  function markGuideSeen() {
    guideSeen.value = true;
    try {
      sessionStorage.setItem(UNIFIED_AI_GUIDE_SEEN_KEY, '1');
    } catch {
      // 隐私模式下不可写，忽略
    }
  }

  /** 清除表单级状态，并同步丢弃所有字段的 AI 回填结果 */
  function reset() {
    status.value = 'idle';
    model.value = '';
    reviewedAt.value = '';
    unableToJudge.value = false;
    reviewedCombined.value = '';
    for (const field of fields.values()) {
      field.clearAi();
    }
  }

  /** 只清除当前字段的 AI 结果，并把表单级状态置为未复核 */
  function clearField(id: symbol) {
    const field = fields.get(id);
    if (!field) return;
    field.clearAi();
    status.value = 'idle';
    model.value = '';
    reviewedAt.value = '';
    unableToJudge.value = false;
    reviewedCombined.value = '';
  }

  return {
    clearField,
    dirty,
    domain: options.domain,
    guideSeen,
    markGuideSeen,
    model,
    register,
    reset,
    reviewedAt,
    run,
    status,
    unableToJudge,
    unregister,
  };
}