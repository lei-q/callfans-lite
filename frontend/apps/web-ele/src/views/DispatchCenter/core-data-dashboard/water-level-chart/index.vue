<script setup lang="ts">
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue';

import { useDebounceFn, useResizeObserver } from '@vueuse/core';

import { echarts, type ECOption } from '@vben/plugins/echarts';

import { $t } from '@vben/locales';
import { storeToRefs } from 'pinia';

import { useDispatchTaskStore } from '#/store';

import type { WaterLevelChartData } from '#/views/DispatchCenter/device-pool/types';
import WaterLevelModal from '#/views/DispatchCenter/components/WaterLevelModal/index.vue';

import {
  buildTargetLevelSeries,
  computeNowMarkLine,
  computeYAxisMax,
  computeZoomRange,
  formatAxisTimeLabel,
  mergeStepTimesIntoChart,
} from './chartData';
import { getChartUi } from './chartTheme';

defineOptions({ inheritAttrs: false });

const props = withDefaults(
  defineProps<{
    chartData: WaterLevelChartData;
    waterLevel?: number;
    /** 水位阶梯点位列表，用于目标水位阶梯曲线 */
    waterLevelSteps?: Array<{
      timePoint?: string;
      waterLevel?: number;
    }>;
  }>(),
  {
    waterLevel: 0,
    waterLevelSteps: () => [],
  },
);

const hasChartData = computed(() => {
  const data = props.chartData;
  return Boolean(
    data?.timePoints?.length ||
      data?.liveData?.length ||
      data?.deviceData?.length ||
      data?.naturalFlowData?.length,
  );
});

const chartRef = ref<HTMLDivElement>();
const waterLevelModalRef = ref<InstanceType<typeof WaterLevelModal>>();
let chart: ReturnType<typeof echarts.init> | null = null;
let isFirstRender = true;

/** 记录用户操作后的 dataZoom 缩放范围，数据更新时保持该范围不变 */
const capturedZoom = ref<{ start: number; end: number } | null>(null);
/** 记录用户操作后的 legend 选中状态，数据更新时保持该状态不变 */
const capturedLegend = ref<Record<string, boolean> | null>(null);

// ====== 主题检测（驱动 echarts 文字/UI 颜色自适应） ======
const isDark = ref(document.documentElement.classList.contains('dark'));

let observerRafId: number | null = null;
const themeObserver = new MutationObserver(() => {
  if (observerRafId !== null) return;
  observerRafId = requestAnimationFrame(() => {
    observerRafId = null;
    isDark.value = document.documentElement.classList.contains('dark');
  });
});
themeObserver.observe(document.documentElement, {
  attributes: true,
  attributeFilter: ['class'],
});

/** echarts 文字/UI 颜色配置，按主题切换 */
const chartUi = computed(() => getChartUi(isDark.value));

// ====== 从 store 获取当前项目 appId ======
const dispatchStore = useDispatchTaskStore();
const { selectedProjectDetail } = storeToRefs(dispatchStore);
const appId = computed(
  () => selectedProjectDetail.value?.appId as string | undefined,
);

// ====== 右键菜单 ======
const contextMenuVisible = ref(false);
const contextMenuX = ref(0);
const contextMenuY = ref(0);

function showContextMenu(x: number, y: number) {
  contextMenuX.value = x;
  contextMenuY.value = y;
  contextMenuVisible.value = true;
}

function hideContextMenu() {
  contextMenuVisible.value = false;
}

/** 点击页面其他区域时自动关闭右键菜单 */
function onDocumentMouseDown(e: MouseEvent) {
  if (!contextMenuVisible.value) return;
  // 检查点击目标是否在右键菜单内（菜单内点击不应关闭菜单）
  const menu = document.querySelector('.water-level-context-menu');
  if (menu && menu.contains(e.target as Node)) return;
  hideContextMenu();
}

/** Esc 键关闭右键菜单 */
function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape' && contextMenuVisible.value) {
    hideContextMenu();
  }
}

// 菜单显示/隐藏时动态绑定/解绑全局事件
watch(contextMenuVisible, (visible) => {
  if (visible) {
    // nextTick 避免本次右键的 mouseup 触发 listener 导致菜单刚开即关
    nextTick(() => {
      // 冒泡阶段监听即可：菜单项的 @click.stop 阻止冒泡，不会误关
      document.addEventListener('mousedown', onDocumentMouseDown);
      document.addEventListener('keydown', onKeydown);
    });
  } else {
    document.removeEventListener('mousedown', onDocumentMouseDown);
    document.removeEventListener('keydown', onKeydown);
  }
});

