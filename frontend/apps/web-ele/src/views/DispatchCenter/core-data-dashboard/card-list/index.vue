<script setup lang="ts">
import type {
  DashboardCardData,
  DashboardCardExtensionItem,
  DashboardCardItem,
} from '../../device-pool/types';

import { computed, onBeforeUnmount, ref, watch } from 'vue';

import { Setting } from '#/components/AppIcon/element-plus';

import { $t } from '@vben/locales';

import { resolveTargetLevelDisplay, TARGET_WATER_LEVEL_CODE } from './targetLevel';
import { evaluateThreshold } from './threshold';

const props = defineProps<{
  /** 项目业务类型（用于 localStorage 分组存储隐藏配置） */
  business?: null | string;
  cardConfig: DashboardCardItem[];
  cardData: DashboardCardData;
  /** 项目水位值（target_water_level 卡从此读取而非 cardData） */
  waterLevel?: null | number;
  /** 水位阶梯点位（用于判断目标水位阶梯是否已生效） */
  waterLevelSteps?: Array<{ timePoint?: string; waterLevel?: number }>;
}>();

// ====== 卡片显隐（fieldCode 追踪 + localStorage 持久化） ======

const STORAGE_KEY = 'dispatch-card-hidden-fields';

/** 从 localStorage 读取指定 business 的隐藏 fieldCode 集合 */
function loadHiddenFromStorage(business: string): Set<string> {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return new Set();
    const data = JSON.parse(raw) as Record<string, string[]>;
    return new Set(data[business] ?? []);
  } catch {
    return new Set();
  }
}

/** 将指定 business 的隐藏 fieldCode 集合写入 localStorage */
function saveHiddenToStorage(business: string, codes: Set<string>) {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    const data: Record<string, string[]> = raw ? JSON.parse(raw) : {};
    // 过滤掉 cardConfig 中不存在的 fieldCode，避免残留过期数据
    const validCodes = new Set(props.cardConfig.map((c) => c.fieldCode));
    data[business] = [...codes].filter((c) => validCodes.has(c));
    if (data[business]!.length === 0) {
      delete data[business];
    }
    localStorage.setItem(STORAGE_KEY, JSON.stringify(data));
  } catch {
    // ignore
  }
}

/** 本地隐藏的卡片 fieldCode 集合 */
const localHiddenFieldCodes = ref<Set<string>>(new Set());

/** business / cardConfig 任一就绪时初始化隐藏状态 */
watch(
  () => [props.business, props.cardConfig] as const,
  ([business, config]) => {
    if (!business || config.length === 0) {
      localHiddenFieldCodes.value = new Set();
      return;
    }

    const stored = loadHiddenFromStorage(business);
    if (stored.size > 0) {
      localHiddenFieldCodes.value = stored;
    } else {
      // 无 localStorage 记录 → 默认隐藏 active_device、action_fail_rate
      const defaults = config
        .filter(
          (c) =>
            // ['active_device', 'action_fail_rate'].includes(c.fieldCode),
            c.showFlag == 0,
        )
        .map((c) => c.fieldCode);
      localHiddenFieldCodes.value = new Set(defaults);
      if (defaults.length > 0) {
        saveHiddenToStorage(business, localHiddenFieldCodes.value);
      }
    }
  },
  { immediate: true },
);

/** 切换卡片本地可见性（按 fieldCode） */
function toggleCardLocal(fieldCode: string) {
  const next = new Set(localHiddenFieldCodes.value);
  if (next.has(fieldCode)) {
    next.delete(fieldCode);
  } else {
    next.add(fieldCode);
  }
  localHiddenFieldCodes.value = next;
  if (props.business) {
    saveHiddenToStorage(props.business, next);
  }
}

/** 所有卡片（按 sortNum 排序），供配置面板使用 */
const allCards = computed(() =>
  [...props.cardConfig].sort((a, b) => a.sortNum - b.sortNum),
);

/** 按 sortNum 升序排列，且仅展示 showFlag=1 且未被本地隐藏的卡片 */
const visibleCards = computed(() =>
  props.cardConfig
    .filter((c) => !localHiddenFieldCodes.value.has(c.fieldCode))
    .sort((a, b) => a.sortNum - b.sortNum),
);

