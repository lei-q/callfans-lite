<script setup lang="ts">
import type { MatrixViewContext } from '../composables/useMatrixView';

import { computed, inject } from 'vue';

import { $t } from '@vben/locales';

import { Refresh } from '@element-plus/icons-vue';

const ctx = inject<MatrixViewContext>('matrixView')!;
const {
  filterSummary,
  filterSummaryLoaded,
  globalStats,
  refreshData,
  statsLoaded,
  statsLoading,
} = ctx;

interface MetricItem {
  value: number;
  label: string;
  /** 口径说明，鼠标悬浮展示 */
  tip: string;
}

const deviceMetrics = computed<MetricItem[]>(() => [
  {
    value: globalStats.value.devices.total,
    label: $t('matrixView.stats.total'),
    tip: $t('matrixView.stats.tips.deviceTotal'),
  },
  {
    value: globalStats.value.devices.available,
    label: $t('matrixView.stats.available'),
    tip: $t('matrixView.stats.tips.deviceAvailable'),
  },
  {
    value: globalStats.value.devices.unavailable,
    label: $t('matrixView.stats.unavailable'),
    tip: $t('matrixView.stats.tips.deviceUnavailable'),
  },
  {
    value: globalStats.value.devices.anomaly,
    label: $t('matrixView.stats.abnormal'),
    tip: $t('matrixView.stats.tips.deviceAnomaly'),
  },
  {
    value: globalStats.value.devices.running,
    label: $t('matrixView.stats.running'),
    tip: $t('matrixView.stats.tips.deviceRunning'),
  },
  {
    value: globalStats.value.devices.maxConcurrency,
    label: $t('matrixView.stats.maxConcurrency'),
    tip: $t('matrixView.stats.tips.maxConcurrency'),
  },
]);

const accountMetrics = computed<MetricItem[]>(() => [
  {
    value: globalStats.value.accounts.total,
    label: $t('matrixView.stats.total'),
    tip: $t('matrixView.stats.tips.accountTotal'),
  },
  {
    value: globalStats.value.accounts.bound,
    label: $t('matrixView.stats.bound'),
    tip: $t('matrixView.stats.tips.accountBound'),
  },
  {
    value: globalStats.value.accounts.unbound,
    label: $t('matrixView.stats.unbound'),
    tip: $t('matrixView.stats.tips.accountUnbound'),
  },
  {
    value: globalStats.value.accounts.anomaly,
    label: $t('matrixView.stats.abnormal'),
    tip: $t('matrixView.stats.tips.accountAnomaly'),
  },
]);

const networkMetrics = computed<MetricItem[]>(() => [
  {
    value: globalStats.value.networks.total,
    label: $t('matrixView.stats.total'),
    tip: $t('matrixView.stats.tips.networkTotal'),
  },
  {
    value: globalStats.value.networks.normal,
    label: $t('matrixView.stats.normal'),
    tip: $t('matrixView.stats.tips.networkNormal'),
  },
  {
    value: globalStats.value.networks.expiringSoon,
    label: $t('matrixView.stats.expiring'),
    tip: $t('matrixView.stats.tips.networkExpiring'),
  },
  {
    value: globalStats.value.networks.offline,
    label: $t('matrixView.stats.offline'),
    tip: $t('matrixView.stats.tips.networkOffline'),
  },
]);
</script>

