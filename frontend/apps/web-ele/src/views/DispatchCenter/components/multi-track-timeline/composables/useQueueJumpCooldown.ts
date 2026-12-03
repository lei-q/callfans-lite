/**
 * 插队霸屏冷却状态
 *
 * 由 TopicManager.vue 抽出。冷却记录以 `eventId -> topicId -> 起始时间戳` 的结构持久化在
 * sessionStorage，使 EventFormDrawer / strategy-command-console 等多个实例共享同一冷却状态：
 * - 本实例触发：startCooldown 写入记录并启动 200ms 的 tick
 * - 其它实例触发：慢速轮询（2s）从 sessionStorage 同步，发现新冷却后启动 tick
 *
 * 组件需在 onMounted / onUnmounted 中分别调用 mount() / unmount()。
 *
 * @module multi-track-timeline/composables/useQueueJumpCooldown
 */

import { computed, reactive, ref } from 'vue';

/** sessionStorage 记录键 */
export const QUEUE_JUMP_STORAGE_KEY = 'dispatch_queue_jump_cooldowns';
/** 冷却时长（秒）：霸屏成功后同一事件内话题不可再次操作 */
export const COOLDOWN_SECONDS = 30;
/** 冷却倒计时 tick 间隔（ms） */
const TICK_INTERVAL_MS = 200;
/** 跨实例同步轮询间隔（ms） */
const SYNC_INTERVAL_MS = 2000;

type TopicCooldownMap = Record<string, number>;
type AllCooldowns = Record<string, TopicCooldownMap>;

/** 剩余冷却秒数（<=0 表示已结束） */
export function calcCooldownRemaining(startedAt: number, now: number): number {
  return COOLDOWN_SECONDS - Math.floor((now - startedAt) / 1000);
}

function readAllCooldowns(): AllCooldowns {
  try {
    const raw = sessionStorage.getItem(QUEUE_JUMP_STORAGE_KEY);
    if (!raw) return {};
    return JSON.parse(raw) as AllCooldowns;
  } catch {
    return {};
  }
}

function writeAllCooldowns(map: AllCooldowns) {
  sessionStorage.setItem(QUEUE_JUMP_STORAGE_KEY, JSON.stringify(map));
}

