/**
 * 事件表单（EventFormDrawer）提交前的时间解析与校验
 *
 * 由 components/EventFormDrawer.vue 抽出，逻辑保持不变：
 * - 起止时间解析（用户未选时给出默认区间）
 * - 执行时长 / 冷却时间推导
 * - 内容策略校验（并发模拟能力 + 各话题内容/设备容量）
 * - 表单分区校验失败的提示文案
 *
 * @module multi-track-timeline/eventFormValidation
 */

import type { TopicItem } from './types/event-form';

import type { EntryModeLiteral, WaveOption } from '#/utils/rhythmCalculator';

import { alert } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { formatDateTime } from '#/utils/date';
import {
  CapacityError,
  checkCapacity,
  defaultDurationMinutes,
} from '#/utils/rhythmCalculator';

import { formatTextareaCount } from './utils';

/** 支持的入场节奏，与 rhythmCalculator 的 EntryModeLiteral 保持一致 */
export const VALID_ENTRY_MODES: EntryModeLiteral[] = [
  'S_SHAPE',
  'LINEAR',
  'PULSE',
  'IMMEDIATELY',
];

/** 未手动选择执行时间时，开始时间 = 当前 + 2 分钟 */
export const DEFAULT_START_OFFSET_MS = 2 * 60 * 1000;
/** 未手动选择执行时间且项目结束时间不可用时，结束时间 = 当前 + 7 分钟 */
export const DEFAULT_END_OFFSET_MS = 7 * 60 * 1000;
/** 冷却时间：基础操作时间（秒） */
export const BASE_OPERATION_SEC = 30;
/** 冷却时间：无法解析操作频率时的默认单台设备间隔（秒） */
export const DEFAULT_FREQUENCY_SEC = 10;

/** 兼容时间戳、ISO 字符串与 "YYYY-MM-DD HH:mm:ss"（Safari 不支持空格分隔） */
export function toTimestamp(value: number | string): number {
  if (typeof value === 'number') return value;
  const s = String(value ?? '').trim();
  if (!s) return Number.NaN;
  if (/^\d+$/.test(s)) return Number(s);
  return new Date(s.includes('T') ? s : s.replace(' ', 'T')).getTime();
}

export interface TimeRangeContext {
  /** 当前编辑事件 ID（空表示新建） */
  eventId?: string;
  /** 当前编辑事件的开始时间 */
  eventStartTime?: any;
  /** 项目结束时间（字符串或时间戳） */
  projectEndRaw?: any;
}

/**
 * 解析事件起止时间
 *
 * 用户选了执行时间范围则直接使用；否则开始 = 现在 + 2 分钟（编辑已有事件时沿用其开始时间），
 * 结束 = 项目结束时间（需晚于开始）或现在 + 7 分钟。
 */
export function resolveTimeRange(
  merged: Record<string, any>,
  ctx: TimeRangeContext,
): { endTime: number | string; startTime: number | string } {
  let startTime: number | string;
  let endTime: number | string;

  const timeRange = merged.executeTimeRange;
  if (timeRange?.length === 2) {
    startTime = timeRange[0] || '';
    endTime = timeRange[1] || '';
  } else {
    const now = new Date();
    const startTimeDate = now.getTime() + DEFAULT_START_OFFSET_MS;
    const projectEndRaw = ctx.projectEndRaw;
    const projectEndTs = projectEndRaw
      ? typeof projectEndRaw === 'string'
        ? new Date(projectEndRaw).getTime()
        : Number(projectEndRaw)
      : Number.NaN;
    const endTimeDate =
      !Number.isNaN(projectEndTs) && projectEndTs > startTimeDate
        ? projectEndTs
        : now.getTime() + DEFAULT_END_OFFSET_MS;
    startTime = ctx.eventId?.length
      ? (formatDateTime(ctx.eventStartTime) as string)
      : (formatDateTime(startTimeDate) as string);
    endTime = formatDateTime(endTimeDate) as string;
  }

  return { startTime, endTime };
}

/**
 * 从事件起止时间解析执行总时长（分钟）
 * 取整方式与后端 ContentScheduleService.defaultDurationMinutes 一致：整数分钟（向下取整、最少 1），无有效区间取 10。
 */