function handleSetWaterLevel() {
  hideContextMenu();
  waterLevelModalRef.value?.open({
    defaultValue: props.waterLevel || 0,
    appId: appId.value,
  });
}

/**
 * 空数据骨架图表：保持 series/axes/legend 结构完整，
 * 仅 data 为空，确保图表容器正常渲染（不会因 {} 消失）。
 */
function buildSkeleton(): ECOption {
  return {
    backgroundColor: 'transparent',
    grid: { left: 60, right: 20, top: 40, bottom: 50 },
    graphic: [
      {
        type: 'text',
        left: 12,
        top: 'center',
        style: {
          text: $t('dispatchCenter.waterLevel.targetWaterLevel'),
          fill: '#d30000',
          font: 'bold 14px sans-serif',
          lineHeight: 28,
        },
        z: 100,
      },
    ],
    tooltip: { trigger: 'axis', confine: true },
    legend: {
      data: [
        {
          name: $t('dispatchCenter.waterLevel.targetWaterLevel'),
          icon: 'roundRect',
        },
        {
          name: $t('dispatchCenter.waterLevel.liveRoomCount'),
          icon: 'roundRect',
        },
        {
          name: $t('dispatchCenter.waterLevel.deviceEntryCount'),
          icon: 'roundRect',
        },
        {
          name: $t('dispatchCenter.waterLevel.naturalFlow'),
          icon: 'roundRect',
        },
      ],
      top: 10,
      right: 20,
      textStyle: { color: chartUi.value.legendText, fontSize: 11 },
      itemWidth: 20,
      itemHeight: 12,
    },
    xAxis: { type: 'category', data: [] },
    yAxis: { show: false, type: 'value' },
    series: [
      {
        name: $t('dispatchCenter.waterLevel.targetWaterLevel'),
        type: 'line',
        data: [],
        color: '#d30000',
      },
      {
        name: $t('dispatchCenter.waterLevel.liveRoomCount'),
        type: 'line',
        data: [],
        color: '#0037ff',
      },
      {
        name: $t('dispatchCenter.waterLevel.deviceEntryCount'),
        type: 'line',
        data: [],
        color: '#00bc3f',
      },
      {
        name: $t('dispatchCenter.waterLevel.naturalFlow'),
        type: 'line',
        data: [],
        color: '#F5AE71',
        lineStyle: { color: '#F5AE71', width: 2, type: 'dashed' },
      },
    ],
  };
}

