// 【差分测试夹具】重构前 useEventManager.ts 的原样副本，仅供 eventManagerDiff.test.ts 对比；实测确认后可与该测试一并删除。
/* eslint-disable */
// @ts-nocheck
/**
 * Timeline Scheme B — 事件管理 Composable
 *
 * 将 multi-track-timeline 组件的所有事件生命周期管理函数提取为独立 composable，
 * 涵盖事件的创建、编辑、删除、复制、剪切、粘贴、暂停、启用、终止、撤销、重做、
 * 锁定/解锁等完整操作。
 *
 * 通过依赖注入接收所有必要的响应式状态和 composable 实例。
 *
 * @module multi-track-timeline/composables/useEventManager
 */
import type { ComputedRef, Ref } from 'vue';
import { storeToRefs } from 'pinia';

import { ElMessage } from 'element-plus';

import { alert, confirm } from '@vben/common-ui';

import { $t } from '@vben/locales';
import { formatDateTime } from '#/utils/date';
import { useDispatchTaskStore } from '#/store';
import {
  addDispatchEventApi,
  batchOperationEventsApi,
  continueDispatchEventApi,
  deleteDispatchEventApi,
  dispatchEventTerminatedApi,
  getDispatchEventListApi,
  stopDispatchStopEventApi,
  updateDispatchEventApi,
} from '#/api';

import { FIVE_MIN_MS } from '../constants';
import type { ScaleConfig, TimelineEvent, TrackInfo } from '../types';
import {
  dateToTimestamp,
  isEventEditable,
  isEventExpired,
  isEventRunning,
} from '../utils';

/**
 * 抽屉上下文接口
 *
 * 传递给 EventFormDrawer 使用，描述当前对话框的操作模式与目标。
 */
export interface DialogContext {
  /** 操作模式 */
  mode: 'createEvent' | 'editEvent' | 'createSub' | 'editSub';
  /** 目标事件 ID（编辑模式） */
  eventId?: string;
  /** 父事件 ID（子事件模式） */
  parentId?: string;
  /** 创建模式下的目标轨道 ID */
  targetTrackId?: number;
}