/** 按 fieldCode 从 cardData 提取数值 */
function getValueByFieldCode(fieldCode: string): number | string {
  const data = props.cardData[fieldCode];
  // WebSocket 数据格式: { fieldCode, fieldName, value, unit }，提取 value 字段
  if (data && typeof data === 'object' && 'value' in data) {
    return (data as any).value ?? '0';
  }
  return data ?? '0';
}

/**
 * 展示值：目标水位卡在阶梯尚未生效时显示「—」（title 提示最近生效时间），
 * 避免「当前/0」被误读；其它字段原样展示。
 */
function displayOf(fieldCode: string): { text: number | string; tip?: string } {
  const raw = getValueByFieldCode(fieldCode);
  if (fieldCode !== TARGET_WATER_LEVEL_CODE) return { text: raw };
  const cd = props.cardData as Record<string, any>;
  const rawNextTarget = cd.nextWaterLevelTarget;
  const r = resolveTargetLevelDisplay(raw, props.waterLevelSteps, Date.now(), {
    target:
      rawNextTarget === null || rawNextTarget === undefined || rawNextTarget === ''
        ? undefined
        : Number(rawNextTarget),
    time: cd.nextWaterLevelTime,
  });
  if (r.effective) return { text: r.value };
  let tip = $t('dispatchCenter.waterLevel.targetNotEffective');
  if (r.nextTime && r.nextTarget !== undefined) {
    tip = $t('dispatchCenter.waterLevel.targetStepPendingTarget', {
      time: r.nextTime,
      target: r.nextTarget,
    });
  } else if (r.nextTime) {
    tip = $t('dispatchCenter.waterLevel.targetStepPending', { time: r.nextTime });
  }
  return { text: '—', tip };
}

/** 获取卡片主数值 */
function getMainValue(item: DashboardCardItem): number | string {
  return getValueByFieldCode(item.fieldCode);
}

/** 卡片告警级别（阈值来自卡片配置 threshold） */
function getAlertLevel(item: DashboardCardItem) {
  return evaluateThreshold(getMainValue(item), item.threshold);
}

/** 获取卡片的扩展字段项（按 sortNum 升序） */
function getSortedExtensions(
  item: DashboardCardItem,
): DashboardCardExtensionItem[] {
  return [...(item.extensionField ?? [])].sort((a, b) => a.sortNum - b.sortNum);
}

// ====== 主题检测 ======
const isDark = ref(document.documentElement.classList.contains('dark'));

let rafId: null | number = null;
const observer = new MutationObserver(() => {
  if (rafId !== null) return;
  rafId = requestAnimationFrame(() => {
    rafId = null;
    isDark.value = document.documentElement.classList.contains('dark');
  });
});
observer.observe(document.documentElement, {
  attributes: true,
  attributeFilter: ['class'],
});

onBeforeUnmount(() => observer.disconnect());

/**
 * 解析 hex 颜色为 RGB 分量
 * 支持 #RGB、#RRGGBB 格式
 */
function parseHex(hex: string): null | { b: number; g: number; r: number } {
  const clean = hex.replace('#', '');
  if (!/^[0-9a-f]{3,6}$/i.test(clean)) return null;
  if (clean.length === 3) {
    const [r, g, b] = clean.split('').map((c) => Number.parseInt(c + c, 16));
    return { r, g, b };
  }
  const r = Number.parseInt(clean.slice(0, 2), 16);
  const g = Number.parseInt(clean.slice(2, 4), 16);
  const b = Number.parseInt(clean.slice(4, 6), 16);
  return { r, g, b };
}

/** 计算相对亮度（0-255），使用感知加权公式 */
function brightness(hex: string): number {
  const rgb = parseHex(hex);
  if (!rgb) return 128; // 解析失败时视为中间亮度，不做反转
  return 0.299 * rgb.r + 0.587 * rgb.g + 0.114 * rgb.b;
}

/**
 * 根据当前主题返回自适应颜色：
 * - 暗色主题下，深色文字（亮度 < 96）→ 浅色
 * - 亮色主题下，浅色文字（亮度 > 200）→ 深色（#333）
 * - 否则保持原色
 */
function adaptiveColor(hex: string): string {
  if (!hex) return hex;
  const lum = brightness(hex);

  if (isDark.value && lum < 96) {
    return '#e5e5e5';
  }
  if (!isDark.value && lum > 200) {
    return '#333333';
  }
  return hex;
}
</script>

