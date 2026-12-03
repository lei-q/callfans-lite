// 【差分测试夹具】重构前 useDragInteraction.ts 的原样副本，仅供 dragDiff.test.ts 对比；实测确认后可与该测试一并删除。
/* eslint-disable */
// @ts-nocheck
/**
 * Timeline Scheme B — 拖拽交互状态机 Composable
 *
 * 管理所有的 pointer 事件和拖拽交互逻辑，包含完整的状态机：
 * idle → pan / drag-body / drag-left / drag-right → idle
 *
 * 负责处理事件拖拽移动、拉伸调整、跨轨道迁移、冲突检测反馈、
 * 子事件同步更新以及完成时的智能吸附和回弹逻辑。
 *
 * @module multi-track-timeline/composables/useDragInteraction
 */
import { $t } from '@vben/locales';

import { ElMessage, ElMessageBox } from 'element-plus';

import { LAYOUT, MIN_EVENT_MS, TRACK_ADD_MAX_MARGIN } from '../constants';
import type { BatchConflictInfo, PS, ScaleConfig, TimelineEvent, TrackInfo } from '../types';
import { evHit, htl, isEventExpired, isEventRunning } from '../utils';

// Type-only imports
import type { ComputedRef, Ref } from 'vue';
import { h } from 'vue';

// Click state type import
import type { useClickInteraction } from '../composables/useClickInteraction';

/**
 * 拖拽交互状态机 composable
 */