export function resolveDurationMinutes(
  merged: Record<string, any>,
  ctx: TimeRangeContext,
): number {
  const { startTime, endTime } = resolveTimeRange(merged, ctx);
  return defaultDurationMinutes(toTimestamp(startTime), toTimestamp(endTime));
}

/**
 * 冷却时间（秒）= 30s 基础操作时间 + 单台设备动态操作频率
 * 频率来源：customOperationFrequency 优先，其次字典 OPERATION_FREQUENCY.mark；
 * 两者格式均为 "min-max"（单位秒，如 "10-20"），取下限。
 */
export function resolveCooldownSec(
  merged: Record<string, any>,
  getFrequencyMark: (operationFrequency: string) => string | undefined,
): number {
  const raw =
    merged.customOperationFrequency ??
    getFrequencyMark(merged.operationFrequency);
  const min = Number(String(raw ?? '').split('-')[0]);
  return (
    BASE_OPERATION_SEC +
    (Number.isFinite(min) && min > 0 ? min : DEFAULT_FREQUENCY_SEC)
  );
}

export interface DictOption {
  content: string;
  mark?: string;
  name: string;
  [key: string]: any;
}

export interface ContentValidationDeps {
  getDictOptions: (type: string) => DictOption[];
  /** 是否展示内容策略（不展示则无需校验） */
  showContentStrategy: boolean;
  timeRangeCtx: TimeRangeContext;
}

/**
 * 内容策略校验：并发模拟不足 + 话题内容数量/设备容量不足
 * @returns true=通过，false=已弹出错误提示需中断
 */
export function validateContentStrategy(
  merged: Record<string, any>,
  topics: TopicItem[],
  deps: ContentValidationDeps,
): boolean {
  if (!deps.showContentStrategy) return true;

  const { totalDevices, interactionIntimacy, entryRhythm } = merged;

  const ENTRY_RHYTHM = deps.getDictOptions('ENTRY_RHYTHM');
  const entryRhythmItem = ENTRY_RHYTHM.find(
    (item) => item.name === entryRhythm,
  );

  if (!entryRhythmItem) {
    console.error('未找到入场节奏配置:', entryRhythm);
    return false;
  }

  // 构建 key → 文案 映射，传给 checkCapacity 用于建议文案
  const MODE_LABELS: Partial<Record<EntryModeLiteral, string>> = {};
  for (const item of ENTRY_RHYTHM) {
    if (VALID_ENTRY_MODES.includes(item.name as EntryModeLiteral)) {
      MODE_LABELS[item.name as EntryModeLiteral] = item.content;
    }
  }

  const entryMode: EntryModeLiteral = VALID_ENTRY_MODES.includes(entryRhythm)
    ? entryRhythm
    : 'LINEAR';
  const durationMinutes = resolveDurationMinutes(merged, deps.timeRangeCtx);
  const cooldownSec = resolveCooldownSec(
    merged,
    (name) =>
      deps
        .getDictOptions('OPERATION_FREQUENCY')
        .find((item) => item.name === name)?.mark,
  );
  // 波数与波间间隔留空，由 rhythmCalculator 按设备数与时长自动推导
  const waveOpt: undefined | WaveOption =
    entryMode === 'PULSE' ? {} : undefined;

  console.log('【并发模拟参数】', {
    entryMode,
    totalDevices,
    interactionIntimacy,
    durationMinutes,
    cooldownSec,
    waveOpt,
  });

  try {
    const capacity = checkCapacity(
      entryMode,
      totalDevices,
      interactionIntimacy,
      { durationMinutes, cooldownSec, waveOpt },
      MODE_LABELS,
    );
    console.log('【并发模拟结果】', capacity);

    if (!capacity.feasible) {
      const throughput = Math.floor(capacity.actualRatePerMinute);
      console.log(
        'concurrencyTooLow',
        capacity.actualRatePerMinute,
        throughput,
      );
      alert(
        $t('dispatchCenter.eventForm.concurrencyTooLow', {
          rhythm: entryRhythmItem.content,
          throughput,
          intimacy: interactionIntimacy,
          suggestion: capacity.suggestion,
        }),
      );
      return false;
    }
  } catch (error) {
    // 参数非法或脉冲波跨度超出执行时长，异常信息已通过 i18n 构建
    if (error instanceof CapacityError) {
      console.error('并发模拟参数异常', error.code, error.detail);
      alert(error.message);
    } else {
      console.error('并发模拟执行异常', error);
    }
    return false;
  }

  // 校验每个话题的内容数量 & 设备容量
  const insufficientTopics: string[] = [];
  for (const [i, topic] of topics.entries()) {
    const topicLabel =
      topic.name ||
      $t('dispatchCenter.eventForm.defaultTopicName', { topicIndex: i + 1 });

    // 该话题在全时长内需要生产的总条数
    const requiredTotal = Math.ceil(
      (interactionIntimacy * topic.percentage * durationMinutes) / 100,
    );

    const availableContent =
      formatTextareaCount(topic.presetTopicPoolContent) *
      (topic.expansionCount ?? 0);

    if (availableContent < requiredTotal) {
      insufficientTopics.push(
        $t('dispatchCenter.eventForm.topicContentInsufficient', {
          topicLabel,
          requiredCount: requiredTotal,
          intimacy: interactionIntimacy,
          percentage: topic.percentage,
          durationMinutes,
          availableContent,
        }),
      );
    }

    // 设备容量校验：话题已选设备时，按单次执行模型校验（每台设备生成一条内容）
    const topicDeviceList = (topic as any).devices as any[] | undefined;
    const topicDeviceCount = topicDeviceList?.length ?? 0;
    if (topicDeviceCount > 0) {
      const requiredPerMinute = (interactionIntimacy * topic.percentage) / 100;
      try {
        const tc = checkCapacity(
          entryMode,
          topicDeviceCount,
          requiredPerMinute,
          { durationMinutes, cooldownSec, waveOpt },
          MODE_LABELS,
        );
        if (!tc.feasible) {
          insufficientTopics.push(
            $t('dispatchCenter.eventForm.topicDeviceCapacityInsufficient', {
              topicLabel,
              deviceCount: topicDeviceCount,
              percentage: topic.percentage,
              required: requiredTotal,
              requiredPerMinute,
              actual: Math.ceil(tc.actualRatePerMinute),
              durationMinutes,
            }),
          );
        }
      } catch {
        // checkCapacity 异常已在整体校验拦截，此处忽略
      }
    }
  }

  if (insufficientTopics.length > 0) {
    const header = $t(
      'dispatchCenter.eventForm.topicContentInsufficientHeader',
    );
    const footer = $t(
      'dispatchCenter.eventForm.topicContentInsufficientFooter',
    );
    alert([header, ...insufficientTopics, footer].join('\n'));
    return false;
  }

  return true;
}