function buildOption(): ECOption {
  const merged = mergeStepTimesIntoChart(
    props.chartData.timePoints,
    props.chartData._datetimes,
    props.chartData.liveData,
    props.chartData.deviceData,
    props.chartData.naturalFlowData,
    props.waterLevelSteps,
  );
  const {
    timePoints,
    liveData,
    deviceData,
    naturalFlowData,
    datetimes,
  } = merged;
  const count = timePoints.length;
  const now = new Date();

  // 空数据时仍返回完整骨架（series 存在，data 为空），避免图表容器消失
  if (count === 0) {
    return buildSkeleton();
  }

  const targetLevelData = buildTargetLevelSeries(
    datetimes,
    props.waterLevelSteps,
    props.waterLevel,
  );

  // --- yAxis max：取阶梯水位与 series 数据中的最大值，再乘 1.25 ---
  const yAxisMax = computeYAxisMax(
    props.waterLevel,
    targetLevelData,
    liveData,
    deviceData,
    naturalFlowData,
  );

  // --- 当前时间在数据中的位置（markLine） ---
  const { allFuture, nowIdx, showMarkLine } = computeNowMarkLine(datetimes, now);

  // --- 可见窗口大小（dataZoom 初始范围） ---
  // 优先使用用户操作后捕获的缩放范围，避免数据更新时缩放重置
  const { startPct, endPct, minSpanPct } = computeZoomRange(
    count,
    capturedZoom.value,
  );

  return {
    backgroundColor: 'transparent',
    grid: {
      left: 60,
      right: 20,
      top: 40,
      bottom: 50,
    },
    graphic: [
      {
        type: 'text',
        left: 12,
        top: 'center',
        style: {
          text: $t('dispatchCenter.waterLevel.targetWaterLevel'),
          fill: '#d30000',
          font: 'bold 14px  sans-serif',
          lineHeight: 28,
        },
        z: 100,
      },
    ],
    tooltip: {
      trigger: 'axis',
      confine: true,
      backgroundColor: chartUi.value.tooltipBg,
      borderColor: chartUi.value.tooltipBorder,
      textStyle: { color: chartUi.value.tooltipText },
    },
    legend: {
      data: [
        {
          name: $t('dispatchCenter.waterLevel.targetWaterLevel'),
          icon: 'roundRect',
        },
        {
          name: $t('dispatchCenter.waterLevel.liveRoomCount'),
          icon: 'roundRect',
        },
        {
          name: $t('dispatchCenter.waterLevel.deviceEntryCount'),
          icon: 'roundRect',
        },
        {
          name: $t('dispatchCenter.waterLevel.naturalFlow'),
          icon: 'roundRect',
        },
      ],
      top: 10,
      right: 20,
      textStyle: { color: chartUi.value.legendText, fontSize: 11 },
      itemWidth: 20,
      itemHeight: 12,
    },
    xAxis: {
      type: 'category',
      data: timePoints,
      axisLine: { lineStyle: { color: chartUi.value.axisLine } },
      axisLabel: {
        showMinLabel: true,
        showMaxLabel: true,
        color: (_value: string, index: number) =>
          nowIdx > 0 && index >= nowIdx && !allFuture
            ? chartUi.value.axisLabelMuted
            : chartUi.value.axisLabel,
        fontSize: 10,
        formatter: (value: string) => formatAxisTimeLabel(value),
      },
      splitLine: { show: false },
    },
    yAxis: {
      show: false,
      type: 'value',
      max: yAxisMax,
    },
    dataZoom: [
      {
        type: 'inside',
        xAxisIndex: 0,
        filterMode: 'filter',
        zoomOnMouseWheel: true,
        moveOnMouseMove: true,
        moveOnMouseWheel: true,
        start: startPct,
        end: endPct,
        minSpan: minSpanPct,
      },
      {
        type: 'slider',
        xAxisIndex: 0,
        filterMode: 'filter',
        height: 12,
        bottom: 5,
        start: startPct,
        end: endPct,
        minSpan: minSpanPct,
        borderColor: chartUi.value.zoomBorder,
        backgroundColor: chartUi.value.zoomBg,
        fillerColor: 'rgba(24, 144, 255, 0.3)',
        handleStyle: { color: '#0037ff' },
        textStyle: { color: chartUi.value.zoomText, fontSize: 10 },
        labelFormatter: () => '',
      },
    ],
    series: [
      {
        name: $t('dispatchCenter.waterLevel.targetWaterLevel'),
        type: 'line',
        data: targetLevelData,
        // end：拐角落在新水位生效点（如 16:00），避免 start 画在上一个点（15:59）
        step: 'end',
        symbol: 'none',
        color: '#d30000',
        lineStyle: { color: '#d30000', width: 2, type: 'solid' },
        silent: true,
        z: 6,
        markLine: showMarkLine
          ? {
              silent: true,
              symbol: 'none',
              lineStyle: { color: '#d30000', type: 'dashed', width: 2 },
              data: [
                {
                  xAxis: timePoints[nowIdx],
                  label: {
                    formatter: $t('dispatchCenter.waterLevel.currentTime'),
                    position: 'start',
                    color: '#d30000',
                    fontSize: 11,
                  },
                },
              ],
            }
          : undefined,
      },
      // === 直播间人数（蓝色渐变面积线）===
      {
        name: $t('dispatchCenter.waterLevel.liveRoomCount'),
        type: 'line',
        data: liveData,
        smooth: true,
        symbol: 'none',
        color: '#0037ff',
        lineStyle: { color: '#0037ff', width: 2 },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: 'rgba(24, 144, 255, 0.4)' },
            { offset: 1, color: 'rgba(24, 144, 255, 0.02)' },
          ]),
        },
        z: 3,
      },
      // === 设备进入数量（紫色虚线）===
      {
        name: $t('dispatchCenter.waterLevel.deviceEntryCount'),
        type: 'line',
        data: deviceData,
        smooth: true,
        symbol: 'none',
        color: '#00bc3f',
        z: 3,
      },
      // === 自然流量（绿色虚线）===
      {
        name: $t('dispatchCenter.waterLevel.naturalFlow'),
        type: 'line',
        data: naturalFlowData,
        smooth: true,
        symbol: 'none',
        color: '#F5AE71',
        lineStyle: { color: '#F5AE71', width: 2, type: 'dashed' },
        z: 3,
      },
    ],
  };
}