<template>
  <div class="stats-overview" :aria-busy="statsLoading">
    <!-- 设备总览：仅展示，不可点击筛选 -->
    <div class="stats-card device-stats-card">
      <div class="card-title">{{ $t('matrixView.stats.deviceTitle') }}</div>
      <div class="metrics">
        <div v-for="item in deviceMetrics" :key="item.label" class="metric">
          <span class="num" :class="{ 'is-placeholder': !statsLoaded }">
            {{ statsLoaded ? item.value : '-' }}
          </span>
          <span class="label">{{ item.label }}</span>
        </div>
      </div>
      <div v-if="!statsLoaded || !filterSummaryLoaded" class="filter-tip">
        -
      </div>
      <div v-else class="filter-tip">
        {{
          $t('matrixView.stats.filterTip', {
            count: filterSummary.count,
            max: filterSummary.maxConcurrent,
          })
        }}
      </div>
    </div>

    <!-- 账号总览：仅展示 -->
    <div class="stats-card">
      <div class="card-title">{{ $t('matrixView.stats.accountTitle') }}</div>
      <div class="metrics">
        <div v-for="item in accountMetrics" :key="item.label" class="metric">
          <span class="num" :class="{ 'is-placeholder': !statsLoaded }">
            {{ statsLoaded ? item.value : '-' }}
          </span>
          <span class="label">{{ item.label }}</span>
        </div>
      </div>
    </div>

    <!-- 网络总览：仅展示 -->
    <div class="stats-card">
      <div class="card-title">{{ $t('matrixView.stats.networkTitle') }}</div>
      <div class="metrics">
        <div v-for="item in networkMetrics" :key="item.label" class="metric">
          <span class="num" :class="{ 'is-placeholder': !statsLoaded }">
            {{ statsLoaded ? item.value : '-' }}
          </span>
          <span class="label">{{ item.label }}</span>
        </div>
      </div>
    </div>

    <el-tooltip
      :content="$t('matrixView.stats.refreshTooltip')"
      placement="top"
    >
      <button
        type="button"
        class="refresh-btn"
        :class="{ 'is-loading': statsLoading }"
        :aria-label="$t('matrixView.stats.refreshTooltip')"
        @click="refreshData"
      >
        <el-icon :size="18"><Refresh /></el-icon>
      </button>
    </el-tooltip>
  </div>
</template>

<style lang="scss" scoped>
.stats-overview {
  display: flex;
  gap: 12px;
  align-items: stretch;
}

.stats-card {
  display: grid;
  /* 固定三行：标题 / 指标 / 提示。无提示的卡片补一个等高空行占位，三卡指标行同高贴顶 */
  flex: 1;
  grid-template-rows: auto auto 18px;
  gap: 8px;
  align-content: start;
  min-width: 0;
  padding: 14px 18px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);

  &.device-stats-card {
    flex: 1.6;
  }
}

/* 标题 / 指标行 / 绿字：同一左缘 */
.card-title,
.metrics,
.filter-tip {
  margin: 0;
  padding: 0;
}

.card-title {
  color: var(--ink-3, var(--el-text-color-secondary));
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.04em;
  line-height: 1.2;
}

/* 指标做成小方块：数字在上、标签在下，窗口变窄时自动换列，不会被挤成两行数字 */
.metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(56px, 1fr));
  gap: 10px 8px;
  width: 100%;
  align-content: start;
}

.metric {
  display: flex;
  flex-direction: column;
  gap: 2px;
  align-items: flex-start;
  min-width: 0;
  white-space: nowrap;

  .num {
    color: var(--ink, var(--el-text-color-primary));
    font-family: inherit;
    font-size: 22px;
    font-weight: 650;
    letter-spacing: -0.02em;
    line-height: 1.1;
  }

  .label {
    color: var(--ink-3, var(--el-text-color-secondary));
    font-size: 11.5px;
    font-weight: 400;
    line-height: 1.2;
  }

  .num.is-placeholder {
    color: var(--el-text-color-placeholder);
    font-weight: 400;
  }
}

.filter-tip {
  overflow: hidden;
  color: var(--brand, var(--el-color-primary));
  font-size: 12px;
  line-height: 1.3;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.refresh-btn {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  color: var(--ink-3, var(--el-text-color-regular));
  cursor: pointer;
  background: var(--surface, var(--el-bg-color));
  border: 1px solid var(--line, var(--el-border-color-lighter));
  border-radius: 10px;
  box-shadow: var(--shadow-1);
  align-self: center;
  transition:
    color 0.2s,
    border-color 0.2s,
    background 0.2s;

  &:hover {
    color: var(--brand, var(--el-color-primary));
    border-color: color-mix(
      in srgb,
      var(--brand, var(--el-color-primary)) 40%,
      transparent
    );
    background: var(--brand-soft, hsl(var(--primary) / 8%));
  }

  &.is-loading :deep(.el-icon) {
    animation: stats-spin 0.9s linear infinite;
  }
}

@keyframes stats-spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 1500px) {
  .stats-overview {
    gap: 8px;
  }

  .stats-card {
    padding: 12px 14px;
  }

  .metrics {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(52px, 1fr));
    gap: 6px 8px;
    align-items: start;
    overflow: visible;
  }

  .metric {
    flex-direction: column;
    align-items: flex-start;
    gap: 2px;

    .num {
      font-size: 22px;
    }

    .label {
      padding-bottom: 0;
      font-size: 11px;
    }
  }
}

@media (prefers-reduced-motion: reduce) {
  .refresh-btn.is-loading :deep(.el-icon) {
    animation: none;
  }
}
</style>
