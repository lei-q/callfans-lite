<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import noUiSlider from 'nouislider';
import 'nouislider/dist/nouislider.css';

import {
  formatPipsLabel,
  formatTimeWithDay,
  MINUTES_PER_DAY,
} from '#/utils/time-range';

const props = withDefaults(
  defineProps<{
    max?: number;
    min?: number;
    /** 右把手拖拽上限（不影响 scale 终点），不传则不限制 */
    maxValue?: number;
    /** 左把手拖拽下限（不影响 scale 起点），不传则不限制 */
    minValue?: number;
    /** 左把手可拖拽下限（仅下限，允许拖到更大值，不锁定），不传则不限制 */
    minLimit?: number;
    /** maxValue 限制来源：interval（间隔时间）或 endTime（截止时间） */
    constraintSource?: 'interval' | 'endTime' | null;
    modelValue?: number[];
    sliderInterval?: number;
  }>(),
  {
    min: 0,
    max: 1439,
    modelValue: () => [0, 1439],
    sliderInterval: 0,
  },
);

const emit = defineEmits<{
  (event: 'update:modelValue', value: number[]): void;
}>();

const sliderDomRef = ref<HTMLElement>();
let sliderInstance: any = null;
let minWarningTimer: ReturnType<typeof setTimeout> | null = null;
let maxWarningTimer: ReturnType<typeof setTimeout> | null = null;
let lockingLeft = false;
let lockingRight = false;
let sliderReady = false;
let userDragging = false;
const showMinWarning = ref(false);
const showMaxWarning = ref(false);

/** 分钟数 → HH:mm 格式 */
function toHHmm(minutes: number): string {
  const h = Math.floor(minutes / 60) % 24;
  const m = minutes % 60;
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
}

const minWarnTime = computed(() => {
  const limit = props.minValue ?? props.minLimit;
  return limit != null ? toHHmm(limit) : '';
});
const maxWarnTime = computed(() =>
  props.maxValue != null ? toHHmm(props.maxValue) : '',
);

/** 左把手在滑杆上的百分比位置 */
const warningLeft = computed(() => {
  const range = props.max - props.min;
  if (range <= 0) return 0;
  const leftVal = props.modelValue?.[0] ?? props.min;
  return ((leftVal - props.min) / range) * 100;
});

/** 右把手在滑杆上的百分比位置 */
const warningRight = computed(() => {
  const range = props.max - props.min;
  if (range <= 0) return 100;
  const rightVal = props.modelValue?.[1] ?? props.max;
  return ((rightVal - props.min) / range) * 100;
});

/** 已过期区域（minLimit 之前）占整个滑杆的比例（0-100），>0 时显示灰色不可选区 */
const expiredZonePercent = computed(() => {
  const limit = props.minLimit;
  if (limit === undefined || limit <= props.min) return 0;
  const range = props.max - props.min;
  if (range <= 0) return 0;
  return Math.min(100, Math.max(0, ((limit - props.min) / range) * 100));
});

function flashMinWarning() {
  showMinWarning.value = true;
  if (minWarningTimer) clearTimeout(minWarningTimer);
  minWarningTimer = setTimeout(() => {
    showMinWarning.value = false;
    minWarningTimer = null;
  }, 1500);
}

function flashMaxWarning() {
  showMaxWarning.value = true;
  if (maxWarningTimer) clearTimeout(maxWarningTimer);
  maxWarningTimer = setTimeout(() => {
    showMaxWarning.value = false;
    maxWarningTimer = null;
  }, 1500);
}

function buildPipsFilter() {
  return (value: number) => {
    // 起止刻度（有标签）
    if (value === props.min || value === props.max) {
      return 1;
    }
    // 天边界（+Nd 标签）
    if (value % MINUTES_PER_DAY === 0) {
      return 1;
    }
    const offset = value - props.min;
    // 每 6 小时：大刻度 + 标签
    if (offset % 360 === 0) {
      return 1;
    }
    // 每 3 小时：中刻度 + 标签
    if (offset % 180 === 0) {
      return 2;
    }
    // 每小时：仅刻度线
    if (offset % 60 === 0) {
      return 0;
    }
    return -1;
  };
}