export function useDragInteraction(
  events: Ref<TimelineEvent[]>,
  selectedEventId: Ref<string | null>,
  selectedEventIds: Ref<Set<string>>,
  emitSelect: (id: string | null) => void,
  emitUpdateEvents: (events: TimelineEvent[], isDragUpdate?: boolean) => void,
  // From useTimelineScale
  scaleConfig: ComputedRef<ScaleConfig>,
  timeToX: (t: number, sc?: ScaleConfig) => number,
  _xToTime: (x: number, sc?: ScaleConfig) => number,
  dxToMs: (dx: number) => number,
  getTickIntervals: () => { majorMs: number; minorMs: number },
  // From useTrackManager
  tracks: Ref<TrackInfo[]>,
  getTrackY: (tid: number) => number,
  getTrackAtY: (my: number) => number | null,
  addTrack: (insertBefore: boolean) => TrackInfo | null,
  renumberTracks: (emit: (e: TimelineEvent[]) => void) => void,
  // From useEventOverlap
  snapOverlap: (
    ev: TimelineEvent,
    tid: number,
    originalStartTime?: number,
  ) => number | null,
  snapSubOverlap: (
    ev: TimelineEvent,
    siblings: TimelineEvent[],
    originalStartTime?: number,
  ) => number | null,
  detectConflicts: (ev: TimelineEvent, tid: number) => string[],
  resolveOverlaps: (ev: TimelineEvent, tid: number) => number,
  detectBatchConflicts: (
    selectedEvents: TimelineEvent[],
    allEvents: TimelineEvent[],
  ) => BatchConflictInfo[],
  // Callbacks
  scheduleRender: () => void,
  showRevertMsg: (msg: string, conflictInfos?: BatchConflictInfo[]) => void,
  // Canvas ref for cursor
  canvasRef: Ref<HTMLCanvasElement | null>,
  // Click interaction state (from useClickInteraction composable)
  clickState: ReturnType<typeof useClickInteraction>,
  trackLimitReached?: Ref<boolean>,
  // 编辑模式：true 时跳过所有时间守卫（允许操作进行中/已过期事件，不触发 NOW 保护）
  isEditMode?: Ref<boolean>,
  // 操作历史回调：在拖拽开始前捕获状态快照
  onBeforeCommit?: (events: TimelineEvent[]) => void,
  // 项目时间窗边界（用于限制拖拽不超出项目范围）
  timeWindowStart?: Ref<number>,
  timeWindowEnd?: Ref<number>,
  // 取消待执行的批量同步（用于拖拽确认弹窗期间阻止后端同步）
  cancelPendingSync?: () => void,
) {
  // ====== 交互状态变量 ======

  /** Pixels from canvas edge that trigger auto-pan during drag */
  const AUTO_PAN_ZONE = 60;
  /** Pixels per frame to shift panOffset during auto-pan */
  const AUTO_PAN_SPEED = 8;

  /** 自动滚动方向：null=不滚动, -1=左, 1=右 */
  let autoPanDir: -1 | 1 | null = null;
  /** 自动滚动 RAF ID */
  let autoPanRafId: number | null = null;
  /** 自动滚动时最近的鼠标 X 坐标（用于判断是否仍在边缘区域） */
  let autoPanMx = 0;
  /** 自动滚动时最近的 canvas 宽度 */
  let autoPanCw = 0;
  /** 当前 panOffset 引用（由 onPM 更新，供 RAF loop 使用） */
  let panRef: Ref<number> | null = null;

  /** 停止自动滚动 RAF 循环 */
  function stopAutoPan() {
    if (autoPanRafId !== null) {
      cancelAnimationFrame(autoPanRafId);
      autoPanRafId = null;
    }
    autoPanDir = null;
  }

  /**
   * 启动自动滚动 RAF 循环
   *
   * 在 pointermove 中发现鼠标处于边缘区域时调用。
   * 使用独立的 requestAnimationFrame 循环持续驱动 panOffset，
   * 不依赖 pointermove 事件频率，保证鼠标静止在边缘时仍持续滚动。
   * 每次循环检测鼠标是否仍在边缘区域，离开或拖拽结束时自动停止。
   */
  function startAutoPan(dir: -1 | 1, mx: number, canvasW: number) {
    autoPanDir = dir;
    autoPanMx = mx;
    autoPanCw = canvasW;
    if (autoPanRafId !== null) return; // already running

    function loop() {
      if (autoPanDir === null || !panRef) return;
      // 检查是否仍在边缘区域（用户可能已移开鼠标）
      const stillInZone =
        autoPanDir === -1
          ? autoPanMx < AUTO_PAN_ZONE
          : autoPanMx > autoPanCw - AUTO_PAN_ZONE;
      if (!stillInZone || ps === 'idle') {
        stopAutoPan();
        return;
      }
      // ① 滚动视口
      panRef.value += autoPanDir * AUTO_PAN_SPEED;
      // ② 同步推进事件时间，使事件跟随视口保持在光标下方
      //    视口右移 → dgSX 左移 → dx 变大 → updateBD 推后事件时间
      dgSX -= autoPanDir * AUTO_PAN_SPEED;
      if (ps === 'drag-body') {
        updateBD(autoPanMx - dgSX);
        refreshCF();
      } else if (ps === 'drag-left') {
        updateLH(autoPanMx - dgSX);
        refreshCF();
      } else if (ps === 'drag-right') {
        updateRH(autoPanMx - dgSX);
        refreshCF();
      }
      // 检查是否已抵达项目时间窗边界，若是则停止该方向的自动滚动
      const ev = events.value.find((e) => e.eventId === dgId);
      if (ev) {
        if (
          autoPanDir === -1 &&
          !isNaN(timeWindowStart?.value ?? NaN) &&
          ev.startTime <= Date.now()
        ) {
          stopAutoPan();
          return;
        }
        if (
          autoPanDir === 1 &&
          !isNaN(timeWindowEnd?.value ?? NaN) &&
          ev.endTime >= timeWindowEnd.value
        ) {
          stopAutoPan();
          return;
        }
      }
      scheduleRender();
      autoPanRafId = requestAnimationFrame(loop);
    }
    autoPanRafId = requestAnimationFrame(loop);
  }

  /** 当前交互状态（ps = pointer state） */
  let ps: PS = 'idle';
  /** 当前拖拽操作的目标事件 ID */
  let dgId = '';
  /** pointerdown 的初始鼠标 X 坐标（用于计算 dx 偏移） */
  let dgSX = 0;
  /** 拖拽开始时事件的原始 startTime */
  let dgOS = 0;
  /** 拖拽开始时事件的原始 endTime */
  let dgOE = 0;
  /** 拖拽开始时事件所在的原始轨道 ID（用于跨轨道回滚判断） */
  let dgOrigTrackId = -1;
  /** pointerdown 时的原始平移偏移量（用于 pan 模式还原） */
  let poOO = 0;
  /** 跨轨道拖拽的目标轨道 ID（null = 未跨轨道，-1 = 在上方新建） */
  let ctt: number | null = null;
  /** 新建轨道的目标 Y 坐标（仅在 ctt === -1 时有效） */
  let nth: number | null = null;
  /** 当前检测到的冲突事件 ID 列表 */
  let cIds: string[] = [];
  /** 是否存在冲突（has any conflict） */
  let hac = false;
  /** 鼠标是否悬停在当前时间线上（near the now line） */
  let nlh = false;
  /** 鼠标是否悬停在有效开始边界线上 */
  let nearStartB = false;
  /** 鼠标是否悬停在有效结束边界线上 */
  let nearEndB = false;
  /** 父事件拖拽时子事件的原始 startTime 快照（用于回滚） */
  let dgChildStarts: Record<string, number> = {};
  /** 父事件拖拽时子事件的原始 endTime 快照（用于回滚） */
  let dgChildEnds: Record<string, number> = {};
  /** 批量选中事件的原始时间快照（用于冲突回滚） */
  let dgBatchOriginals: Map<string, { start: number; end: number }> = new Map();
  /** 拖拽前的事件状态快照（供 undo/redo 使用，仅在确认变更后提交） */
  let preDragSnapshot: TimelineEvent[] | null = null;
  /** pointerdown 时的 Y 坐标（用于计算跨轨道 Y 位移） */
  let dgStartMouseY = 0;
  /** 当前 pointermove 的鼠标 Y 坐标（由 updateCT 使用） */
  let dragMouseY = 0;
  /** 跨轨道拖拽时的浮动 Y 坐标（脱离轨道吸附，自由浮动） */
  let dragFloatY: number | null = null;
  /** 多选模式下是否尝试了 Y 轴拖动（用于松手后提示） */
  let yBlockMsg = false;
  /** Y轴吸附目标列表（所有在阈值内的匹配，用于渲染） */
  let snapTargets: { eventId: string; time: number; type: 'start' | 'end'; dragSide: 'start' | 'end' }[] = [];
  /** 本次拖拽中 startTime 是否曾被钳制到当前时间 */
  let startTimeWasClamped = false;
  /** 用户是否勾选了"不再提示"（当前页面会话有效） */
  let skipStartNowConfirm = false;

  // ====== pointerdown ======

  /**
   * pointerdown 事件处理器
   *
   * 根据鼠标命中区域决定进入哪种拖拽状态：
   * - 命中事件把手（left/right）：进入 drag-left 或 drag-right（伸缩调整）
   * - 命中事件主体（body）：进入 drag-body（移动事件）
   * - 未命中任何事件：进入 pan（平移时间轴视口）
   *
   * 支持 Ctrl+点击切换单个事件的批量选中状态。
   *
   * @param e - PointerEvent 原始事件对象
   * @param canvasRect - Canvas 元素的边界矩形（用于坐标转换）
   * @param panOffset - 当前平移偏移量（ref，pan 模式时直接操作）
   */
  function onPD(
    e: PointerEvent,
    canvasRect: DOMRect,
    panOffset: Ref<number>,
  ): void {
    const mx = e.clientX - canvasRect.left;
    const my = e.clientY - canvasRect.top;
    if (e.button === 2) return;

    // ====== Guard: 拖拽进行中拒绝所有新的点击操作 ======
    if (ps !== 'idle') {
      scheduleRender();
      return;
    }

    const hit = evHit(
      mx, my, events.value, scaleConfig.value, timeToX, getTrackY,
    );
    if (hit) {
      // ====== 命中事件 ======

      if (e.ctrlKey || e.metaKey) {
        // ====== Ctrl+点击 → Batch 模式 ======
        // 仅待执行（NOT_STARTED）状态的事件可被批量选中
        if ((hit.eventStatus ?? 'NOT_STARTED') !== 'NOT_STARTED') { scheduleRender(); return; }

        if (!clickState.isInBatchMode()) {
          // 首次进入 batch 模式：以当前事件为起点
          clickState.enterBatchMode(hit.eventId);
        } else {
          // 已在 batch 模式中 → toggle
          clickState.toggleBatchSelection(hit.eventId);
        }
        scheduleRender();
        return;
      }

      // ====== 普通点击 → 判断是否保持 batch 模式 ======
      // 如果点击的事件已在批量选中集合中，保持 batch 模式以便同步拖拽
      if (clickState.isInBatchMode() && selectedEventIds.value.has(hit.eventId)) {
        // 保持批量选中集合不变，仅更新主选中事件 ID
        selectedEventId.value = hit.eventId;
        emitSelect(hit.eventId);
      } else {
        clickState.resetToSingleMode(hit.eventId);
      }

      // 编辑模式下跳过时间守卫，允许操作所有事件
      if (!isEditMode?.value) {
        // 过期事件不允许任何交互
        if (isEventExpired(hit)) return;

        // 判定拖拽意图：把手拉伸 vs 主体移动
        const z = htl(mx, hit, timeToX);
        if (z === 'left') {
          // 进行中事件不允许调整开始时间
          if (isEventRunning(hit)) return;
          ps = 'drag-left';
        } else if (z === 'right') {
          ps = 'drag-right';  // 允许调整进行中事件的结束时间
        } else {
          // 进行中事件不允许整体移动
          if (isEventRunning(hit)) return;
          // 不立即设为 drag-body，等 onPM 检测到实际移动后再进入拖动状态
        }
      } else {
        // 编辑模式：允许所有拖拽操作
        const z = htl(mx, hit, timeToX);
        if (z === 'left') ps = 'drag-left';
        else if (z === 'right') ps = 'drag-right';
        // drag-body 同样等 onPM 检测实际移动
      }

      // ====== 批量拖拽状态校验：非编辑模式下仅允许拖拽 待执行 状态的事件 ======
      if (!isEditMode?.value && selectedEventIds.value.size > 1) {
        const nonIdle = events.value.filter(
          (e) => selectedEventIds.value.has(e.eventId) && !e.parentId && (e.eventStatus ?? 'NOT_STARTED') !== 'NOT_STARTED',
        );
        if (nonIdle.length > 0) {
          ElMessage.warning($t('multiTrackTimeline.batchDragOnlyNotStarted'));
          ps = 'idle';
          scheduleRender();
          return;
        }
      }

      // 保存拖拽起始快照（用于计算位移和回滚）
      dgId = hit.eventId;
      dgSX = mx;              // 初始 X 坐标
      dgOS = hit.startTime;   // 原始 startTime（用于 delta 计算）
      dgOE = hit.endTime;     // 原始 endTime
      dgOrigTrackId = hit.trackId;  // 原始轨道（跨轨道回滚用）
      dgStartMouseY = my;     // 初始 Y 坐标（跨轨道位移计算用）
      dragMouseY = my;
      dragFloatY = null;      // 初始化为无浮动（未跨轨道）
      cIds = [];               // 清空冲突列表
      hac = false;             // 清空冲突标记

      // 保存子事件时间快照（父事件拖拽时用于子事件同步回滚）
      dgChildStarts = {};
      dgChildEnds = {};
      if (!hit.parentId) {
        for (const ch of events.value) {
          if (ch.parentId === hit.eventId) {
            dgChildStarts[ch.eventId] = ch.startTime;
            dgChildEnds[ch.eventId] = ch.endTime;
          }
        }
      }

      // 保存批量选中事件的时间快照（多选冲突回滚用）
      dgBatchOriginals = new Map();
      if (selectedEventIds.value.size > 1) {
        for (const e of events.value) {
          if (selectedEventIds.value.has(e.eventId) && !e.parentId) {
            dgBatchOriginals.set(e.eventId, { start: e.startTime, end: e.endTime });
          }
        }
      }

      // 保存拖拽前的事件状态快照（供 undo/redo 使用，在 onPU 确认变更后提交）
      // 使用 JSON 深拷贝代替 structuredClone：Vue reactive Proxy 无法被 structuredClone 克隆
      preDragSnapshot = JSON.parse(JSON.stringify(events.value));
    } else {
      // ====== 未命中事件 → 进入平移（Pan）模式 ======
      ps = 'pan';
      poOO = panOffset.value;  // 记录平移前的偏移量
      dgSX = mx;
      // 点击空白区域 → 清除所有选中状态（包括批量多选）
      clickState.resetToSingleMode(null);
    }
  }

  // ====== pointermove ======

  /**
   * pointermove 事件处理器
   *
   * 根据当前交互状态（ps）执行不同的更新逻辑：
   * - idle：更新鼠标光标样式（resize/move/grab）
   * - pan：更新平移偏移量
   * - drag-body：调用 updateBD → updateCT → detectSnap → refreshCF
   * - drag-left / drag-right：调用对应的拉伸更新函数
   *
   * @param e - PointerEvent 原始事件对象
   * @param canvasRect - Canvas 元素边界矩形
   * @param panOffset - 平移偏移量 ref
   */
  function onPM(
    e: PointerEvent,
    canvasRect: DOMRect,
    panOffset: Ref<number>,
  ): void {
    const mx = e.clientX - canvasRect.left;
    const my = e.clientY - canvasRect.top;
    const dx = mx - dgSX;
    const nx = timeToX(Date.now());
    nlh = Math.abs(mx - nx) < 6;

    // 检测鼠标是否悬停在有效时间边界线上（阈值 8px）
    const startBv = timeWindowStart?.value;
    const endBv = timeWindowEnd?.value;
    nearStartB = !isNaN(startBv ?? NaN) && Math.abs(mx - timeToX(startBv!)) < 8;
    nearEndB = !isNaN(endBv ?? NaN) && Math.abs(mx - timeToX(endBv!)) < 8;

    if (ps === 'idle') {
      // 若有待处理拖拽（onPD 记录了命中但未设 ps），检测实际移动以启动拖拽
      if (dgId && Math.abs(dx) > 3) {
        ps = 'drag-body';
        // 不清空 dgId，直接进入下方 switch 的 drag-body 分支
      } else {
        const hit = evHit(
          mx, my, events.value, scaleConfig.value, timeToX, getTrackY,
        );
        let c = 'grab';  // 默认光标：准备抓取
        if (hit && (isEditMode?.value || !isEventExpired(hit))) {
          const z = htl(mx, hit, timeToX);
          // 根据命中区域和事件状态设置光标样式
          if (z === 'left') c = (!isEditMode?.value && isEventRunning(hit)) ? 'not-allowed' : 'w-resize';
          else if (z === 'right') c = 'e-resize';
          else c = (!isEditMode?.value && isEventRunning(hit)) ? 'grab' : 'move';
        }
        if (nlh) c = 'default';  // 悬停在当前时间线上时使用默认光标
        if (canvasRef.value) canvasRef.value.style.cursor = c;
        scheduleRender();
        return;
      }
    }

    // Get canvas width for auto-pan edge detection
    const canvasW = canvasRef.value?.getBoundingClientRect().width ?? 0;
    panRef = panOffset;

    /** 根据鼠标位置更新自动滚动状态 */
    function updateAutoPan() {
      autoPanMx = mx;
      autoPanCw = canvasW;
      if (canvasW <= 0) { stopAutoPan(); return; }
      if (mx < AUTO_PAN_ZONE) {
        if (autoPanDir !== -1) startAutoPan(-1, mx, canvasW);
      } else if (mx > canvasW - AUTO_PAN_ZONE) {
        if (autoPanDir !== 1) startAutoPan(1, mx, canvasW);
      } else {
        stopAutoPan();
      }
    }

    switch (ps) {
      case 'pan':
        panOffset.value = poOO - dx;
        scheduleRender();
        break;
      case 'drag-body':
        dragMouseY = my;
        updateBD(dx);
        updateCT(my);
        detectSnap();
        refreshCF();
        if (canvasRef.value) {
          canvasRef.value.style.cursor = trackLimitReached?.value ? 'not-allowed' : 'move';
        }
        updateAutoPan();
        scheduleRender();
        break;
      case 'drag-left':
        updateLH(dx);
        detectSnap();
        refreshCF();
        updateAutoPan();
        scheduleRender();
        break;
      case 'drag-right':
        updateRH(dx);
        detectSnap();
        refreshCF();
        updateAutoPan();
        scheduleRender();
        break;
    }
  }

  // ====== 拖拽更新函数 ======

  /**
   * 更新 drag-body 模式下的拖拽位置
   *
   * 根据鼠标水平位移（dx）计算事件的新 startTime 和 endTime（保持时长不变）。
   * 同步更新：批量选中事件、父事件拖拽时同步移动子事件。
   *
   * @param dx - 鼠标相对于 pointerdown 位置的水平位移（像素）
   */
  function updateBD(dx: number): void {
    const ev = events.value.find((e) => e.eventId === dgId);
    if (!ev) return;

    const dur = dgOE - dgOS;  // 保持原始持续时长不变
    let ns = dgOS + dxToMs(dx);  // 新 startTime = 原始 + 像素位移转毫秒

    // 子事件：钳制在父事件时间范围内
    if (ev.parentId) {
      const p = events.value.find((e) => e.eventId === ev.parentId);
      if (p) ns = Math.max(p.startTime, Math.min(ns, p.endTime - dur));
    }

    // 防止将未来事件拖到过去（编辑模式下跳过此守卫）
    if (!isEditMode?.value) {
      const n = Date.now();
      if (dgOS >= n && ns <= n) {
        ns = n;
        startTimeWasClamped = true;
      }
      // 若事件被拖回到未来时间，清除钳位标志（最终位置决定是否弹窗）
      if (startTimeWasClamped && ns > n) {
        startTimeWasClamped = false;
      }
    }

    // 钳制在项目时间窗边界内（startTime ≥ 当前时间，endTime ≤ 项目结束）
    // startTime 边界以当前时间为准：即使项目尚未开始，事件也可放在项目开始前（但不能早于当前时间）
    // 仅当 timeWindowStart / timeWindowEnd 为有效数值时生效（NaN 时跳过）
    if (!isNaN(timeWindowStart?.value ?? NaN)) ns = Math.max(ns, Date.now());
    if (!isNaN(timeWindowEnd?.value ?? NaN)) ns = Math.min(ns, timeWindowEnd.value - dur);

    const delta = ns - dgOS;  // 实际位移量（毫秒）
    ev.startTime = ns;
    ev.endTime = ns + dur;
    // 手动拖动事件时，执行周期强制设置为自定义时间
    ev.executeCycle = 'CUSTOM_TIME';

    // ====== 批量选中事件同步移动 ======
    // 使用主事件的 delta（受钳制后的）统一偏移所有选中事件
    const selIds = selectedEventIds.value;
    if (selIds.size > 1) {
      for (const other of events.value) {
        if (other.eventId === dgId) continue;
        if (!selIds.has(other.eventId)) continue;
        if (other.parentId) continue;  // 子事件由其父事件负责同步
        const orig = dgBatchOriginals.get(other.eventId);
        if (orig) {
          other.startTime = orig.start + delta;
          other.endTime = orig.end + delta;
          other.executeCycle = 'CUSTOM_TIME';
        }
        // 同步移动该事件的子事件
        for (const ch of events.value) {
          if (ch.parentId === other.eventId) {
            ch.startTime += delta;
            ch.endTime += delta;
          }
        }
      }
    }

    // ====== 父事件拖拽时同步移动子事件 ======
    // 子事件的位移量与父事件保持完全一致
    if (!ev.parentId)
      for (const ch of events.value)
        if (ch.parentId === ev.eventId && dgChildStarts[ch.eventId] !== undefined) {
          ch.startTime = dgChildStarts[ch.eventId]! + delta;
          ch.endTime = dgChildEnds[ch.eventId]! + delta;
        }

    // 通知父组件更新事件数组（浅拷贝触发响应式）
    // 拖拽中间态：仅更新本地渲染，跳过后端批量同步
    emitUpdateEvents([...events.value], true);
  }

/**
   * 刷新当前拖拽事件的冲突检测状态
   *
   * 对子事件检测与同级子事件的重叠；对主事件检测与同轨道事件的重叠。
   * 更新 hac（hasAnyConflict）和 cIds（conflictIds）供渲染层使用。
   */
  function refreshCF(): void {
    const ev = events.value.find((e) => e.eventId === dgId);
    if (!ev) return;
    if (ev.parentId) {
      const siblings = events.value.filter(
        (e) => e.parentId === ev.parentId && e.eventId !== ev.eventId,
      );
      const conflicts = siblings.filter(
        (s) => ev.startTime <= s.endTime && ev.endTime >= s.startTime,
      );
      if (conflicts.length > 0) { hac = true; cIds = conflicts.map((s) => s.eventId); }
      else { hac = false; cIds = []; }
    } else {
      const tid = ctt !== null ? ctt : ev.trackId;
      const ids = detectConflicts(ev, tid);
      if (ids.length > 0) { hac = true; cIds = ids; }
      else { hac = false; cIds = []; }
    }
  }

  // ====== Y轴吸附检测 ======

  /**
   * 检测当前拖拽事件与其他事件在时间轴上的 Y 轴吸附对齐
   *
   * 在 8px 阈值内检测拖拽事件的 startTime 或 endTime 是否与
   * 其他事件的 startTime 或 endTime 对齐（用于显示吸附参考线）。
   *
   * ### 防护规则
   * 当拖拽事件的 **start 侧对齐**（dragSide === 'start'）时：
   * 若参考时间点已过（`< Date.now()`），则跳过该吸附目标。
   * 例如：当前时间 9:00，事件 A 起止 8:00-10:00（partial），
   * 拖动事件 B 时不应吸附到 8:00（过去时间），
   * 而应吸附到 10:00（未来时间）或当前时间线位置。
   */
  function detectSnap(): void {
    snapTargets = [];
    const ev = events.value.find((e) => e.eventId === dgId);
    if (!ev || ev.parentId) return;

    const SNAP_PX = 8;
    const snapMs = scaleConfig.value.msPerPixel * SNAP_PX;
    const NOW = Date.now();

    for (const other of events.value) {
      if (other.eventId === dgId || other.parentId) continue;

      // ====== start 侧对齐：不允许吸附到已过去的时间点 ======
      // 如果拖拽事件的原始 startTime 是未来时间（dgOS >= NOW），
      // 则不能将其吸附到过去的时间点。
      // dragSide === 'start' 表示对齐的是拖拽事件的 startTime

      const ds = Math.abs(ev.startTime - other.startTime);
      if (ds <= snapMs && !(other.startTime < NOW && dgOS >= NOW)) {
        snapTargets.push({ eventId: other.eventId, time: other.startTime, type: 'start', dragSide: 'start' });
      }
      const de = Math.abs(ev.startTime - other.endTime);
      if (de <= snapMs && !(other.endTime < NOW && dgOS >= NOW)) {
        snapTargets.push({ eventId: other.eventId, time: other.endTime, type: 'end', dragSide: 'start' });
      }

      // ====== end 侧对齐：始终允许（结束时间可在任意位置） ======
      const ds2 = Math.abs(ev.endTime - other.startTime);
      if (ds2 <= snapMs) snapTargets.push({ eventId: other.eventId, time: other.startTime, type: 'start', dragSide: 'end' });
      const de2 = Math.abs(ev.endTime - other.endTime);
      if (de2 <= snapMs) snapTargets.push({ eventId: other.eventId, time: other.endTime, type: 'end', dragSide: 'end' });
    }
  }

/**
   * 更新 drag-left 模式下的左侧把手拉伸
   *
   * 调整事件的 startTime，endTime 保持不变。
   * 受以下约束限制：父事件边界（子事件）、当前时间（past guard）、最小时长（5分钟）。
   *
   * @param dx - 鼠标相对 pointerdown 位置的水平位移（像素）
   */
  function updateLH(dx: number): void {
    const ev = events.value.find((e) => e.eventId === dgId);
    if (!ev) return;
    if (isEventRunning(ev) && !isEditMode?.value) return;
    let ns = dgOS + dxToMs(dx);
    if (ev.parentId) {
      const p = events.value.find((e) => e.eventId === ev.parentId);
      if (p) ns = Math.max(p.startTime, ns);
    }
    // 防止将未来事件拖到过去（编辑模式下跳过 NOW 守卫）
    if (!isEditMode?.value) {
      const n = Date.now();
      if (dgOS >= n && ns <= n) {
        ns = n;
        startTimeWasClamped = true;
      }
      if (dgOS < n && ns < dgOS) ns = dgOS;
      // 若事件被拖回到未来时间，清除钳位标志（最终位置决定是否弹窗）
      if (startTimeWasClamped && ns > n) {
        startTimeWasClamped = false;
      }
    }
    // 钳制 startTime 不早于当前时间（NaN 时跳过）
    // 以当前时间为准：即使项目尚未开始，事件也可拉伸到项目开始前（但不能早于当前时间）
    if (!isNaN(timeWindowStart?.value ?? NaN)) ns = Math.max(ns, Date.now());
    const me = ev.endTime - MIN_EVENT_MS;
    ev.startTime = Math.min(ns, me);
    // 手动拖动事件开始时间时，执行周期强制设置为自定义时间
    ev.executeCycle = 'CUSTOM_TIME';

    // 批量选中事件同步左把手拉伸（使用主事件钳制后的 delta + 逐事件独立宽度钳制）
    const selIds = selectedEventIds.value;
    if (selIds.size > 1) {
      const delta = ev.startTime - dgOS;
      for (const other of events.value) {
        if (other.eventId === dgId) continue;
        if (!selIds.has(other.eventId)) continue;
        if (other.parentId) continue;
        const orig = dgBatchOriginals.get(other.eventId);
        const newStart = (orig?.start ?? other.startTime) + delta;
        const otherMe = (orig?.end ?? other.endTime) - MIN_EVENT_MS;
        other.startTime = Math.min(newStart, otherMe);
        other.executeCycle = 'CUSTOM_TIME';
      }
    }

    if (!ev.parentId) {
      const delta = ev.startTime - dgOS;
      for (const ch of events.value) {
        if (ch.parentId !== ev.eventId || dgChildStarts[ch.eventId] === undefined) continue;
        if (delta > 0) {
          ch.startTime = dgChildStarts[ch.eventId]! + delta;
          ch.endTime = dgChildEnds[ch.eventId]! + delta;
          if (ch.endTime > ev.endTime) ch.endTime = ev.endTime;
        } else {
          ch.startTime = dgChildStarts[ch.eventId]!;
          ch.endTime = dgChildEnds[ch.eventId]!;
        }
      }
    }
    emitUpdateEvents([...events.value], true);
  }

/**
   * 更新 drag-right 模式下的右侧把手拉伸
   *
   * 调整事件的 endTime，startTime 保持不变。
   * 受以下约束限制：父事件边界（子事件）、最小时长（5分钟）、partial 事件不能缩短。
   *
   * @param dx - 鼠标相对 pointerdown 位置的水平位移（像素）
   */
  function updateRH(dx: number): void {
    const ev = events.value.find((e) => e.eventId === dgId);
    if (!ev) return;
    let ne = dgOE + dxToMs(dx);
    if (ev.parentId) {
      const p = events.value.find((e) => e.eventId === ev.parentId);
      if (p) ne = Math.min(p.endTime, ne);
    }
    if (isEventRunning(ev) && !isEditMode?.value) ne = Math.max(Date.now(), ne);
    // 钳制 endTime 不晚于项目结束时间（NaN 时跳过）
    if (!isNaN(timeWindowEnd?.value ?? NaN)) ne = Math.min(ne, timeWindowEnd.value);
    const me = ev.startTime + MIN_EVENT_MS;
    ev.endTime = Math.max(me, ne);
    // 手动拖动事件结束时间时，执行周期强制设置为自定义时间
    ev.executeCycle = 'CUSTOM_TIME';

    // 批量选中事件同步右把手拉伸（使用主事件钳制后的 delta + 逐事件独立宽度钳制）
    const selIds = selectedEventIds.value;
    if (selIds.size > 1) {
      const delta = ev.endTime - dgOE;
      for (const other of events.value) {
        if (other.eventId === dgId) continue;
        if (!selIds.has(other.eventId)) continue;
        if (other.parentId) continue;
        const orig = dgBatchOriginals.get(other.eventId);
        const newEnd = (orig?.end ?? other.endTime) + delta;
        const otherMe = (orig?.start ?? other.startTime) + MIN_EVENT_MS;
        other.endTime = Math.max(newEnd, otherMe);
        other.executeCycle = 'CUSTOM_TIME';
      }
    }

    if (!ev.parentId) {
      const delta = ev.endTime - dgOE;
      for (const ch of events.value) {
        if (ch.parentId !== ev.eventId || dgChildStarts[ch.eventId] === undefined) continue;
        if (delta < 0) {
          ch.startTime = dgChildStarts[ch.eventId]!;
          if (dgChildEnds[ch.eventId]! > ev.endTime) ch.endTime = ev.endTime;
          else ch.endTime = dgChildEnds[ch.eventId]!;
        } else {
          ch.startTime = dgChildStarts[ch.eventId]!;
          ch.endTime = dgChildEnds[ch.eventId]!;
        }
      }
    }
    emitUpdateEvents([...events.value], true);
  }

/**
   * 更新跨轨道拖拽的目标检测
   *
   * 根据鼠标 Y 坐标判断用户意图：
   * - 悬浮在已有轨道上方 → 设置 ctt 为对应轨道 ID
   * - 悬浮在轨道区域上方/下方外侧 → 设置 ctt = -1 表示新建轨道
   * - 回到原始轨道或死区内 → 取消跨轨道意图
   *
   * 批量选中模式下禁止跨主轴拖动，仅允许水平时间调整。
   *
   * @param my - 当前鼠标 Y 坐标（相对于 Canvas）
   */
  function updateCT(my: number): void {
    const ev = events.value.find((e) => e.eventId === dgId);
    if (!ev) return;
    if (ev.parentId) return;
    // 批量选中模式下禁止跨主轴拖动，仅允许 X 轴时间调整
    if (selectedEventIds.value.size > 1) {
      const dy = my - dgStartMouseY;
      if (Math.abs(dy) > 8) {
        yBlockMsg = true;
        if (canvasRef.value) canvasRef.value.style.cursor = 'not-allowed';
      }
      return;
    }
    const dy = my - dgStartMouseY;
    const origTrackCenter = getTrackY(dgOrigTrackId) + LAYOUT.trackRowH / 2;
    let floatY = origTrackCenter + dy - LAYOUT.trackRowH / 2;
    const minFloatY = LAYOUT.trackAreaTop;
    if (floatY < minFloatY) floatY = minFloatY;

    const floatCenter = floatY + LAYOUT.trackRowH / 2;
    const tt = getTrackAtY(floatCenter);

    // 死区检查：须移出原轨道中心 ≥ crossTrackDeadZone 才允许跨轨道操作
    if (Math.abs(my - origTrackCenter) < LAYOUT.crossTrackDeadZone) {
      return;
    }

    // 回到原轨道 → 取消跨轨道意图
    if (tt === dgOrigTrackId) {
      ctt = null;
      nth = null;
      dragFloatY = null;
      return;
    }

    // 进入另一轨道 → 提交为目标
    if (tt !== null && tt !== dgOrigTrackId) {
      ctt = tt;
      dragFloatY = floatY;
      return;
    }

    // 鼠标在轨道区域之外 → 检查是否需要在上方/下方新建轨道
    const ft = tracks.value[0];
    const lt = tracks.value[tracks.value.length - 1];
    if (!ft || !lt) return;

    // 鼠标在主轴区域上方
    if (my < ft.y - LAYOUT.crossTrackDeadZone) {
      const margin = ft.y - my;
      if (margin <= TRACK_ADD_MAX_MARGIN && margin >= LAYOUT.crossTrackDeadZone) {
        nth = my - LAYOUT.trackRowH / 2;
        if (nth < LAYOUT.trackAreaTop) nth = LAYOUT.trackAreaTop;
        ctt = -1;
        dragFloatY = floatY;
      }
    } else if (my > lt.y + LAYOUT.trackRowH / 2) {
      // 鼠标在主轴区域下方
      const margin = my - (lt.y + LAYOUT.trackRowH / 2);
      if (margin <= TRACK_ADD_MAX_MARGIN && margin >= LAYOUT.crossTrackDeadZone) {
        nth = my - LAYOUT.trackRowH / 2;
        ctt = lt.id + 1;
        dragFloatY = floatY;
      }
    }
  }

  // ====== pointerup ======

  /**
   * pointerup 事件处理器（document 层级监听）
   *
   * 根据结束时的交互状态执行对应的完成逻辑：
   * - pan：小位移（< 3px）时清除选中状态
   * - drag-body：执行子事件/父事件拖动结束处理（吸附、跨轨道迁移、冲突回滚）
   * - drag-left / drag-right：执行拉伸结束处理（冲突检测与回滚）
   *
   * 所有状态在函数末尾重置为 idle。
   *
   * @param panOffset - 平移偏移量 ref（用于 pan 完成判断）
   */
  function onPU(panOffset: Ref<number>): void {
    if (ps === 'pan') {
      handlePanEnd(panOffset);
    } else if (ps === 'drag-body') {
      const ev = events.value.find((e) => e.eventId === dgId);
      if (ev) {
        const moved = Math.abs(dgOS - ev.startTime) > 1000 || Math.abs(dgOE - ev.endTime) > 1000;
        if (moved) {
          if (ev.parentId) {
            handleSubEventDragEnd(ev);
          } else {
            handleParentDragEnd(ev);
          }
          // 拖拽确认变更 → 提交快照到 undo 历史
          onBeforeCommit?.(preDragSnapshot!);
        }
        // 若事件最终位置不在"当前时间"（冲突回滚到原始位置、或被吸附到未来时间），
        // 清除 NOW 钳位标记，避免不必要的"立即执行"确认弹窗
        if (startTimeWasClamped && ev.startTime > Date.now()) {
          startTimeWasClamped = false;
        }
      }
      if (yBlockMsg) {
        showRevertMsg($t('multiTrackTimeline.multiSelectNoCrossTrack'));
      }
      if (startTimeWasClamped && !skipStartNowConfirm && !isEditMode?.value) {
        // 取消拖拽期间可能排期的批量同步，确保在用户确认前不会将钳制后的时间写入后端
        cancelPendingSync?.();
        const ev2 = events.value.find((e) => e.eventId === dgId);
        if (ev2) {
          handleStartNowConfirm(ev2, dgOS, dgOE, () => {
            emitUpdateEvents([...events.value]);
            renumberTracks(emitUpdateEvents);
          });
        } else {
          emitUpdateEvents([...events.value]);
          renumberTracks(emitUpdateEvents);
        }
      } else {
        emitUpdateEvents([...events.value]);
        renumberTracks(emitUpdateEvents);
      }
    } else if (ps === 'drag-left' || ps === 'drag-right') {
      handleResizeEnd();
      // 拉伸确认变更 → 提交快照到 undo 历史
      onBeforeCommit?.(preDragSnapshot!);
      // 若 resize 后事件最终位置不在"当前时间"（冲突回滚或被吸附到未来），清除 NOW 钳位标记
      if (startTimeWasClamped && ps === 'drag-left') {
        const ev3 = events.value.find((e) => e.eventId === dgId);
        if (ev3 && ev3.startTime > Date.now()) {
          startTimeWasClamped = false;
        }
      }
      if (ps === 'drag-left' && startTimeWasClamped && !skipStartNowConfirm && !isEditMode?.value) {
        // 取消拖拽期间可能排期的批量同步，确保在用户确认前不会将钳制后的时间写入后端
        cancelPendingSync?.();
        const ev = events.value.find((e) => e.eventId === dgId);
        if (ev) {
          handleStartNowConfirm(ev, dgOS, dgOE, () => {
            emitUpdateEvents([...events.value]);
          });
        } else {
          emitUpdateEvents([...events.value]);
        }
      } else {
        emitUpdateEvents([...events.value]);
      }
    }
    stopAutoPan();
    ps = 'idle';
    dgId = '';
    ctt = null;
    nth = null;
    dragFloatY = null;
    yBlockMsg = false;
    snapTargets = [];
    hac = false;
    cIds = [];
    dgChildStarts = {};
    dgChildEnds = {};
    dgBatchOriginals = new Map();
    startTimeWasClamped = false;
    preDragSnapshot = null;
    scheduleRender();
  }

/**
   * 处理 pan 模式结束
   *
   * 位移不足 3px 时视为点击空白区域，清除所有选中状态。
   *
   * @param panOffset - 当前平移偏移量 ref
   */
  function handlePanEnd(panOffset: Ref<number>): void {
    if (Math.abs(panOffset.value - poOO) < 3) {
      // 仅在 single 模式下清除选中；batch 模式保护已构建的多选集合
      if (!clickState.isInBatchMode()) {
        selectedEventId.value = null;
        selectedEventIds.value = new Set();
        emitSelect(null);
      }
    }
  }


  // applyTickSnap 已移除：刻度时间吸附功能不再需要

/**
   * 处理子事件拖动结束
   *
   * 检查是否超出父事件范围，以及是否与同级子事件重叠。
   * 冲突时回滚到原始时间并显示提示。
   *
   * @param ev - 被拖动的子事件对象
   */
  function handleSubEventDragEnd(ev: TimelineEvent): void {
    const dur = dgOE - dgOS;
    const parent = events.value.find((e) => e.eventId === ev.parentId);

    if (parent && (ev.startTime < parent.startTime || ev.endTime > parent.endTime)) {
      ev.startTime = dgOS;
      ev.endTime = dgOE;
      showRevertMsg($t('multiTrackTimeline.subEventOutOfParentRange'));
    } else {
      const siblings = events.value.filter(
        (e) => e.parentId === ev.parentId && e.eventId !== ev.eventId,
      );
      if (siblings.length === 0) return;
      const result = snapSubOverlap(ev, siblings, dgOS);
      if (result === null) {
        ev.startTime = dgOS;
        ev.endTime = dgOE;
        showRevertMsg($t('multiTrackTimeline.subEventConflictDragInvalid'));
      } else {
        ev.startTime = result;
        ev.endTime = result + dur;
      }
    }
  }

/**
   * 处理父事件拖动结束
   *
   * 执行冲突检测、跨轨道处理（handleCD）、同轴吸附（snapOverlap）、
   * Y 轴时间对齐吸附（snapTargets）和批量冲突检测。
   * 发生冲突时回滚子事件和批量选中事件的时间并显示提示。
   *
   * @param ev - 被拖动的父事件对象
   */
  function handleParentDragEnd(ev: TimelineEvent): void {
    const dur = dgOE - dgOS;
    const origTrackId = ev.trackId; // 记录原始主轴，用于判断是否跨轴

    const rollbackChildren = () => {
      if (!ev.parentId) {
        for (const ch of events.value) {
          if (ch.parentId === ev.eventId) {
            ch.startTime = dgChildStarts[ch.eventId] ?? ch.startTime;
            ch.endTime = dgChildEnds[ch.eventId] ?? ch.endTime;
          }
        }
      }
    };

    /** 回滚所有批量选中事件到原始时间 */
    const rollbackBatchEvents = () => {
      for (const [id, original] of dgBatchOriginals) {
        const e = events.value.find((item) => item.eventId === id);
        if (e) {
          e.startTime = original.start;
          e.endTime = original.end;
        }
      }
      rollbackChildren();
    };

    if (hac && cIds.length >= 2) {
      ev.startTime = dgOS;
      ev.endTime = dgOE;
      showRevertMsg($t('multiTrackTimeline.multiEventOverlapDragInvalid'));
      rollbackChildren();
    } else {
      handleCD(ev);
      // 仅在未跨轴（事件仍在原主轴）时才执行同轴吸附逻辑
      if (ctt === null && ev.trackId === origTrackId) {
        const result = snapOverlap(ev, ev.trackId, dgOS);
        if (result === null) {
          ev.startTime = dgOS;
          ev.endTime = dgOE;
          showRevertMsg($t('multiTrackTimeline.snapFailedDragInvalid'));
          rollbackChildren();
        } else {
          ev.startTime = result;
          ev.endTime = result + dur;
          if (!ev.parentId) {
            const snapDelta = result - dgOS;
            for (const ch of events.value) {
              if (ch.parentId === ev.eventId && dgChildStarts[ch.eventId] !== undefined) {
                ch.startTime = dgChildStarts[ch.eventId]! + snapDelta;
                ch.endTime = dgChildEnds[ch.eventId]! + snapDelta;
              }
            }
          }
        }
      }
    }

    // Y轴吸附对齐：取最近的目标
    if (snapTargets.length > 0 && !ev.parentId) {
      const dur = ev.endTime - ev.startTime;
      // 保存吸附前的位置，用于吸附后冲突回滚
      const preSnapStart = ev.startTime;
      const preSnapEnd = ev.endTime;

      // 找距离最近的吸附目标
      let best: typeof snapTargets[0] | null = null;
      let bestDist = Infinity;
      for (const st of snapTargets) {
        const refTime = st.dragSide === 'start' ? ev.startTime : ev.endTime;
        const dist = Math.abs(refTime - st.time);
        if (dist < bestDist) { bestDist = dist; best = st; }
      }
      if (best) {
        if (best.dragSide === 'start') {
          ev.startTime = best.time;
          ev.endTime = best.time + dur;
        } else {
          ev.endTime = best.time;
          ev.startTime = best.time - dur;
        }
        const snapDelta = best.time - (best.dragSide === 'start' ? dgOS : dgOE);
        for (const ch of events.value) {
          if (ch.parentId === ev.eventId && dgChildStarts[ch.eventId] !== undefined) {
            ch.startTime = dgChildStarts[ch.eventId]! + snapDelta;
            ch.endTime = dgChildEnds[ch.eventId]! + snapDelta;
          }
        }

        // ====== Y轴吸附后重新校验同轴冲突 ======
        // 吸附完成后事件时间已改变，需要检测新位置是否与同轨道事件重叠。
        // 覆盖跨轴拖动和同轴拖动两种场景下 Y 轴吸附导致的时间冲突。
        const postSnapConflicts = detectConflicts(ev, ev.trackId);
        if (postSnapConflicts.length > 0) {
          // 吸附导致冲突 → 主事件回滚到吸附前位置
          ev.startTime = preSnapStart;
          ev.endTime = preSnapEnd;
          // 子事件回滚：撤销 Y 轴吸附施加的 snapDelta 位移
          for (const ch of events.value) {
            if (ch.parentId === ev.eventId && dgChildStarts[ch.eventId] !== undefined) {
              ch.startTime -= snapDelta;
              ch.endTime -= snapDelta;
            }
          }
          showRevertMsg($t('multiTrackTimeline.snapPostConflictInvalid'));
        }
      }
    }

    // 批量冲突检测：检查所有选中事件的组合冲突
    if (selectedEventIds.value.size > 1) {
      const selectedEvents = events.value.filter(
        (e) => selectedEventIds.value.has(e.eventId) && !e.parentId,
      );
      const conflicts = detectBatchConflicts(selectedEvents, events.value);
      if (conflicts.length > 0) {
        rollbackBatchEvents();
        showRevertMsg($t('multiTrackTimeline.dragInvalidTimeOverlap'), conflicts);
        return;
      }
    }
  }

/**
   * 处理跨轨道拖拽（cross-track drag）
   *
   * 执行事件的轨道迁移：将事件移到目标轨道或在目标位置新建轨道。
   * 迁移后检测与目标轨道事件的冲突，冲突时回滚到原始轨道和时间。
   * 同步迁移父事件下的所有子事件到新轨道。
   *
   * @param ev - 被拖动的父事件对象
   */
  function handleCD(ev: TimelineEvent): void {
    if (ctt === null) return;  // 未触发跨轨道，直接退出
    const oldTrackId = ev.trackId;
    const dur = dgOE - dgOS;

    if (nth !== null) {
      // ====== 在轨道区域外创建新轨道 ======
      const nt = addTrack(ctt === -1);  // -1 = 在上方新建
      if (!nt) {
        ev.startTime = dgOS;
        ev.endTime = dgOE;
        showRevertMsg($t('multiTrackTimeline.maxTracksLimit'));
        ctt = null;
        nth = null;
        return;
      }
      ev.trackId = nt.id;
    } else {
      // ====== 移动到已有轨道 ======
      ev.trackId = ctt;
    }

    // 同步移动父事件下的所有子事件到新轨道
    if (!ev.parentId) {
      for (const ch of events.value) {
        if (ch.parentId === ev.eventId) ch.trackId = ev.trackId;
      }
    }

    // 检测目标轨道的冲突
    const conflicts = detectConflicts(ev, ev.trackId);
    if (conflicts.length > 0) {
      // 冲突 → 回滚到原始轨道和时间
      ev.trackId = oldTrackId;
      ev.startTime = dgOS;
      ev.endTime = dgOE;
      showRevertMsg($t('multiTrackTimeline.targetTrackConflictDragInvalid'));
      if (!ev.parentId) {
        for (const ch of events.value) {
          if (ch.parentId === ev.eventId) {
            ch.trackId = oldTrackId;
            ch.startTime = dgChildStarts[ch.eventId] ?? ch.startTime;
            ch.endTime = dgChildEnds[ch.eventId] ?? ch.endTime;
          }
        }
      }
    }
    ctt = null;  // 重置跨轨道目标
  }

/**
   * 处理拉伸结束（resize end）
   *
   * 调用 resolveOverlaps 移除与其他事件的重叠。
   * 批量选中模式下检测组合冲突并回滚。
   */
  function handleResizeEnd(): void {
    const ev = events.value.find((e) => e.eventId === dgId);
    if (ev) {
      const r = resolveOverlaps(ev, ev.trackId);
      if (r !== ev.startTime) {
        const d = ev.endTime - ev.startTime;
        ev.startTime = r;
        ev.endTime = r + d;
      }
    }

    // 批量冲突检测：仅检测选中事件与非选中事件的冲突
    // 批量边缘调整时，选中事件间的重叠是预期行为（同一 delta 同步），不应触发回滚
    if (selectedEventIds.value.size > 1) {
      const selectedIds = selectedEventIds.value;
      const nonSelected = events.value.filter((e) => !selectedIds.has(e.eventId) && !e.parentId);
      let hasConflict = false;

      for (const sel of events.value) {
        if (!selectedIds.has(sel.eventId) || sel.parentId) continue;
        const peers = nonSelected.filter((o) => o.trackId === sel.trackId);
        for (const peer of peers) {
          if (sel.startTime < peer.endTime && sel.endTime > peer.startTime) {
            hasConflict = true;
            break;
          }
        }
        if (hasConflict) break;
      }

      if (hasConflict) {
        // 回滚所有批量选中事件
        for (const [id, original] of dgBatchOriginals) {
          const e = events.value.find((item) => item.eventId === id);
          if (e) {
            e.startTime = original.start;
            e.endTime = original.end;
          }
        }
        showRevertMsg($t('multiTrackTimeline.resizeInvalidTimeOverlap'));
      }
    }
  }

  // ====== 开始时间确认对话框 ======

  async function handleStartNowConfirm(
    ev: TimelineEvent,
    originalStart: number,
    originalEnd: number,
    onDone: () => void,
  ): Promise<void> {
    const msgVNode = h('div', { style: 'line-height:1.8' }, [
      h('p', $t('multiTrackTimeline.startTimeReachedNow')),
      h('label', { style: 'display:flex;align-items:center;gap:6px;margin-top:8px;font-size:12px;color:#888;cursor:pointer' }, [
        h('input', { type: 'checkbox', id: 'dontAskCheck', style: 'cursor:pointer' }),
        h('span', $t('multiTrackTimeline.noMorePrompt')),
      ]),
      h('p', { style: 'font-size:11px;color:#999;margin-top:4px' }, $t('multiTrackTimeline.refreshResetsSetting')),
    ]);
    try {
      await ElMessageBox.confirm(msgVNode, $t('multiTrackTimeline.operationConfirm'), {
        confirmButtonText: $t('multiTrackTimeline.executeNow'),
        cancelButtonText: $t('dispatchCenter.common.cancel'),
        distinguishCancelAndClose: true,
        beforeClose: (_action, _instance, done) => {
          const cb = document.getElementById('dontAskCheck') as HTMLInputElement | null;
          if (cb?.checked) skipStartNowConfirm = true;
          done();
        },
      });
      // 用户确认：保持钳制后的时间，执行回调同步到后端
      onDone();
    } catch {
      // 用户取消：回滚到原始时间，仅渲染画布，不触发后端同步
      ev.startTime = originalStart;
      ev.endTime = originalEnd;
      scheduleRender();
    }
  }

  // ====== 导出 ======

  return {
    /** pointerdown 事件处理器 */
    onPD,
    /** pointermove 事件处理器 */
    onPM,
    /** pointerup 事件处理器 */
    onPU,
    /** 获取当前交互状态 */
    getPs: () => ps,
    /** 获取当前拖拽事件 ID */
    getDgId: () => dgId,
    /** 获取鼠标是否悬停在当前时间线上 */
    getNlh: () => nlh,
    /** 获取鼠标是否悬停在有效开始边界线上 */
    getNearStartB: () => nearStartB,
    /** 获取鼠标是否悬停在有效结束边界线上 */
    getNearEndB: () => nearEndB,
    /** 获取当前冲突事件 ID 列表 */
    getConflictIds: () => cIds,
    /** 获取是否存在冲突 */
    getHasConflict: () => hac,
    /** 获取跨轨道目标轨道 ID（null = 未跨轨道，-1 = 上方新建） */
    getCrossTrackTarget: () => ctt,
    /** 获取新建轨道的 Y 坐标 */
    getNewTrackY: () => nth,
    /** 获取拖拽浮动 Y 坐标 */
    getDragFloatY: () => dragFloatY,
    /** 获取多选 Y 轴拖动阻止标志 */
    getYBlocked: () => yBlockMsg,
    /** 获取 Y 轴吸附目标列表 */
    getSnapTargets: () => snapTargets,
  };
}
