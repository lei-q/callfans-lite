// 【差分测试夹具】重构前 EventFormDrawer.vue 中的校验/时间解析函数原样副本（自由变量通过工厂参数注入），
// 仅供 eventFormValidation.test.ts 对比；实测确认后可与该测试一并删除。
/* eslint-disable */
// @ts-nocheck
import { alert as _a } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { checkCapacity, CapacityError, defaultDurationMinutes } from '#/utils/rhythmCalculator';

import { formatDateTime } from '#/utils/date';
import { formatTextareaCount } from '../utils';

export function makeOld({ dictStore, showContentStrategy, selectedProjectDetail, eventDetail, alert, getEventSelectedDeviceIds, checkDispatchLabelDeviceApi }) {
/**
 * 解析事件起止时间
 */
function resolveTimeRange(merged: Record<string, any>) {
  let startTime: string | number;
  let endTime: string | number;

  const timeRange = merged.executeTimeRange;
  if (timeRange?.length === 2) {
    startTime = timeRange[0] || '';
    endTime = timeRange[1] || '';
  } else {
    const now = new Date();
    const startTimeDate = now.getTime() + 2 * 60 * 1000;
    const projectEndRaw = selectedProjectDetail.value?.endTime;
    const projectEndTs = projectEndRaw
      ? typeof projectEndRaw === 'string'
        ? new Date(projectEndRaw).getTime()
        : Number(projectEndRaw)
      : NaN;
    const endTimeDate =
      !isNaN(projectEndTs) && projectEndTs > startTimeDate
        ? projectEndTs
        : now.getTime() + 7 * 60 * 1000;
    const { eventId, startTime: eventStartTime } = eventDetail.value;
    if (!eventId?.length) {
      startTime = formatDateTime(startTimeDate);
    } else {
      startTime = formatDateTime(eventStartTime);
    }
    endTime = formatDateTime(endTimeDate);
  }

  return { startTime, endTime };
}

/**
 * 校验话题设备标签是否存在
 * @returns true=通过，false=已弹出错误提示需中断
 */
async function validateTopicDeviceTags(topics: any[]): Promise<boolean> {
  if (!topics.length) return true;

  const deviceIdsStr = await getEventSelectedDeviceIds();
  const deviceIds = deviceIdsStr ? deviceIdsStr.split(',').filter(Boolean) : [];
  if (!deviceIds.length) return true;

  for (const topic of topics) {
    const tagIds: string[] = topic.deviceType || [];
    if (!tagIds.length) continue;
    try {
      const res = await checkDispatchLabelDeviceApi({ tagIds, deviceIds });
      if (!res?.data) {
        throw { msg: res.msg };
      }
    } catch {
      alert(
        $t('dispatchCenter.topic.deviceTypeCheckFailed') +
          `\n${$t('dispatchCenter.topic.topicName')}: ${topic.name || ''}`,
      );
      return false;
    }
  }
  return true;
}

/**
 * 内容策略校验：并发模拟不足 + 话题内容数量不足
 * @returns true=通过，false=已弹出错误提示需中断
 */
/** 支持的入场节奏，与 rhythmCalculator 的 EntryModeLiteral 保持一致 */
const VALID_ENTRY_MODES: EntryModeLiteral[] = [
  'S_SHAPE',
  'LINEAR',
  'PULSE',
  'IMMEDIATELY',
];

/** 兼容时间戳、ISO 字符串与 "YYYY-MM-DD HH:mm:ss"（Safari 不支持空格分隔） */
function toTimestamp(value: string | number): number {
  if (typeof value === 'number') return value;
  const s = String(value ?? '').trim();
  if (!s) return Number.NaN;
  if (/^\d+$/.test(s)) return Number(s);
  return new Date(s.includes('T') ? s : s.replace(' ', 'T')).getTime();
}

/**
 * 从事件起止时间解析执行总时长（分钟）
 * 复用 resolveTimeRange，因此用户未手动选时间时也能拿到代码自动生成的区间。
 * 取整方式与后端 ContentScheduleService.defaultDurationMinutes 一致：整数分钟（向下取整、最少 1），无有效区间取 10。
 */
function resolveDurationMinutes(merged: Record<string, any>): number {
  const { startTime, endTime } = resolveTimeRange(merged);
  return defaultDurationMinutes(toTimestamp(startTime), toTimestamp(endTime));
}

/**
 * 冷却时间（秒）= 30s 基础操作时间 + 单台设备动态操作频率
 * 频率来源：customOperationFrequency 优先，其次字典 OPERATION_FREQUENCY.mark
 * 两者格式均为 "min-max"（单位秒，如 "10-20"、"3-5"），取下限
 */
function resolveCooldownSec(merged: Record<string, any>): number {
  const BASE_OPERATION_SEC = 30;
  const DEFAULT_FREQUENCY_SEC = 10;
  const raw =
    merged.customOperationFrequency ??
    dictStore
      .getDictOptions('OPERATION_FREQUENCY')
      .find((item: any) => item.name === merged.operationFrequency)?.mark;
  const min = Number(String(raw ?? '').split('-')[0]);
  return (
    BASE_OPERATION_SEC +
    (Number.isFinite(min) && min > 0 ? min : DEFAULT_FREQUENCY_SEC)
  );
}

function validateContentStrategy(
  merged: Record<string, any>,
  topics: TopicItem[],
): boolean {
  if (!showContentStrategy.value) return true;

  const { totalDevices, interactionIntimacy, entryRhythm } = merged;

  const ENTRY_RHYTHM = dictStore.getDictOptions('ENTRY_RHYTHM');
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
    if (VALID_ENTRY_MODES.includes(item.name)) {
      MODE_LABELS[item.name as EntryModeLiteral] = item.content;
    }
  }

  const entryMode: EntryModeLiteral = VALID_ENTRY_MODES.includes(entryRhythm)
    ? entryRhythm
    : 'LINEAR';
  const durationMinutes = resolveDurationMinutes(merged);
  const cooldownSec = resolveCooldownSec(merged);
  // 波数与波间间隔留空，由 rhythmCalculator 按设备数与时长自动推导
  const waveOpt: WaveOption | undefined =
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
  } catch (err) {
    // 参数非法或脉冲波跨度超出执行时长，异常信息已通过 i18n 构建
    if (err instanceof CapacityError) {
      console.error('并发模拟参数异常', err.code, err.detail);
      alert(err.message);
    } else {
      console.error('并发模拟执行异常', err);
    }
    return false;
  }

  // 校验每个话题的内容数量 & 设备容量
  const insufficientTopics: string[] = [];
  for (let i = 0; i < topics.length; i++) {
    const topic = topics[i];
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


  return { resolveTimeRange, validateTopicDeviceTags, toTimestamp, resolveDurationMinutes, resolveCooldownSec, validateContentStrategy };
}