function initSlider() {
  if (!sliderDomRef.value) return;
  if (sliderInstance) return;

  noUiSlider.create(sliderDomRef.value, {
    start: props.modelValue,
    connect: true,
    range: { min: props.min, max: props.max },
    behaviour: 'drag-tap',
    step: 5,
    margin: props.sliderInterval,
    format: { to: (value) => Math.round(value), from: Number },
    tooltips: [{ to: formatTimeWithDay }, { to: formatTimeWithDay }],
    pips: {
      mode: 'steps' as any,
      density: 4,
      filter: buildPipsFilter(),
      format: {
        to: (value: number) => {
          // 起止边界用 formatTimeWithDay（显示实际时间 00:00 / 23:59），
          // 中间刻度用 formatPipsLabel（显示时段结束时间，如 2:59）。
          if (value === props.min || value === props.max) {
            return formatTimeWithDay(value);
          }
          return formatPipsLabel(value);
        },
        from: Number,
      },
    },
  });

  sliderInstance = (sliderDomRef.value as any).noUiSlider;

  // 记录「用户正在拖动」，用于区分用户拖动（要提示）与程序化 set（不提示）。
  // noUiSlider 拖动时事件顺序为 start → update → slide → change → set → end，
  // 即 update 先于 slide 触发，因此越界提示需在 update 里依据 userDragging 判断。
  sliderInstance.on('start', () => {
    userDragging = true;
  });
  sliderInstance.on('end', () => {
    userDragging = false;
  });

  sliderInstance.on('update', (values: string[]) => {
    const nums = values.map((value) => Number(value));

    // 左把手锁死 / 拖拽下限限制（仅当 minValue 落在有效 range 内）
    const minVal = props.minValue;
    if (
      minVal !== undefined &&
      minVal >= props.min &&
      minVal <= props.max &&
      nums[0] !== minVal
    ) {
      if (lockingLeft) return; // 递归 set 触发的回调，跳过
      const wasBelow = nums[0] < minVal;
      lockingLeft = true;
      try {
        sliderInstance.set([minVal, null], false);
      } catch {
        /* noop */
      }
      lockingLeft = false;
      // 回读实际值：noUiSlider 可能因 margin/step 调整，emit 必须与滑块一致
      const actual = sliderInstance.get().map((v: string) => Number(v));
      nums[0] = actual[0];
      // 仅用户拖动越过 minValue（早于开始时间）时提示
      if (wasBelow && userDragging && sliderReady) {
        flashMinWarning();
      }
    }

    // 左把手可拖拽下限（非锁定）：仅限制下限，允许在 [minLimit, max] 区间自由拖拽
    const minLim = props.minLimit;
    if (
      minLim !== undefined &&
      minLim >= props.min &&
      minLim <= props.max &&
      nums[0] < minLim
    ) {
      if (lockingLeft) return; // 递归 set 触发的回调，跳过
      const wasBelow = nums[0] < minLim;
      lockingLeft = true;
      try {
        sliderInstance.set([minLim, null], false);
      } catch {
        /* noop */
      }
      // 右把手低于新下限时同步抬起（整窗已过期场景，避免左右把手交叉）
      if (nums[1] < minLim) {
        try {
          sliderInstance.set([null, minLim], false);
        } catch {
          /* noop */
        }
      }
      lockingLeft = false;
      // 回读实际值：noUiSlider 可能因 margin/step 调整，emit 必须与滑块一致
      const actual = sliderInstance.get().map((v: string) => Number(v));
      nums[0] = actual[0];
      nums[1] = actual[1];
      // 仅用户拖动越过 minLimit 时提示（程序化 set / 自动调整时 userDragging 为 false，不误提示）
      if (wasBelow && userDragging && sliderReady) {
        flashMinWarning();
      }
    }

    // 右把手拖拽上限限制（仅限上限，允许在 [minValue, maxValue] 区间自由拖拽）
    const maxVal = props.maxValue;
    if (
      maxVal !== undefined &&
      maxVal >= props.min &&
      maxVal <= props.max &&
      nums[1] > maxVal
    ) {
      if (lockingRight) return; // 递归 set 触发的回调，跳过
      const wasAbove = nums[1] > maxVal;
      lockingRight = true;
      try {
        sliderInstance.set([null, maxVal], false);
      } catch {
        /* noop */
      }
      lockingRight = false;
      // 回读实际值：noUiSlider 可能因 margin 拒绝 maxValue 的 set
      const actual = sliderInstance.get().map((v: string) => Number(v));
      nums[1] = actual[1];
      // 仅用户拖动越界时提示（程序化 set / 自动调整时 userDragging 为 false，不误提示）
      if (wasAbove && userDragging && sliderReady) {
        flashMaxWarning();
      }
    }

    emit('update:modelValue', nums);
  });

  sliderReady = true;
  tunePipsAppearance();
}