export interface SectionFailure {
  group: string;
  reason?: string;
}

/**
 * 汇总各分区校验结果：同一 group 只保留最后一条失败记录（false → 无 reason；string → reason）
 */
export function collectSectionFailures(
  sections: Array<{ group: string }>,
  results: Array<boolean | string | undefined>,
): SectionFailure[] {
  const failedMap = new Map<string, SectionFailure>();
  sections.forEach((s, i) => {
    const result = results[i];
    if (result === false) {
      failedMap.set(s.group, { group: s.group });
    } else if (typeof result === 'string') {
      failedMap.set(s.group, { group: s.group, reason: result });
    }
  });
  return [...failedMap.values()];
}

/** 校验失败弹窗文案 */
export function buildValidationFailureMessage(
  failedDetails: SectionFailure[],
): string {
  const groupLabels: Record<string, string> = {
    eventInfo: $t('dispatchCenter.eventForm.eventInfo'),
    taskScript: $t('dispatchCenter.eventForm.taskScript'),
    contentStrategy: $t('dispatchCenter.eventForm.contentStrategy'),
  };
  const failedNames = failedDetails.map((d) => {
    const label = groupLabels[d.group] || d.group;
    if (d.reason === 'editing' && d.group === 'contentStrategy') {
      return `• ${$t('dispatchCenter.topic.contentStrategyEditingHint')}`;
    }
    if (d.reason === 'noTopics' && d.group === 'contentStrategy') {
      return `• ${$t('dispatchCenter.eventForm.createAtLeastOneTopic')}`;
    }
    return `• ${label}`;
  });
  return `${$t(
    'dispatchCenter.eventForm.validationFailed',
  )}\n${failedNames.join('\n')}`;
}