export function useEventManager(
  events: Ref<TimelineEvent[]>,
  emit: (event: 'update:events', ...args: any[]) => void,
  emitSelect: (event: 'select', eventId: string | null) => void,
  selectedEventId: Ref<string | null>,
  selectedEventIds: Ref<Set<string>>,
  copiedEvent: Ref<(Partial<TimelineEvent> & { duration: number }) | null>,
  cutEventId: Ref<string | null>,
  clickState: {
    resetToSingleMode: (id: string | null) => void;
    getOperationMode: () => 'single' | 'batch';
    isInBatchMode: () => boolean;
    getBatchEventIds: () => Set<string>;
  },
  history: {
    pushSnapshot: (events: TimelineEvent[]) => void;
    undo: (current: TimelineEvent[]) => TimelineEvent[] | null;
    redo: (current: TimelineEvent[]) => TimelineEvent[] | null;
    canUndo: Readonly<Ref<boolean>>;
    canRedo: Readonly<Ref<boolean>>;
  },
  trackManager: {
    tracks: Ref<TrackInfo[]>;
    getTrackY: (tid: number) => number;
    getTrackAtY: (my: number) => number | null;
    addTrack: (insertBefore: boolean) => TrackInfo | null;
    renumberTracks: (emitUpdate: (events: TimelineEvent[]) => void) => void;
    trackLimitReached: Ref<boolean>;
    getTrackAreaH: (pending: boolean) => number;
  },
  eventDrawerApi: {
    setData: (data: any) => { open: () => void };
    open: () => void;
    close: () => void;
  },
  scaleConfig: Ref<ScaleConfig>,
  xToTime: (
    x: number,
    panOffset?: number,
    baseTime?: number,
    sc?: ScaleConfig,
  ) => number,
  timeToX: (
    t: number,
    panOffset?: number,
    baseTime?: number,
    sc?: ScaleConfig,
  ) => number,
  colors: Ref<{ subEventDefault: string; [key: string]: any }>,
  scheduleRender: () => void,
  isEditMode: Ref<boolean>,
  panOffset: Ref<number>,
  startTime: number,
  cm: {
    visible: boolean;
    x: number;
    y: number;
    evId: string;
    isSub: boolean;
    createMode: boolean;
    eventStatus: string;
    clickTime: number;
  },
  clMenu: () => void,
  isLocked: Ref<boolean>,
  hasSelection: ComputedRef<boolean>,
  hasCopied: ComputedRef<boolean>,
  projectId: Ref<string | null>,
  maxTracks: number | null,
) {
  const dispatchStore = useDispatchTaskStore();
  // ====== API 调用辅助函数 ======

  /**
   * 将 TimelineEvent 的本地字段映射为后端 API payload 格式
   *
   * 字段映射: trackId→track（排除 trackId 避免冗余）,
   * deviceRange, frequencyOption→operationFrequency, executeCycle
   */
  function toApiPayload(ev: TimelineEvent): Record<string, any> {
    const { trackId, ...rest } = ev;
    return {
      ...rest,
      track: trackId,
      projectId: projectId.value,
      startTime: formatDateTime(rest.startTime),
      endTime: formatDateTime(rest.endTime),
    };
  }

  /**
   * 将后端返回的事件时间字段从字符串转为毫秒时间戳
   */
  function normalizeEventTimes(ev: any): any {
    const normalized = { ...ev };
    // 后端返回 track（字符串），前端使用 trackId（数字）
    if ('track' in normalized) {
      normalized.trackId = Number(normalized.track);
      delete normalized.track;
    }
    // 确保 trackId 为数字类型
    if (typeof normalized.trackId === 'string') {
      normalized.trackId = Number(normalized.trackId);
    }
    for (const key of ['startTime', 'endTime']) {
      const val = normalized[key];
      if (typeof val === 'string') {
        const ts = new Date(val).getTime();
        normalized[key] = isNaN(ts) ? val : ts;
      }
    }
    return normalized;
  }

  /**
   * 从后端获取最新事件列表并 emit 更新
   *
   * 用于新增/编辑完成后刷新本地数据，避免手动拼接导致数据不一致。
   */
  async function fetchAndEmitFreshEvents() {
    const pid = projectId.value;
    if (!pid) return;
    try {
      const res = await getDispatchEventListApi({ projectId: pid });
      const rawEvents: any[] = res.data ?? [];
      const freshEvents = rawEvents.map(normalizeEventTimes);
      // 设置跳过标志：新增/编辑已调用单独 API，emit 不应再触发全量推送
      dispatchStore.skipNextBatchSync = true;
      emit('update:events', freshEvents);
    } catch (_) {
      // 获取失败静默处理
    }
  }

  // ====== 剪切/复制辅助 ======

  /** 若目标事件为剪切态，先还原再执行后续操作 */
  function restoreIfCut(eventId: string) {
    if (cutEventId.value === eventId) {
      cutEventId.value = null;
      scheduleRender();
    }
  }

  /** 清除已复制的事件信息 */
  function clearCopiedEvent() {
    copiedEvent.value = null;
  }

  // ====== 复制 ======

  /** 复制当前选中事件（保留除 eventId 外的全部字段） */
  function copySelectedEvent() {
    const selectedEv = events.value.find(
      (e) => e.eventId === selectedEventId.value,
    );
    if (!selectedEv) return;
    const { eventId: _eid, ...rest } = selectedEv;
    copiedEvent.value = {
      ...rest,
      duration: selectedEv.endTime - selectedEv.startTime,
    };
    ElMessage.success($t('multiTrackTimeline.eventCopied'));
    clMenu();
  }

  /** 复制指定事件（右键菜单调用，保留除 eventId 外的全部字段） */
  function copyEventById(eventId: string) {
    restoreIfCut(eventId);
    const ev = events.value.find((e) => e.eventId === eventId);
    if (!ev) return;
    const { eventId: _eid, ...rest } = ev;
    copiedEvent.value = {
      ...rest,
      duration: ev.endTime - ev.startTime,
    };
    ElMessage.success($t('multiTrackTimeline.eventCopied'));
    clMenu();
  }

  // ====== 剪切 ======

  /** 剪切事件：标记为幽灵态（保留除 eventId 外的全部字段） */
  function cutEvent(eventId: string) {
    const ev = events.value.find((e) => e.eventId === eventId);
    if (!ev) return;
    const { eventId: _eid, ...rest } = ev;
    copiedEvent.value = {
      ...rest,
      duration: ev.endTime - ev.startTime,
    };
    cutEventId.value = eventId;
    scheduleRender();
    ElMessage.success($t('multiTrackTimeline.eventCut'));
    clMenu();
  }

  // ====== 粘贴 ======

  /** 粘贴已复制/剪切的事件 */
  async function pasteEvent() {
    if (!copiedEvent.value) return;
    // 优先使用 onCanvasCM 存储的时间戳，避免因 startTime 变化导致重新计算偏差
    const clickTime =
      cm.clickTime > 0
        ? cm.clickTime
        : xToTime(cm.x, panOffset.value, startTime);
    const NOW = Date.now();
    if (!isEditMode.value && clickTime < NOW) {
      alert($t('multiTrackTimeline.cannotCreateInPast'));
      clMenu();
      return;
    }
    let targetTrackId =
      trackManager.getTrackAtY(cm.y) ??
      trackManager.tracks.value[
        Math.floor((trackManager.tracks.value.length - 1) / 2)
      ]?.id ??
      0;

    const pastedStart = clickTime;
    const pastedEnd = clickTime + copiedEvent.value.duration;
    const trackPeers = events.value.filter(
      (e) =>
        e.trackId === targetTrackId &&
        !e.parentId &&
        e.eventId !== cutEventId.value,
    );
    const hasConflict = trackPeers.some(
      (e) => pastedStart < e.endTime && pastedEnd > e.startTime,
    );
    if (hasConflict) {
      // 自动寻找无冲突的可用轨道（与新增/编辑逻辑一致）
      let foundTrack: number | null = null;
      const existingTrackIds = new Set(
        trackManager.tracks.value.map((t) => t.id),
      );
      for (const tid of existingTrackIds) {
        if (tid === targetTrackId) continue;
        const otherPeers = events.value.filter(
          (e) =>
            e.trackId === tid && !e.parentId && e.eventId !== cutEventId.value,
        );
        if (
          !otherPeers.some(
            (e) => pastedStart <= e.endTime && pastedEnd >= e.startTime,
          )
        ) {
          foundTrack = tid;
          break;
        }
      }
      // 所有现有轨道均冲突 → 尝试自动新增轨道
      if (foundTrack === null) {
        if (maxTracks === null || existingTrackIds.size < maxTracks) {
          const newTrack = trackManager.addTrack(false);
          if (newTrack) {
            foundTrack = newTrack.id;
          }
        }
      }
      // 已达最大轨道数，无法新增轨道 → 提示用户
      if (foundTrack === null) {
        alert(
          $t('multiTrackTimeline.maxTracksReachedAdjustTime', { maxTracks }),
        );
        clMenu();
        return;
      }
      targetTrackId = foundTrack;
    }

    const newEventId = `ev-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`;
    // 展开复制事件的全部字段（除 eventId 外），覆盖计算字段
    const { duration: pastedDuration, ...allCopiedFields } = copiedEvent.value;
    const pastedEvent: TimelineEvent = {
      ...(allCopiedFields as any),
      eventId: newEventId,
      trackId: targetTrackId,
      startTime: clickTime,
      endTime: clickTime + pastedDuration,
      status: 'NOT_STARTED' as const,
    };
    const cid = cutEventId.value;
    cutEventId.value = null;
    copiedEvent.value = null;
    const filtered = cid
      ? events.value.filter((e) => e.eventId !== cid && e.parentId !== cid)
      : events.value;
    history.pushSnapshot([...events.value]);

    if (cid) {
      // 剪切-粘贴：走全量推送接口（emit → batchUpdateTimelineEvents）
      emit('update:events', [...filtered, pastedEvent]);
    } else {
      // 复制-粘贴：走新增事件逻辑，跳过全量推送
      dispatchStore.skipNextBatchSync = true;
      if (projectId.value) {
        // 构建不含 eventId 的 payload（复制时 eventId 不传递给后端）
        const { eventId: _evId, ...rest } = toApiPayload(pastedEvent);
        try {
          let res = await addDispatchEventApi(rest);
          emit('update:events', [
            ...filtered,
            { ...pastedEvent, eventId: res.data?.eventId },
          ]);
          fetchAndEmitFreshEvents();
        } catch (error) {
          console.error(error);
        }
      }
    }
    clickState.resetToSingleMode(newEventId);
    scheduleRender();
    ElMessage.success($t('multiTrackTimeline.eventPasted'));
    clMenu();
  }

  // ====== 对话框确认 ======

  /** 处理对话框确认（统一转换 Date → timestamp + 校验） */
  function handleDialogConfirm(values: {
    eventName: string;
    startTime?: string;
    endTime?: string;
  }) {
    const startTime = values.startTime ?? '';
    const endTime = values.endTime ?? '';
    return {
      ns: dateToTimestamp(startTime),
      ne: dateToTimestamp(endTime),
    };
  }

  /**
   * 统一的事件确认方法
   *
   * 收拢所有对话框的回调逻辑，根据 mode 和 context 执行不同的校验与操作。
   */
  async function confirmEvent(
    values: {
      eventName: string;
      startTime?: string;
      endTime?: string;
      [key: string]: any;
    },
    mode: DialogContext['mode'],
    context: DialogContext,
  ): Promise<boolean> {
    const { ns, ne } = handleDialogConfirm(values);
    if (isNaN(ns) || isNaN(ne) || ns >= ne) {
      alert($t('multiTrackTimeline.invalidTimeFormat'));
      return false;
    }
    const NOW = Date.now();

    // ====== 子事件模式 ======
    if (mode === 'createSub' || mode === 'editSub') {
      const parentId = context.parentId ?? context.eventId;
      const parent = events.value.find((e) => e.eventId === parentId);
      if (!parent) {
        alert($t('multiTrackTimeline.parentEventNotFound'));
        return false;
      }
      if (
        Math.floor(ns / 60000) < Math.floor(parent.startTime / 60000) ||
        Math.floor(ne / 60000) > Math.floor(parent.endTime / 60000)
      ) {
        alert($t('multiTrackTimeline.subEventMustBeWithinParent'));
        return false;
      }
      const siblings = events.value.filter(
        (e) => e.parentId === parent.eventId && e.eventId !== context.eventId,
      );
      if (siblings.some((e) => ns < e.endTime && ne > e.startTime)) {
        alert($t('multiTrackTimeline.subEventTimeOverlap'));
        return false;
      }
      const lb =
        values.eventName.trim() ||
        $t('multiTrackTimeline.defaultSubEventLabel');
      if (context.eventId) {
        const ev = events.value.find((e) => e.eventId === context.eventId);
        if (ev) {
          history.pushSnapshot([...events.value]);
          ev.eventName = lb;
          ev.startTime = ns;
          ev.endTime = ne;
        }
      } else {
        history.pushSnapshot([...events.value]);
        emit('update:events', [
          ...events.value,
          {
            eventId: `sub-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
            trackId: parent.trackId,
            startTime: ns,
            endTime: ne,
            eventName: lb,
            color: colors.value.subEventDefault,
            parentId: parent.eventId,
            status: 'NOT_STARTED' as const,
          },
        ]);
      }
      return true;
    }

    // ====== 主事件模式 ======
    const eventStatus =
      mode === 'editEvent'
        ? (events.value.find((e) => e.eventId === context.eventId)
            ?.eventStatus ?? 'NOT_STARTED')
        : 'NOT_STARTED';

    // 仅 "待执行" 状态 + 非编辑模式时，检查开始时间是否在过去
    if (!isEditMode.value && eventStatus === 'NOT_STARTED' && ns + 3000 < NOW) {
      alert($t('multiTrackTimeline.cannotCreateEditInPast'));
      return false;
    }

    // 非 "待执行" 状态 + 非编辑模式时，仅检查结束时间是否在未来
    if (!isEditMode.value && eventStatus !== 'NOT_STARTED' && ne <= NOW) {
      alert($t('multiTrackTimeline.endTimeMustBeInFuture'));
      return false;
    }

    if (mode === 'editEvent') {
      const ev = events.value.find((e) => e.eventId === context.eventId);
      if (!ev) {
        alert($t('multiTrackTimeline.eventNotFound'));
        return false;
      }
      // 检查当前轨道是否存在时间冲突
      const currentPeers = events.value.filter(
        (e) =>
          e.trackId === ev.trackId && !e.parentId && e.eventId !== ev.eventId,
      );
      if (currentPeers.some((e) => ns <= e.endTime && ne >= e.startTime)) {
        // 自动寻找无冲突的可用轨道
        let foundTrack: number | null = null;
        const existingTrackIds = new Set(
          trackManager.tracks.value.map((t: TrackInfo) => t.id),
        );
        for (const tid of existingTrackIds) {
          if (tid === ev.trackId) continue;
          const otherPeers = events.value.filter(
            (e) => e.trackId === tid && !e.parentId,
          );
          if (!otherPeers.some((e) => ns <= e.endTime && ne >= e.startTime)) {
            foundTrack = tid;
            break;
          }
        }
        if (foundTrack === null) {
          // 所有现有轨道均冲突 → 尝试自动新增轨道
          if (maxTracks === null || existingTrackIds.size < maxTracks) {
            const newTrack = trackManager.addTrack(false); // 在最底部新增轨道
            if (newTrack) {
              foundTrack = newTrack.id;
            }
          }
        }
        if (foundTrack === null) {
          // 已达最大轨道数，无法新增轨道
          alert(
            $t('multiTrackTimeline.maxTracksReachedAdjustTime', { maxTracks }),
          );
          return false;
        }
        // 将事件及其子事件迁移到新轨道
        ev.trackId = foundTrack;
        for (const child of events.value) {
          if (child.parentId === ev.eventId) {
            child.trackId = foundTrack;
          }
        }
      }
      history.pushSnapshot([...events.value]);

      // 排除特殊字段后，剩余表单字段整体合并到事件对象
      const {
        eventName,
        executeTimeRange,
        startTime: _st,
        endTime: _et,
        ...formData
      } = values;
      Object.assign(ev, formData);
      ev.eventName =
        eventName.trim() || $t('multiTrackTimeline.defaultEventLabel');
      ev.startTime = ns;
      ev.endTime = ne;

      // 编辑事件：调用单条更新 API，不走全量推送
      if (projectId.value) {
        try {
          // 取消可能存在的拖拽批量推送定时器，避免覆盖本次编辑结果
          dispatchStore.cancelPendingBatchSync();
          await updateDispatchEventApi(toApiPayload(ev));
          await fetchAndEmitFreshEvents();
        } catch {
          // API 异常时不关闭弹窗
          return false;
        }
      } else {
        emit('update:events', [...events.value]);
      }
      return true;
    }

    // mode === 'createEvent'
    let targetTrackId = context.targetTrackId ?? 0;
    // 检查默认轨道是否存在时间冲突
    const defaultPeers = events.value.filter(
      (e) => e.trackId === targetTrackId && !e.parentId,
    );
    if (defaultPeers.some((e) => ns <= e.endTime && ne >= e.startTime)) {
      // 自动寻找无冲突的可用轨道
      let foundTrack: number | null = null;
      const existingTrackIds = new Set(
        trackManager.tracks.value.map((t: TrackInfo) => t.id),
      );
      for (const tid of existingTrackIds) {
        if (tid === targetTrackId) continue;
        const otherPeers = events.value.filter(
          (e) => e.trackId === tid && !e.parentId,
        );
        if (!otherPeers.some((e) => ns <= e.endTime && ne >= e.startTime)) {
          foundTrack = tid;
          break;
        }
      }
      if (foundTrack === null) {
        // 所有现有轨道均冲突 → 尝试自动新增轨道
        if (maxTracks === null || existingTrackIds.size < maxTracks) {
          const newTrack = trackManager.addTrack(false); // 在最底部新增轨道
          if (newTrack) {
            foundTrack = newTrack.id;
          }
        }
      }
      if (foundTrack === null) {
        // 已达最大轨道数，无法新增轨道
        alert(
          $t('multiTrackTimeline.maxTracksReachedAdjustTime', { maxTracks }),
        );
        return false;
      }
      targetTrackId = foundTrack;
    }
    const newEventId = `ev-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`;

    // 排除特殊字段后，剩余表单字段整体作为事件属性
    const {
      eventName,
      executeTimeRange,
      startTime: _st,
      endTime: _et,
      ...formData
    } = values;
    const newEvent: TimelineEvent = {
      eventId: newEventId,
      trackId: targetTrackId,
      startTime: ns,
      endTime: ne,
      status: 'NOT_STARTED' as const,
      eventName: eventName.trim() || $t('multiTrackTimeline.newEvent'),
      ...formData,
    };

    history.pushSnapshot([...events.value]);

    // 新增事件：调用单条新增 API，不走全量推送
    if (projectId.value) {
      try {
        // 取消可能存在的拖拽批量推送定时器，避免覆盖本次新增结果
        dispatchStore.cancelPendingBatchSync();
        await addDispatchEventApi(toApiPayload(newEvent));
        await fetchAndEmitFreshEvents();
      } catch {
        // API 异常时不关闭弹窗
        return false;
      }
    } else {
      emit('update:events', [...events.value, newEvent]);
    }

    clickState.resetToSingleMode(newEventId);
    return true;
  }

  // ====== 子事件对话框 ======

  function osDlg(parent: TimelineEvent, edit?: TimelineEvent) {
    // allowSubEvents 检查由父组件控制
    if (!isEditMode.value && isEventExpired(parent)) {
      alert($t('multiTrackTimeline.parentEventExpired'));
      return;
    }
    const NOW = Date.now();
    let s = edit?.startTime ?? parent.startTime;
    const dur = edit ? edit.endTime - edit.startTime : FIVE_MIN_MS;
    if (!edit && s < NOW) s = NOW;

    clickState.resetToSingleMode(edit?.eventId ?? parent.eventId);
    eventDrawerApi
      .setData({
        title: parent.parentId
          ? $t('multiTrackTimeline.editSubEvent')
          : edit
            ? $t('multiTrackTimeline.editSubEvent')
            : $t('multiTrackTimeline.addSubEvent'),
        initialName: edit?.eventName ?? '',
        initialStartTime: edit ? new Date(edit.startTime) : '',
        initialEndTime: edit ? new Date(edit.endTime) : new Date(s + dur),

        startTimeDisabled: !!(edit && edit.startTime <= NOW),
        dialogMode: (edit ? 'editSub' : 'createSub') as DialogContext['mode'],
        dialogContext: {
          eventId: edit?.eventId,
          parentId: parent.eventId,
        } as DialogContext,
      })
      .open();
    clMenu();
  }

  // ====== 编辑主事件 ======

  function editEvent(ev: TimelineEvent) {
    restoreIfCut(ev.eventId);
    if (isLocked.value) {
      alert($t('multiTrackTimeline.lockedCannotEdit'));
      return;
    }
    if (!isEditMode.value && !isEventEditable(ev, isEditMode.value)) {
      alert($t('multiTrackTimeline.taskStartedNoEdit'));
      return;
    }
    clickState.resetToSingleMode(ev.eventId);
    eventDrawerApi
      .setData({
        title: $t('multiTrackTimeline.editEvent'),
        initialName: ev.eventName,
        initialStartTime: new Date(ev.startTime),
        initialEndTime: new Date(ev.endTime),
        dialogMode: 'editEvent' as DialogContext['mode'],
        dialogContext: { eventId: ev.eventId } as DialogContext,
        // 传入完整事件对象用于表单回显（表单 section 会自动忽略无关字段）
        initialData: { ...ev },
        taskCategory: ev.taskCategory || '',
      })
      .open();
    clMenu();
  }

  // ====== 创建事件对话框 ======

  /** 创建事件 */
  function openCreateDlg(opts?: { time?: number; trackId?: number }) {
    if (isLocked.value) {
      alert($t('multiTrackTimeline.lockedCannotCreate'));
      return;
    }
    if (!projectId.value) {
      alert($t('multiTrackTimeline.pleaseSelectProjectFirst'));
      clMenu();
      return;
    }
    const NOW = Date.now();
    let clickTime: number = NOW;
    let targetTrackId: number;
    /** 是否从右键菜单触发（需要设置执行时间为 CUSTOM_TIME） */
    let isFromContextMenu = false;

    if (opts?.time !== undefined) {
      clickTime = opts.time;
      targetTrackId =
        opts.trackId ??
        trackManager.tracks.value[
          Math.floor((trackManager.tracks.value.length - 1) / 2)
        ]?.id ??
        0;
      isFromContextMenu = true;
    } else if (cm.visible && cm.createMode) {
      // 优先使用 onCanvasCM 中存储的时间戳，避免因 startTime 变化导致重新计算偏差
      clickTime =
        cm.clickTime > 0
          ? cm.clickTime
          : xToTime(cm.x, panOffset.value, startTime);
      const hitTrack = trackManager.getTrackAtY(cm.y);
      targetTrackId =
        hitTrack ??
        trackManager.tracks.value[
          Math.floor((trackManager.tracks.value.length - 1) / 2)
        ]?.id ??
        0;
      isFromContextMenu = true;
    } else {
      targetTrackId =
        trackManager.tracks.value[
          Math.floor((trackManager.tracks.value.length - 1) / 2)
        ]?.id ?? 0;
    }

    if (!isEditMode.value && !isFromContextMenu && clickTime < NOW) {
      clickTime = 0; // 按钮新增不限制时间
    }
    if (!isEditMode.value && isFromContextMenu && clickTime < NOW) {
      alert($t('multiTrackTimeline.cannotCreateInPast'));
      clMenu();
      return;
    }

    let defaultVal: Record<string, any> = {
      title: $t('multiTrackTimeline.createEvent'),
      initialName: '',
      initialStartTime: null,
      initialEndTime: null,
      dialogMode: 'createEvent' as DialogContext['mode'],
      dialogContext: {
        targetTrackId,
      } as DialogContext,
      isFromContextMenu,
    };

    if (isFromContextMenu && clickTime) {
      defaultVal.initialStartTime = new Date(clickTime) as any;
      defaultVal.initialEndTime = new Date(clickTime + FIVE_MIN_MS) as any;
    }
    eventDrawerApi.setData(defaultVal).open();
    clMenu();
  }

  // ====== 一键清空 ======

  function clearAllEvents() {
    if (isLocked.value) {
      alert($t('multiTrackTimeline.lockedCannotClear'));
      return;
    }
    confirm({
      title: $t('multiTrackTimeline.clearAllConfirmTitle'),
      content: $t('multiTrackTimeline.clearAllConfirmContent'),
    })
      .then(() => {
        history.pushSnapshot([...events.value]);
        emit('update:events', []);
        clickState.resetToSingleMode(null);
        scheduleRender();
      })
      .catch(() => {
        // 用户取消
      });
  }

  // ====== 暂停 / 启用 ======

  function pauseEvents(eventIds: string[]) {
    if (isLocked.value) return;
    const ids = new Set(eventIds);
    let changed = false;
    for (const ev of events.value) {
      if (!ids.has(ev.eventId)) continue;
      if (ev.eventStatus === 'CANCELLED') continue;
      if (!isEditMode.value && isEventExpired(ev)) continue;
      ev.eventStatus = 'PAUSED';
      changed = true;
    }
    if (changed) {
      // 调用专用暂停接口
      for (const id of ids) {
        stopDispatchStopEventApi({ eventId: id }).catch(() => {});
      }
      history.pushSnapshot([...events.value]);
      emit('update:events', [...events.value]);
      scheduleRender();
    }
  }

  function pauseEvent(eventId: string) {
    restoreIfCut(eventId);
    pauseEvents([eventId]);
  }

  function enableEvent(eventId: string) {
    restoreIfCut(eventId);
    if (isLocked.value) return;
    const ev = events.value.find((e) => e.eventId === eventId);
    if (!ev) return;
    ev.eventStatus = 'NOT_STARTED';
    // 调用专用启用接口
    continueDispatchEventApi({ eventId }).catch(() => {});
    history.pushSnapshot([...events.value]);
    emit('update:events', [...events.value]);
    scheduleRender();
  }

  // ====== 终止 ======

  function terminateEvent(eventId: string) {
    restoreIfCut(eventId);
    if (isLocked.value) return;
    const ev = events.value.find((e) => e.eventId === eventId);
    if (!ev) return;
    ev.eventStatus = 'CANCELLED'; // 调用专用终止接口
    dispatchEventTerminatedApi({ eventId }).catch(() => {});
    history.pushSnapshot([...events.value]);
    emit('update:events', [...events.value]);
    scheduleRender();
    clMenu();
  }

  // ====== 删除 ======

  /**
   * 删除事件（含二次确认）
   *
   * 删除前弹出确认对话框，显示事件名称和操作后果。
   * 若被删除事件存在子事件（parentId === evId），追加子事件连带删除的警告文案。
   * 批量删除模式自动识别 selectedEventIds，显示删除数量。
   *
   * @param evId - 要删除的事件 ID（右键菜单触发）
   */
  function deleteEvent(evId: string) {
    restoreIfCut(evId);
    const ev = events.value.find((e) => e.eventId === evId);
    if (!ev) return;
    if (!isEditMode.value && isEventRunning(ev)) {
      alert($t('multiTrackTimeline.cannotDeleteInProgress'));
      return;
    }

    const isInMultiSel =
      selectedEventIds.value.has(evId) && selectedEventIds.value.size > 1;

    // 批量删除模式：校验所有选中事件均为 NOT_STARTED 状态
    if (isInMultiSel && !isEditMode.value) {
      const nonIdleIds = [...selectedEventIds.value].filter((id) => {
        const e = events.value.find((evt) => evt.eventId === id);
        return e && e.eventStatus !== 'NOT_STARTED';
      });
      if (nonIdleIds.length > 0) {
        alert($t('multiTrackTimeline.onlyNotStartedCanDelete'));
        return;
      }
    }

    // 构建确认对话框文案
    let confirmTitle: string;
    let confirmContent: string;

    if (isInMultiSel) {
      const count = selectedEventIds.value.size;
      confirmTitle = $t('multiTrackTimeline.deleteHint');

      // 检测批量选中事件中是否有子事件牵连
      const childCount = events.value.filter(
        (e) => e.parentId && selectedEventIds.value.has(e.parentId),
      ).length;
      confirmContent =
        childCount > 0
          ? $t('multiTrackTimeline.childEventsWillBeDeleted')
          : $t('multiTrackTimeline.deleteSelectedEvents', { count });
    } else {
      confirmTitle = $t('multiTrackTimeline.deleteHint');

      // 检测该事件是否有子事件
      const hasChildren = events.value.some((e) => e.parentId === evId);
      confirmContent = hasChildren
        ? $t('multiTrackTimeline.childEventsWillBeDeleted')
        : $t('multiTrackTimeline.deleteEventConfirm', { name: ev.eventName });
    }

    confirm({
      title: confirmTitle,
      content: confirmContent,
    })
      .then(() => {
        const idsToDelete = isInMultiSel
          ? new Set(selectedEventIds.value)
          : new Set([evId]);

        const filtered = events.value.filter(
          (e) =>
            !idsToDelete.has(e.eventId) && !idsToDelete.has(e.parentId ?? ''),
        );
        history.pushSnapshot([...events.value]);

        // 调用单条删除 API（不走全量推送）
        for (const id of idsToDelete) {
          deleteDispatchEventApi({ eventId: id }).catch(() => {});
        }

        emit('update:events', filtered);

        clickState.resetToSingleMode(null);
        clMenu();
      })
      .catch(() => {
        // 用户取消 — 不做任何操作，保留当前数据
        clMenu();
      });
  }

  // ====== 撤销 / 重做 ======

  function undo() {
    const restored = history.undo(events.value);
    if (restored === null) {
      ElMessage.warning($t('multiTrackTimeline.noOperationRecords'));
      return;
    }
    emit('update:events', restored);
    clickState.resetToSingleMode(null);
    scheduleRender();
  }

  function redo() {
    const restored = history.redo(events.value);
    if (restored === null) {
      ElMessage.warning($t('multiTrackTimeline.noOperationRecords'));
      return;
    }
    emit('update:events', restored);
    clickState.resetToSingleMode(null);
    scheduleRender();
  }

  // ====== 锁定 / 解锁 ======

  function lock() {
    isLocked.value = true;
    scheduleRender();
  }

  function unlock() {
    isLocked.value = false;
    scheduleRender();
  }

  return {
    // 事件操作
    restoreIfCut,
    clearCopiedEvent,
    copySelectedEvent,
    copyEventById,
    cutEvent,
    pasteEvent,
    confirmEvent,
    handleDialogConfirm,
    osDlg,
    editEvent,
    openCreateDlg,
    clearAllEvents,
    pauseEvents,
    pauseEvent,
    enableEvent,
    terminateEvent,
    deleteEvent,
    undo,
    redo,
    lock,
    unlock,
    // 状态
    isLocked,
    canUndo: history.canUndo,
    canRedo: history.canRedo,
  };
}