function updateSliderOptions(params: Record<string, any>) {
  if (sliderInstance) {
    sliderInstance.updateOptions(params);
    tunePipsAppearance();
  }
}

function tunePipsAppearance() {
  if (!sliderDomRef.value) return;
  const root = sliderDomRef.value;

  // 大刻度标签（6h）
  root.querySelectorAll('.noUi-value-large').forEach((el) => {
    el.classList.add('pip-large');
    if (/^\+/.test(el.textContent || '')) {
      el.classList.add('day-boundary-label');
    }
  });

  // 中刻度标签（3h）
  root.querySelectorAll('.noUi-marker-sub').forEach((marker) => {
    const val = marker.nextElementSibling;
    if (val?.classList.contains('noUi-value')) {
      val.classList.add('pip-medium');
    }
  });
}

function syncSliderFromModel(value?: number[]) {
  if (!sliderInstance || !value?.length) return;
  const current = sliderInstance.get().map((v: string) => Number(v));
  let [v0, v1] = value;
  // 强制约束 minValue（左把手锁死） / maxValue（右把手上限裁剪）
  if (props.minValue !== undefined) v0 = props.minValue;
  if (props.maxValue !== undefined && v1 > props.maxValue) v1 = props.maxValue;
  // minLimit（左把手下限，非锁定）：低于下限的值抬升；右把手低于下限时同步抬起
  if (
    props.minLimit !== undefined &&
    props.minLimit >= props.min &&
    props.minLimit <= props.max
  ) {
    v0 = Math.max(v0, props.minLimit);
    if (v1 < props.minLimit) v1 = props.minLimit;
  }

  if (current[0] === v0 && current[1] === v1) return;

  // 当 maxValue 与左把手间距 < margin 时，noUiSlider 无法满足该约束，
  // 跳过 set 避免无限循环（update handler 已负责回读实际值）
  const minMargin = props.sliderInterval;
  if (
    props.maxValue !== undefined &&
    v1 === props.maxValue &&
    v1 - v0 < minMargin
  ) {
    return;
  }

  try {
    sliderInstance.set([v0, v1], false);
  } catch {
    /* noop */
  }
}

watch(
  () => props.modelValue,
  (val) => {
    syncSliderFromModel(val);
  },
  { deep: true },
);

// min/max 变化时同步 range 并重建 pips
watch(
  () => [props.min, props.max] as const,
  () => {
    if (!sliderInstance) return;
    sliderInstance.updateOptions({
      range: { min: props.min, max: props.max },
      pips: {
        mode: 'steps' as any,
        density: 4,
        filter: buildPipsFilter(),
        format: {
          to: (value: number) => {
            if (value === props.min || value === props.max) {
              return formatTimeWithDay(value);
            }
            return formatPipsLabel(value);
          },
          from: Number,
        },
      },
    });
    tunePipsAppearance();
  },
);

