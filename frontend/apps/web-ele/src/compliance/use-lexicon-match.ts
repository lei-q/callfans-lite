import type { Ref } from 'vue';

import type { ComplianceHit, ComplianceLayerStatus, RuleDomain } from './types';

import { onScopeDispose, ref, watch } from 'vue';

import { matchComplianceApi } from '#/api/core/compliance';

export interface LexiconMatchOptions {
  /** 当前规则域，平台切换或手动切换后需要重新匹配 */
  domain: Readonly<Ref<RuleDomain>>;
  /** 文本变化后延迟匹配，避免逐字输入触发大量请求 */
  debounceMs?: number;
  platform?: Readonly<Ref<string | undefined>>;
}

/**
 * 词库实时匹配：文本变化后防抖触发，仅做确定性判定，不调用 AI。
 * 用递增序号丢弃乱序返回，文本已变化时也整批丢弃，保证高亮区间始终对应当前文本。
 */
export function useLexiconMatch(
  text: Ref<string>,
  options: LexiconMatchOptions,
) {
  const hits = ref<ComplianceHit[]>([]);
  const status = ref<ComplianceLayerStatus>('idle');
  const lexiconVersion = ref('');
  /** 最近一次匹配对应的文本快照，用于判断是否需要重新匹配 */
  const matchedText = ref('');
  const debounceMs = options.debounceMs ?? 250;

  let timer: ReturnType<typeof setTimeout> | undefined;
  let seq = 0;

  async function runNow() {
    const current = ++seq;
    const snapshot = text.value;
    if (!snapshot.trim()) {
      hits.value = [];
      matchedText.value = '';
      status.value = 'idle';
      return;
    }
    status.value = 'checking';
    try {
      const res = await matchComplianceApi({
        domain: options.domain.value,
        platform: options.platform?.value,
        text: snapshot,
      });
      // 已有更新的请求或文本已变化，丢弃本次结果
      if (current !== seq || snapshot !== text.value) return;
      lexiconVersion.value = res.lexiconVersion ?? '';
      matchedText.value = snapshot;
      if (res.unavailable) {
        hits.value = [];
        status.value = 'unavailable';
        return;
      }
      hits.value = res.hits ?? [];
      status.value = 'done';
    } catch {
      if (current !== seq) return;
      hits.value = [];
      status.value = 'failed';
    }
  }

  /** 保证命中结果对应当前文本；已是最新时不重复请求 */
  async function ensureCurrent() {
    if (!text.value.trim()) return;
    if (
      matchedText.value === text.value &&
      (status.value === 'done' || status.value === 'unavailable')
    ) {
      return;
    }
    await runNow();
  }

  function schedule() {
    if (timer) clearTimeout(timer);
    if (!text.value.trim()) {
      // 让在途请求失效，清空旧结果
      seq += 1;
      hits.value = [];
      status.value = 'idle';
      return;
    }
    timer = setTimeout(() => {
      timer = undefined;
      void runNow();
    }, debounceMs);
  }

  function reset() {
    if (timer) clearTimeout(timer);
    timer = undefined;
    seq += 1;
    hits.value = [];
    matchedText.value = '';
    status.value = 'idle';
    lexiconVersion.value = '';
  }

  watch(text, schedule, { immediate: true });

  onScopeDispose(() => {
    if (timer) clearTimeout(timer);
    seq += 1;
  });

  return {
    ensureCurrent,
    hits,
    lexiconVersion,
    reset,
    runNow,
    schedule,
    status,
  };
}