<template>
  <div class="card-list-wrapper relative">
    <!-- 配置图标 -->
    <el-popover
      :width="220"
      :hide-after="0"
      placement="right-start"
      v-if="allCards.length > 0"
    >
      <template #reference>
        <span class="card-config-btn-wrap">
          <el-button
            class="card-config-btn"
            type="primary"
            :icon="Setting"
            circle
            plain
            text
          />
        </span>
      </template>
      <div class="card-config-panel flex flex-col">
        <el-checkbox
          v-for="card in allCards"
          :key="card.id"
          :model-value="!localHiddenFieldCodes.has(card.fieldCode)"
          :label="card.fieldName"
          @change="toggleCardLocal(card.fieldCode)"
        />
      </div>
    </el-popover>

    <!-- 卡片列表 -->
    <div class="card-list flex flex-wrap gap-2.5">
      <el-card
        shadow="never"
        class="flex-1 dashboard-card"
        :class="`alert-${getAlertLevel(item)}`"
        v-for="item in visibleCards"
        :key="item.id"
      >
        <div class="flex h-full flex-col justify-between gap-2 text-sm">
          <span
            class="w-full overflow-hidden text-ellipsis whitespace-nowrap"
            >{{ item.fieldName }}</span
          >
          <div
            :style="
              getAlertLevel(item) === 'normal'
                ? { color: adaptiveColor(item.color) }
                : undefined
            "
            class="card-value flex items-end gap-2 text-ellipsis whitespace-nowrap"
          >
            <div class="flex items-end gap-1">
              <!-- :key 绑定数值：数值变化时重建元素，触发轻微跳动动画 -->
              <span
                :key="String(getMainValue(item))"
                class="value-pop text-[28px] font-bold leading-[28px]"
                :title="displayOf(item.fieldCode).tip"
                >{{ displayOf(item.fieldCode).text
                }}{{
                  item.unit === '%' && displayOf(item.fieldCode).tip === undefined
                    ? '%'
                    : ''
                }}</span
              >
              <span class="text-xs" v-if="item.unit && item.unit !== '%'">{{
                item.unit
              }}</span>
            </div>
            <template
              v-for="(ext, extIndex) in getSortedExtensions(item)"
              :key="ext.id"
            >
              <span
                :class="
                  extIndex === 0 ? 'text-[20px] leading-[28px]' : 'text-xs'
                "
                >/</span
              >
              <span class="text-xs" :title="displayOf(ext.fieldCode).tip">
                {{ displayOf(ext.fieldCode).text }}
                <template v-if="ext.fieldName">({{ ext.fieldName }})</template>
              </span>
            </template>
          </div>
        </div>
      </el-card>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.card-list-wrapper {
  .card-config-btn-wrap {
    position: absolute;
    top: -8px;
    right: 2px;
    z-index: 10;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 32px;
    height: 32px;
  }

  .card-config-btn {
    font-size: 20px;
    transition: transform 0.2s;

    &:hover {
      transform: scale(1.1);
    }
  }
}

.card-list {
  :deep(.el-card__body) {
    height: 100%;
  }
}

// ====== 阈值告警：变色 + 闪烁；数值跳动 ======
.dashboard-card {
  transition:
    border-color 0.3s,
    background-color 0.3s;

  &.alert-warn {
    border-color: var(--el-color-warning);
    background-color: var(--el-color-warning-light-9);

    .card-value {
      color: var(--el-color-warning);
    }
  }

  &.alert-danger {
    border-color: var(--el-color-danger);
    background-color: var(--el-color-danger-light-9);
    animation: card-alert-blink 1.2s ease-in-out infinite;

    .card-value {
      color: var(--el-color-danger);
    }
  }
}

.value-pop {
  display: inline-block;
  animation: value-pop 0.35s ease-out;
}

@keyframes card-alert-blink {
  0%,
  100% {
    box-shadow: 0 0 0 0 transparent;
  }
  50% {
    box-shadow: 0 0 0 3px var(--el-color-danger-light-5);
  }
}

@keyframes value-pop {
  0% {
    transform: translateY(0) scale(1);
  }
  40% {
    transform: translateY(-2px) scale(1.08);
  }
  100% {
    transform: translateY(0) scale(1);
  }
}

// 尊重系统「减少动态效果」设置：关闭闪烁与跳动，仍保留变色
@media (prefers-reduced-motion: reduce) {
  .dashboard-card.alert-danger {
    animation: none;
  }
  .value-pop {
    animation: none;
  }
}

.card-config-panel {
  max-height: 320px;
  overflow-y: auto;
}
</style>
