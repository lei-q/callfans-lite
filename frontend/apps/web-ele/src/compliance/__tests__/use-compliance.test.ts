import { mount } from '@vue/test-utils';
import { defineComponent, h, nextTick, ref } from 'vue';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { matchComplianceApi, reportComplianceFeedbackApi, reviewComplianceApi } from '#/api/core/compliance';

import type {
  ComplianceHit,
  ComplianceMatchResult,
  ComplianceReviewResult,
} from '../types';

import { useComplianceReview } from '../use-compliance';

vi.mock('#/api/core/compliance', () => ({
  matchComplianceApi: vi.fn(),
  reportComplianceFeedbackApi: vi.fn(),
  reviewComplianceApi: vi.fn(),
}));

const matchMock = vi.mocked(matchComplianceApi);
const reviewMock = vi.mocked(reviewComplianceApi);
const feedbackMock = vi.mocked(reportComplianceFeedbackApi);

function createField(
  initial = '',
  platform?: string,
  debounceMs = 0,
) {
  const wrapper = mount(
    defineComponent({
      setup() {
        const text = ref(initial);
        const review = useComplianceReview(text, {
          debounceMs,
          platform: ref(platform),
        });
        return { review, text };
      },
      render: () => h('div'),
    }),
  );
  const vm = wrapper.vm as unknown as {
    review: ReturnType<typeof useComplianceReview>;
    text: string;
  };
  return {
    review: vm.review,
    getText: () => vm.text,
    setText: (value: string) => {
      vm.text = value;
    },
    wrapper,
  };
}

function hit(
  start: number,
  snippet: string,
  extra: Partial<ComplianceHit> = {},
): ComplianceHit {
  return {
    start,
    end: start + snippet.length,
    snippet,
    category: '站外导流',
    level: 'critical',
    source: 'lexicon',
    reason: '硬红线',
    basis: '平台规则',
    ...extra,
  };
}

function matchResult(hits: ComplianceHit[]): ComplianceMatchResult {
  return { hits, lexiconVersion: 'test', unavailable: false };
}

function reviewResult(hits: ComplianceHit[]): ComplianceReviewResult {
  return {
    domain: 'domestic',
    hits,
    model: 'stub-model',
    reviewId: 'stub',
    reviewedAt: '2026-11-26 10:00:00',
    unableToJudge: false,
  };
}

function settle() {
  return new Promise((resolve) => setTimeout(resolve, 5));
}

beforeEach(() => {
  matchMock.mockReset();
  reviewMock.mockReset();
  feedbackMock.mockReset();
  matchMock.mockResolvedValue(matchResult([]));
  reviewMock.mockResolvedValue(reviewResult([]));
  feedbackMock.mockResolvedValue(undefined);
});

