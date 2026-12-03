<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';
import { echarts, type ECOption } from '@vben/plugins/echarts';

type ChartColumn = {
  label: string;
  prop: string;
};

const props = withDefaults(
  defineProps<{
    columns?: ChartColumn[];
    infoData?: Array<Record<string, any>>;
  }>(),
  {
    columns: () => [],
    infoData: () => [],
  },
);

const chartRef = ref<HTMLDivElement>();
let chart: ReturnType<typeof echarts.init> | null = null;

function renderChart() {
  if (!chartRef.value) return;

  const list = props.infoData || [];
  const xData = list.map((item) => item.accountDate);
  const yData = list.map((item) => item.totalActiveTime || 0);
  const hasValueExceeding24 = yData.some((value) => Number(value) > 20 * 60);

  if (!chart) {
    chart = echarts.init(chartRef.value);
  }

  const option: ECOption = {
    grid: {
      top: '60px',
    },
    title: {
      text: $t('account.userInfo.onlineActivity'),
      left: 'left',
      top: 'top',
      textStyle: {
        color: 'rgba(0, 0, 0, 0.65)',
        fontSize: 14,
        fontWeight: '400',
      },
    },
    tooltip: {
      trigger: 'axis',
      axisPointer: {
        type: 'cross',
      },
      formatter: (params: any) => {
        const point = Array.isArray(params) ? params[0] : params;
        const name = point?.name;
        const infoItem = list.find((item) => item.accountDate === name);
        if (!infoItem) return '';

        return props.columns
          .map((col, index) => {
            const value = infoItem[`${col.prop}Format`] ?? infoItem[col.prop] ?? 0;
            const suffix = col.prop === 'totalActiveTime' ? 'm' : '';
            const prefix = index ? '<br/> ' : '';
            return `${prefix}<span style="display: inline-block;min-width: 80px;">${col.label}</span>：${value}${suffix}`;
          })
          .join('');
      },
    },
    xAxis: {
      type: 'category',
      data: xData,
    },
    yAxis: {
      type: 'value',
      axisLabel: {
        formatter: '{value}m',
      },
      splitLine: {
        show: false,
      },
      axisLine: {
        show: true,
      },
      max: hasValueExceeding24 ? 1440 : undefined,
    },
    series: [
      {
        data: yData,
        type: 'line',
      },
    ],
  };

  chart.setOption(option, true);
}

onMounted(() => {
  renderChart();
  window.addEventListener('resize', renderChart);
});

watch(
  () => [props.infoData, props.columns],
  () => {
    renderChart();
  },
  { deep: true },
);

onBeforeUnmount(() => {
  window.removeEventListener('resize', renderChart);
  chart?.dispose();
  chart = null;
});
</script>

<template>
  <div
    v-if="infoData?.length"
    ref="chartRef"
    class="user-info-echarts"
  ></div>
</template>

<style scoped>
.user-info-echarts {
  width: 100%;
  height: 300px;
}
</style>