// sliderInterval 变化时动态更新 margin
watch(
  () => props.sliderInterval,
  (val) => {
    if (!sliderInstance) return;
    sliderInstance.updateOptions({ margin: val });
  },
);

// maxValue 外部变化时，若右把手超出新上限则自动回缩
watch(
  () => props.maxValue,
  (val) => {
    if (!sliderInstance) return;
    if (val === undefined || val < props.min || val > props.max) {
      return;
    }
    const current = sliderInstance.get().map((v: string) => Number(v));
    if (current[1] > val) {
      try {
        sliderInstance.set([current[0], val], false);
      } catch {
        /* noop */
      }
    }
  },
);

// minLimit 外部变化时，若任意把手低于新下限则自动抬升（当天调度随时间推移）
watch(
  () => props.minLimit,
  (val) => {
    if (!sliderInstance) return;
    if (val === undefined || val < props.min || val > props.max) {
      return;
    }
    const current = sliderInstance.get().map((v: string) => Number(v));
    if (current[0] >= val && current[1] >= val) return;
    try {
      sliderInstance.set(
        [Math.max(current[0], val), Math.max(current[1], val)],
        false,
      );
    } catch {
      /* noop */
    }
  },
);

onMounted(() => {
  initSlider();
});

onBeforeUnmount(() => {
  if (minWarningTimer) {
    clearTimeout(minWarningTimer);
    minWarningTimer = null;
  }
  if (maxWarningTimer) {
    clearTimeout(maxWarningTimer);
    maxWarningTimer = null;
  }
  if (sliderInstance) {
    sliderInstance.destroy();
    sliderInstance = null;
  }
});

defineExpose({
  updateSliderOptions,
});
</script>

<template>
  <div class="noUi_slider">
    <div
      v-if="expiredZonePercent > 0"
      class="expired-zone"
      :style="{ width: `calc((100% - 40px) * ${expiredZonePercent / 100})` }"
    ></div>
    <div ref="sliderDomRef"></div>
    <Transition name="min-warn">
      <div
        v-if="showMinWarning"
        class="warn-tip"
        :style="{ left: warningLeft + '%' }"
      >
        {{ $t('common.sliderCannotEarlierThanStart', { time: minWarnTime }) }}
      </div>
    </Transition>
    <Transition name="max-warn">
      <div
        v-if="showMaxWarning"
        class="warn-tip"
        :style="{ left: warningRight + '%' }"
      >
        {{
          constraintSource === 'interval'
            ? $t('common.sliderCannotLaterThanInterval', { time: maxWarnTime })
            : $t('common.sliderCannotLaterThanEndTime', { time: maxWarnTime })
        }}
      </div>
    </Transition>
  </div>
</template>