function renderChart() {
  if (!chartRef.value) return;

  if (!chart) {
    chart = echarts.init(chartRef.value);
  } else {
    // 数据更新前捕获当前 dataZoom 范围与 legend 选中状态，避免 setOption(notMerge=true) 重置用户操作
    const currentOption = chart.getOption() as {
      dataZoom?: Array<{ start?: number; end?: number }>;
      legend?: Array<{ selected?: Record<string, boolean> }>;
    };
    const dz = currentOption?.dataZoom?.[0];
    if (dz && typeof dz.start === 'number' && typeof dz.end === 'number') {
      capturedZoom.value = { start: dz.start, end: dz.end };
    }
    const legendSelected = currentOption?.legend?.[0]?.selected;
    if (legendSelected) {
      capturedLegend.value = { ...legendSelected };
    }
  }

  const option = buildOption();

  // 还原用户操作后的 legend 选中状态
  if (capturedLegend.value) {
    const legend = (option as Record<string, unknown>).legend as Record<string, unknown> | undefined;
    if (legend) {
      legend.selected = capturedLegend.value;
    }
  }

  chart.setOption(option, true);
}

function doResize() {
  if (!chartRef.value?.offsetHeight) return; // skip when collapsed
  chart?.resize({
    animation: { duration: 300, easing: 'quadraticIn' },
  });
}

const handleResize = useDebounceFn(doResize, 200);

onMounted(() => {
  // 延迟初始化：等待 el-splitter 面板布局稳定后再渲染图表
  nextTick(() => {
    setTimeout(() => {
      if (!chartRef.value) return;
      renderChart();
      doResize();

      // 原生右键菜单事件
      chartRef.value.addEventListener(
        'contextmenu',
        (e: MouseEvent) => {
          e.preventDefault();
          showContextMenu(e.clientX, e.clientY);
        },
        { passive: false },
      );
    }, 100);
  });

  // ResizeObserver 监听容器尺寸变化（处理 splitter 拖拽、面板折叠等场景）
  if (chartRef.value) {
    useResizeObserver(chartRef.value, () => {
      if (isFirstRender) {
        isFirstRender = false;
        return;
      }
      handleResize();
    });
  }
});

watch(
  () => [props.chartData, props.waterLevel, props.waterLevelSteps],
  () => renderChart(),
  { deep: true },
);

// 主题切换时重新渲染图表，使文字/UI 颜色跟随
watch(isDark, () => renderChart());

onBeforeUnmount(() => {
  chart?.dispose();
  chart = null;
  // 确保右键菜单全局监听器被移除
  document.removeEventListener('mousedown', onDocumentMouseDown);
  document.removeEventListener('keydown', onKeydown);
  contextMenuVisible.value = false;
  // 清理主题观察器
  themeObserver.disconnect();
});
</script>

<template>
  <div class="water-level-chart-wrap">
    <div ref="chartRef" class="water-level-chart" @click="hideContextMenu"></div>
    <div v-if="!hasChartData" class="water-level-empty">
      {{ $t('dispatchCenter.waterLevel.noData') }}
    </div>
  </div>

  <!-- 右键菜单 -->
  <Teleport to="body">
    <div
      v-if="contextMenuVisible"
      class="water-level-context-menu"
      :style="{ left: contextMenuX + 'px', top: contextMenuY + 'px' }"
      @click.stop
    >
      <div class="context-menu-item" @click="handleSetWaterLevel">
        {{ $t('dispatchCenter.waterLevel.setWaterLevel') }}
      </div>
    </div>
  </Teleport>

  <!-- 设置水位弹窗 -->
  <WaterLevelModal ref="waterLevelModalRef" />
</template>

<style scoped>
.water-level-chart-wrap {
  position: relative;
  width: 100%;
  height: 100%;
  flex: 1;
  min-width: 0;
  min-height: 80px;
}

.water-level-chart {
  width: 100%;
  height: 100%;
  background: var(--el-fill-color-blank);
  border-radius: var(--el-border-radius-base);
}

.water-level-empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  pointer-events: none;
  background: var(--el-fill-color-blank);
  border-radius: var(--el-border-radius-base);
}
</style>

<style>
.water-level-context-menu {
  position: fixed;
  z-index: 9999;
  min-width: 120px;
  background: var(--el-fill-color-blank);
  border: 1px solid var(--border);
  border-radius: var(--el-border-radius-base);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
  padding: 4px 0;
  overflow: hidden;
}

html.dark .water-level-context-menu {
  border-color: rgba(255, 255, 255, 0.15);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.4);
}

.context-menu-item {
  padding: 8px 16px;
  font-size: 13px;
  color: rgba(0, 0, 0, 0.85);
  cursor: pointer;
  user-select: none;
  transition: background-color 0.15s;
}

html.dark .context-menu-item {
  color: rgba(255, 255, 255, 0.85);
}

.context-menu-item:hover {
  background: rgba(24, 144, 255, 0.15);
  color: #000000;
}

html.dark .context-menu-item:hover {
  background: rgba(24, 144, 255, 0.25);
  color: #ffffff;
}
</style>