export function useQueueJumpCooldown(getEventId: () => string | undefined) {
  /** 话题 ID -> 剩余秒数（0 或不存在表示无冷却） */
  const cooldownRemaining = reactive<Record<string, number>>({});
  /** 最近一次执行插队霸屏的话题 ID（冷却期间按钮展示用，独立于选中状态） */
  const lastQueuedTopicId = ref<null | string>(null);

  let isComponentMounted = false;
  let cooldownTimer: null | ReturnType<typeof setInterval> = null;
  let syncTimer: null | ReturnType<typeof setInterval> = null;

  function readCooldowns(): TopicCooldownMap {
    const eventId = getEventId();
    if (!eventId) return {};
    return readAllCooldowns()[eventId] ?? {};
  }

  function writeCooldowns(map: TopicCooldownMap) {
    const eventId = getEventId();
    if (!eventId) return;
    const all = readAllCooldowns();
    all[eventId] = map;
    writeAllCooldowns(all);
  }

  /** 全局冷却 tick：更新剩余时间，无活跃冷却时清除定时器 */
  function tickCooldowns() {
    let hasActive = false;
    const map = readCooldowns();
    const now = Date.now();
    for (const tid of Object.keys(cooldownRemaining)) {
      const startedAt = map[tid];
      if (!startedAt) {
        delete cooldownRemaining[tid];
        continue;
      }
      const remaining = calcCooldownRemaining(startedAt, now);
      if (remaining <= 0) {
        delete cooldownRemaining[tid];
        delete map[tid];
        if (lastQueuedTopicId.value === tid) {
          lastQueuedTopicId.value = null;
        }
      } else {
        cooldownRemaining[tid] = remaining;
        hasActive = true;
      }
    }
    writeCooldowns(map);
    if (!hasActive && cooldownTimer) {
      clearInterval(cooldownTimer);
      cooldownTimer = null;
    }
  }

  function ensureTickTimer() {
    if (!cooldownTimer) {
      cooldownTimer = setInterval(tickCooldowns, TICK_INTERVAL_MS);
    }
  }

  /** 启动单个话题的冷却倒计时（记录时间戳 + 启动/复用定时器） */
  function startCooldown(topicId: string) {
    if (!getEventId()) return;
    const map = readCooldowns();
    map[topicId] = Date.now();
    writeCooldowns(map);
    cooldownRemaining[topicId] = COOLDOWN_SECONDS;
    lastQueuedTopicId.value = topicId;
    // 仅组件挂载时启动定时器，卸载后的定时器由 mount 重新启动
    if (!cooldownTimer && isComponentMounted) {
      cooldownTimer = setInterval(tickCooldowns, TICK_INTERVAL_MS);
    }
  }

  /** 清除指定话题的冷却状态（取消霸屏） */
  function clearCooldown(topicId: string) {
    delete cooldownRemaining[topicId];
    const map = readCooldowns();
    delete map[topicId];
    writeCooldowns(map);
    if (lastQueuedTopicId.value === topicId) {
      lastQueuedTopicId.value = null;
    }
    if (Object.keys(cooldownRemaining).length === 0 && cooldownTimer) {
      clearInterval(cooldownTimer);
      cooldownTimer = null;
    }
  }

  /** 慢速同步：从 sessionStorage 拉取其它实例写入的冷却数据 */
  function syncCooldownsFromStorage() {
    const map = readCooldowns();
    const now = Date.now();
    let hasActive = false;
    for (const [tid, startedAt] of Object.entries(map)) {
      const remaining = calcCooldownRemaining(startedAt, now);
      if (remaining > 0) {
        if (!(tid in cooldownRemaining)) {
          cooldownRemaining[tid] = remaining;
          lastQueuedTopicId.value = tid;
        }
        hasActive = true;
      } else {
        delete map[tid];
      }
    }
    writeCooldowns(map);
    if (hasActive && !cooldownTimer) {
      ensureTickTimer();
    }
  }

  /** 组件挂载：恢复 sessionStorage 中尚未过期的冷却并启动定时器 */
  function mount() {
    isComponentMounted = true;
    const map = readCooldowns();
    const now = Date.now();
    let hasActive = false;
    for (const [tid, startedAt] of Object.entries(map)) {
      const remaining = calcCooldownRemaining(startedAt, now);
      if (remaining > 0) {
        cooldownRemaining[tid] = remaining;
        lastQueuedTopicId.value = tid; // 恢复最近一次霸屏的话题 ID
        hasActive = true;
      } else {
        delete map[tid];
      }
    }
    writeCooldowns(map);
    if (hasActive && !cooldownTimer) {
      ensureTickTimer();
    }
    // 慢速轮询：检测其他实例写入的新冷却数据
    syncTimer = setInterval(syncCooldownsFromStorage, SYNC_INTERVAL_MS);
  }

  /** 组件卸载：清理定时器与残留状态 */
  function unmount() {
    isComponentMounted = false;
    if (cooldownTimer) {
      clearInterval(cooldownTimer);
      cooldownTimer = null;
    }
    if (syncTimer) {
      clearInterval(syncTimer);
      syncTimer = null;
    }
    lastQueuedTopicId.value = null;
    // 清空残留的 cooldownRemaining，避免旧闭包中的定时器继续修改
    for (const key of Object.keys(cooldownRemaining)) {
      delete cooldownRemaining[key];
    }
  }

  /** 所有正在冷却中的话题 ID 集合 */
  const cooldownTopicIds = computed(
    () =>
      new Set(
        Object.keys(cooldownRemaining).filter(
          (id) => cooldownRemaining[id]! > 0,
        ),
      ),
  );
  /** 是否有任何话题正在冷却（用于禁用 slider / percentage / 按钮） */
  const isAnyCooldown = computed(() => cooldownTopicIds.value.size > 0);
  const isQueueJumpCooldown = computed(() => isAnyCooldown.value);
  /** 按钮倒计时文案：取任意冷却话题的剩余秒数最大值 */
  const queueJumpCooldownSeconds = computed(() =>
    [...cooldownTopicIds.value].reduce(
      (r, id) => Math.max(r, cooldownRemaining[id] ?? 0),
      0,
    ),
  );

  return {
    clearCooldown,
    cooldownRemaining,
    cooldownTopicIds,
    isAnyCooldown,
    isQueueJumpCooldown,
    lastQueuedTopicId,
    mount,
    queueJumpCooldownSeconds,
    startCooldown,
    unmount,
  };
}