describe('useComplianceReview', () => {
  it('合并词库与 AI 结果，同一片段以词库为准', async () => {
    matchMock.mockResolvedValue(matchResult([hit(1, '微信')]));
    reviewMock.mockResolvedValue(
      reviewResult([
        hit(1, '微信', {
          level: 'medium',
          source: 'ai',
          reason: '疑似导流',
        }),
      ]),
    );
    const { review, wrapper } = createField('加微信');
    await settle();
    await review.runAi();

    expect(review.items.value).toHaveLength(1);
    const [item] = review.items.value;
    expect(item?.level).toBe('critical');
    expect(item?.sources).toStrictEqual(['lexicon', 'ai']);
    expect(review.groups.value.map((group) => group.key)).toStrictEqual([
      'high',
    ]);
    wrapper.unmount();
  });

  it('AI 复核请求携带当前词库命中，供模型补充说明', async () => {
    matchMock.mockResolvedValue(matchResult([hit(1, '微信')]));
    const { review, wrapper } = createField('加微信');
    await settle();
    await review.runAi();

    const payload = reviewMock.mock.calls[0]?.[0];
    expect(payload?.lexiconHits).toStrictEqual([
      expect.objectContaining({
        start: 1,
        end: 3,
        snippet: '微信',
        source: 'lexicon',
      }),
    ]);
    expect(payload?.lexiconVersion).toBe('test');
    wrapper.unmount();
  });

  it('词库不可用时视为未检测，不得标记两层已完成', async () => {
    matchMock.mockResolvedValue({
      hits: [],
      lexiconVersion: '',
      unavailable: true,
    });
    const { review, wrapper } = createField('加微信');
    await settle();

    expect(review.lexiconStatus.value).toBe('unavailable');
    expect(review.bothLayersDone.value).toBe(false);
    expect(review.error.value).toContain('词库未加载');
    wrapper.unmount();
  });

  it('连续输入只触发一次词库请求', async () => {
    vi.useFakeTimers();
    matchMock.mockImplementation(
      () => new Promise(() => {}) as Promise<ComplianceMatchResult>,
    );
    const { review, setText, wrapper } = createField('', undefined, 250);

    setText('a');
    await nextTick();
    setText('ab');
    await nextTick();
    setText('abc');
    await nextTick();
    expect(matchMock).toHaveBeenCalledTimes(0);

    await vi.advanceTimersByTimeAsync(250);
    expect(matchMock).toHaveBeenCalledTimes(1);
    expect(review.lexiconStatus.value).toBe('checking');
    vi.useRealTimers();
    wrapper.unmount();
  });

  it('乱序返回时丢弃旧请求，只保留最新结果', async () => {
    const resolvers: Array<(value: ComplianceMatchResult) => void> = [];
    matchMock.mockImplementation(
      () => new Promise((resolve) => resolvers.push(resolve)),
    );
    const { review, wrapper } = createField('新旧内容', undefined, 100_000);

    const first = review.matchNow();
    const second = review.matchNow();
    resolvers[1]?.(matchResult([hit(0, '新')]));
    await second;
    resolvers[0]?.(matchResult([hit(0, '旧')]));
    await first;
    await nextTick();

    expect(review.items.value[0]?.snippet).toBe('新');
    wrapper.unmount();
  });

  it('AI 结果在区间文本变化后标记为过期', async () => {
    reviewMock.mockResolvedValue(
      reviewResult([hit(0, '微信', { source: 'ai', level: 'medium' })]),
    );
    const { review, setText, wrapper } = createField('微信');
    await settle();
    await review.runAi();
    expect(review.items.value[0]?.expired).toBe(false);

    setText('威信');
    await nextTick();
    expect(review.items.value[0]?.expired).toBe(true);
    wrapper.unmount();
  });

  it('忽略后同一片段不再重复提示', async () => {
    matchMock.mockResolvedValue(matchResult([hit(0, '微信')]));
    const { review, wrapper } = createField('微信');
    await settle();
    expect(review.items.value).toHaveLength(1);

    review.suppress(review.items.value[0]!);
    expect(review.items.value).toHaveLength(0);

    await review.matchNow();
    await nextTick();
    expect(review.items.value).toHaveLength(0);
    wrapper.unmount();
  });

  it('替换后若新区间仍命中词库则提示复检', async () => {
    matchMock
      .mockResolvedValueOnce(matchResult([hit(0, '最好', { replacement: '优秀' })]))
      .mockResolvedValue(matchResult([hit(0, '优秀')]));
    const { review, getText, wrapper } = createField('最好产品');
    await settle();
    const target = review.items.value[0];
    expect(target).toBeDefined();
    if (!target) return;

    review.applyOne(target, 'replace');
    expect(getText()).toBe('优秀产品');
    await settle();
    await nextTick();

    expect(review.recheckWarning.value).toContain('仍有风险');
    wrapper.unmount();
  });

  it('用户动作在组件销毁时批量回传', async () => {
    matchMock.mockResolvedValue(matchResult([hit(0, '微信')]));
    const { review, wrapper } = createField('微信');
    await settle();
    const target = review.items.value[0];
    expect(target).toBeDefined();
    if (!target) return;

    review.suppress(target, 'ignore');
    wrapper.unmount();
    await settle();

    expect(feedbackMock).toHaveBeenCalled();
    const [records] = feedbackMock.mock.calls[0]!;
    expect(records?.[0]?.action).toBe('ignore');
    expect(records?.[0]?.word).toBe('微信');
  });
});