<style lang="scss" scoped>
.noUi_slider {
  position: relative;
  padding: 0 20px 44px;
  width: 100%;
  max-width: calc(100% - 16px);
  min-width: 0;
  margin: 16px 0 0;
  overflow: visible;

  // ── 已过期时间段（minLimit 之前）：灰色斜纹 + 右侧虚线边界 ──
  .expired-zone {
    position: absolute;
    left: 20px;
    top: 0;
    height: 35px;
    z-index: 0;
    pointer-events: none;
    background: repeating-linear-gradient(
      135deg,
      rgb(144 147 153 / 14%) 0,
      rgb(144 147 153 / 14%) 4px,
      transparent 4px,
      transparent 8px
    );
    border-right: 1px dashed rgb(144 147 153 / 45%);
  }

  // ── Track ──
  :deep(.noUi-target) {
    width: 100% !important;
    height: 35px;
    background: #e9ecf1;
    border: none;
    border-radius: 6px;
    box-shadow: inset 0 1px 4px rgb(0 0 0 / 8%);
  }

  // ── Selected range ──
  :deep(.noUi-connect) {
    background: linear-gradient(90deg, #5470c6, #7c93e0);
    height: 35px;
    margin-top: 0;
  }

  // ── Handles ──
  :deep(.noUi-handle) {
    width: 12px !important;
    height: 38px !important;
    top: -2px !important;
    right: -9px !important;
    z-index: 2 !important;
    background: #fff !important;
    border: 2px solid #5470c6 !important;
    border-radius: 4px !important;
    box-shadow:
      0 1px 4px rgb(0 0 0 / 15%),
      0 0 0 4px rgb(84 112 198 / 8%) !important;
    cursor: grab;
    transition:
      box-shadow 0.2s,
      border-color 0.2s,
      transform 0.15s;

    &:hover {
      border-color: #4368d0 !important;
      box-shadow:
        0 2px 8px rgb(84 112 198 / 28%),
        0 0 0 6px rgb(84 112 198 / 14%) !important;
    }

    &:active {
      cursor: grabbing;
      transform: scale(1.08);
      border-color: #3455b5 !important;
      box-shadow:
        0 2px 12px rgb(84 112 198 / 38%),
        0 0 0 6px rgb(84 112 198 / 18%) !important;
    }

    // 竖线装饰
    &::before,
    &::after {
      display: block;
      background: #c0c4cc;
      width: 2px;
      height: 14px;
      top: 12px;
    }

    &::before {
      left: 2px;
    }

    &::after {
      left: 5px;
    }
  }

  // ── Tooltips ──
  :deep(.noUi-tooltip) {
    height: auto !important;
    padding: 2px 6px;
    border: none;
    border-radius: 4px;
    background: #303133;
    color: #fff;
    font-size: 12px;
    font-weight: 500;
    line-height: 20px;
    white-space: nowrap;
  }

  :deep(.noUi-handle-lower .noUi-tooltip) {
    bottom: 38px;
    top: auto;
  }

  :deep(.noUi-handle-upper .noUi-tooltip) {
    top: 38px;
    bottom: auto;
  }

  // ── Pips ──
  :deep(.noUi-pips-horizontal) {
    padding-top: 5px;
  }

  :deep(.noUi-marker-normal) {
    height: 6px;
    background: #909399;
  }

  :deep(.noUi-marker-sub) {
    height: 10px;
    background: #909399;
  }

  :deep(.noUi-marker-large) {
    height: 16px;
    background: #909399;
  }

  // 1h 刻度不显示标签
  :deep(.noUi-marker-normal + .noUi-value) {
    display: none;
  }

  // 大刻度标签（6h）
  :deep(.pip-large) {
    font-size: 12px;
    color: #303133;
    font-weight: 500;
    padding-top: 4px;
  }

  // 中刻度标签（3h）
  :deep(.pip-medium) {
    font-size: 11px;
    color: #606266;
    padding-top: 3px;
    height: 20px;
    line-height: 20px;
  }

  // +Nd 天边界高亮
  :deep(.day-boundary-label) {
    font-weight: 600;
    color: #5470c6;
  }
}

// ── 拖拽限制提示（统一位置：把手上方）──
.warn-tip {
  position: absolute;
  top: 6px;
  transform: translate(-50%, 0);
  padding: 3px 10px;
  border-radius: 4px;
  background: #fef0f0;
  color: #f56c6c;
  font-size: 12px;
  white-space: nowrap;
  pointer-events: none;
  z-index: 1;
}

.min-warn-enter-active,
.max-warn-enter-active {
  transition:
    opacity 0.2s,
    transform 0.2s;
}

.min-warn-leave-active,
.max-warn-leave-active {
  transition:
    opacity 0.3s,
    transform 0.3s;
}

.min-warn-enter-from,
.max-warn-enter-from {
  opacity: 0;
  transform: translate(-50%, -6px);
}

.min-warn-leave-to,
.max-warn-leave-to {
  opacity: 0;
  transform: translate(-50%, -4px);
}
</style>
