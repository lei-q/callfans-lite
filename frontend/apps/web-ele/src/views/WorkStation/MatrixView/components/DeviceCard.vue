<script setup lang="ts">
import { computed, inject, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { Loading, User } from '#/components/AppIcon/element-plus';

import { resolveAccountAvatarSrc } from '#/utils/account-avatar';
import { deviceIpDisplay } from '#/utils/device-ip-display';

import {
  CURRENT_TASK_STATUS,
  MATRIX_DISPLAY_MODE,
  RUNTIME_STATUS,
  getDeviceRuntime,
  hasDevicePermission,
  isDeviceAvailable,
  resolveTaskFooterKind,
} from '../data';
import type { DeviceSlot } from '../data';
import type { MatrixViewContext } from '../composables/useMatrixView';
import PlatformLogo from './PlatformLogo.vue';
import deviceAbnormal from '../svg/device-abnormal.svg?url';
import headerPending from '../svg/header-pending.svg?url';
import messageReminder from '../svg/message-reminder.svg?url';
import robotExecuting from '../svg/robot-executing.svg?url';
import robotExecutingGreen from '../svg/robot-executing-green.svg?url';
import taskCompleted from '../svg/task-completed.svg?url';
import taskFailed from '../svg/task-failed.svg?url';
import taskPending from '../svg/task-pending.svg?url';

const props = defineProps<{
  device: DeviceSlot;
}>();

const ctx = inject<MatrixViewContext>('matrixView')!;
const displayMode = computed(() => ctx.displayMode.value);

/** 框选按此 key 命中设备，必须与 useMatrixView 的选中集口径一致 */
const deviceKey = computed(() => ctx.deviceKey(props.device));

/** 卡片内平台 / 提醒图标统一边长，保证视觉一致 */
const ICON_SIZE = 22;

const noPermission = computed(() => !hasDevicePermission(props.device));
const unavailable = computed(
  () => hasDevicePermission(props.device) && !isDeviceAvailable(props.device),
);

const UNAVAILABLE_REASON_LABEL: Record<string, string> = {
  ADB_UNRESPONSIVE: 'ADB无响应',
  MANUALLY_MARKED: '手动已禁用',
  NO_PROXY: '未配置/未启用代理',
  NOT_REFRESHED: '未执行一键新机',
};
const unavailableHint = computed(() => {
  if (!unavailable.value) return '';
  const reasons = (props.device.availability?.unavailableReasons ?? [])
    .map((r) => UNAVAILABLE_REASON_LABEL[r] || r)
    .filter(Boolean);
  return reasons.length > 0
    ? `不可用：${reasons.join('、')}（仍可点击查看详情）`
    : '不可用（仍可点击查看详情）';
});

const isOperating = computed(() => ctx.isDeviceOperating(props.device));

const cardClass = computed(() => {
  const selected = ctx.isDeviceSelected(props.device);
  const inProject = ctx.isDeviceInActiveProject(props.device);
  const filtered = ctx.isDeviceFiltered(props.device);
  return {
    // 手动选中：主题色高亮；项目范围/编辑中：橙色（不覆盖选中态）
    selected,
    'project-selected': inProject && selected && ctx.projectDeviceSelectionActive.value,
    'project-highlight': inProject && !selected,
    'edit-highlight': ctx.isDeviceInEditingProject(props.device) && !selected,
    // 三种视觉层次：权限模糊 > 不可用透明度 > 筛选未命中弱化 > 正常
    'not-filtered': !filtered,
    unavailable: unavailable.value,
    'no-permission': noPermission.value,
    'is-offline': isOffline.value,
    operating: isOperating.value,
  };
});

/**
 * 主展示账号：
 * - 账号概览 / 信息提醒：严格按当前筛选的社媒平台（appId）从 accounts 取号
 * - 其它模式：取设备上第一个绑定账号
 */
const primary = computed(() => {
  const list = props.device.accounts || [];
  if (
    displayMode.value === MATRIX_DISPLAY_MODE.ACCOUNT ||
    displayMode.value === MATRIX_DISPLAY_MODE.NOTIFICATION
  ) {
    const appId = ctx.accountOverviewAppId.value;
    if (appId == null || appId === '') return null;
    return list.find((p) => p.appId == appId) ?? null;
  }
  return list[0] ?? null;
});

/** 账号概览头像：改写域名；加载失败或用户名脏数据时回落到平台图标 */
const avatarBroken = ref(false);
const primaryAvatarSrc = computed(() => {
  const account = primary.value;
  return resolveAccountAvatarSrc(
    account?.avatarUrl,
    account?.appAccount || account?.handle,
  );
});
watch(primaryAvatarSrc, () => {
  avatarBroken.value = false;
});
const showPrimaryAvatar = computed(
  () => !!primaryAvatarSrc.value && !avatarBroken.value,
);
function onPrimaryAvatarError() {
  avatarBroken.value = true;
}

/** 账号概览 / 信息提醒：未选社媒平台时提示先选平台 */
const needSelectPlatform = computed(
  () =>
    (displayMode.value === MATRIX_DISPLAY_MODE.ACCOUNT ||
      displayMode.value === MATRIX_DISPLAY_MODE.NOTIFICATION) &&
    (ctx.filters.appId === '' || ctx.filters.appId == null),
);

/** 信息提醒：WS unreadCount 汇总；点气泡取未读最多的那条 */
const notifyApps = computed(() => ctx.getDeviceNotifyApps(props.device));
const matchedNotifyApp = computed(() => {
  const apps = notifyApps.value;
  if (!apps.length) return null;
  const name = (primary.value?.appName ?? '').trim();
  if (name) {
    const hit = apps.find((a) => (a.appName ?? '').trim() === name);
    if (hit) return hit;
  }
  return [...apps].sort(
    (a, b) => (b.unreadCount || 0) - (a.unreadCount || 0),
  )[0];
});
const unreadCount = computed(() => {
  const apps = notifyApps.value;
  if (apps.length) {
    return apps.reduce((sum, a) => sum + (Number(a.unreadCount) || 0), 0);
  }
  return primary.value?.unreadCount ?? 0;
});

function onNotifyBadgeClick(e: MouseEvent) {
  e.stopPropagation();
  const row = matchedNotifyApp.value;
  if (!row) return;
  void ctx.handleNotifyBadgeClick(props.device, row);
}

const networkRegionLabel = computed(() => {
  const n = props.device.network;
  if (!n) return '';
  if (n.flag && n.region) return `${n.flag} - ${n.region}`;
  return n.flag || n.region || '';
});

const networkLatencyLabel = computed(() => {
  const n = props.device.network;
  if (!n) return '';
  if (n.speed) return n.speed;
  if (n.latencyMs != null) return `${n.latencyMs}ms`;
  return '';
});

const networkProxyEnabled = computed(() => props.device.network?.proxyEnabled);

/**
 * 底栏：badge 定颜色/图标，text 定文案；IDLE 无底栏图标
 */
const TASK_ICON: Record<string, string> = {
  [CURRENT_TASK_STATUS.FATAL]: taskFailed,
  [CURRENT_TASK_STATUS.RUNNING]: robotExecuting,
  [CURRENT_TASK_STATUS.PENDING]: taskPending,
  [CURRENT_TASK_STATUS.COMPLETED]: taskCompleted,
};

/** 右上角角标：IDLE/COMPLETED 不显示；PENDING/FATAL/RUNNING 显示 */
const HEADER_ICON: Record<string, string> = {
  [CURRENT_TASK_STATUS.PENDING]: headerPending,
  [CURRENT_TASK_STATUS.FATAL]: deviceAbnormal,
  [CURRENT_TASK_STATUS.RUNNING]: robotExecutingGreen,
};

const headerBadge = computed(() =>
  resolveTaskFooterKind(props.device.taskSummary),
);

const taskFooter = computed(() => {
  const summary = props.device.taskSummary;
  const badge = resolveTaskFooterKind(summary);
  if (!badge) return null;

  // IDLE：展示接口文案（如「今日无任务」），无角标图标
  if (badge === CURRENT_TASK_STATUS.IDLE) {
    return { badge, icon: null, text: summary?.text || '' };
  }

  return {
    badge,
    icon: TASK_ICON[badge] ?? null,
    text: summary?.text || '',
  };
});

const headerTaskIcon = computed(() => {
  const badge = headerBadge.value;
  if (
    !badge ||
    badge === CURRENT_TASK_STATUS.IDLE ||
    badge === CURRENT_TASK_STATUS.COMPLETED
  ) {
    return null;
  }
  return HEADER_ICON[badge] ?? null;
});

/** 关机：runtime === OFFLINE（右上角显示关机图标，cornerHintText 作为悬浮原因） */
const isOffline = computed(() => {
  // 空槽位没有真实设备（id / IP 都为空），不算关机
  if (!props.device.id && !props.device.deviceIp) return false;
  const runtime = getDeviceRuntime(props.device);
  return (
    runtime === RUNTIME_STATUS.OFFLINE ||
    props.device.effectiveStatus === RUNTIME_STATUS.OFFLINE
  );
});

/** 接口给的原因文案（关机 / 无代理 / 无响应等） */
const cornerHintText = computed(() =>
  (props.device.cornerHintText ?? '').trim(),
);

/** 非关机：有原因才显示问号；关机优先显示关机图标 */
const cornerHint = computed(() =>
  isOffline.value ? '' : cornerHintText.value,
);

/** 关机悬浮文案：原因（有值时）+ 已关机 */
const offlineHint = computed(() => {
  const off = $t('matrixView.card.poweredOff');
  return cornerHintText.value ? `${cornerHintText.value} ${off}` : off;
});
function handleClick(e: MouseEvent) {
  e.stopPropagation();
  if (ctx.projectEditMode.value) {
    ctx.toggleDeviceInProject(props.device);
    return;
  }
  ctx.selectDevice(props.device, {
    shift: e.shiftKey,
    ctrl: e.ctrlKey || e.metaKey,
  });
}
</script>

<template>
  <div
    class="device-card"
    :class="cardClass"
    :data-device-key="deviceKey"
    :title="unavailableHint || undefined"
    @click="handleClick"
  >
    <div v-if="isOperating" class="card-op-loading" @click.stop>
      <el-icon class="is-loading" :size="22">
        <Loading />
      </el-icon>
    </div>
    <div class="card-header">
      <span class="slot">#{{ `${device.slotNumber}`.padStart(2, '0') }}</span>
      <span class="ip">{{ device.id ? deviceIpDisplay(device.deviceIp, device.chipCode) : device.deviceIp }}</span>
      <span
        v-if="device.shared"
        class="shared-owner-tag"
        :title="$t('matrixView.card.sharedFrom', { name: device.sharedOwnerNodeName || '' })"
      >
        {{ $t('matrixView.card.sharedFrom', { name: device.sharedOwnerNodeName || '' }) }}
      </span>
      <!-- 关机：右上角关机图标，悬浮展示原因（cornerHintText 有值时） -->
      <el-tooltip
        v-if="isOffline"
        :content="offlineHint"
        placement="top"
        popper-class="matrix-hint-tooltip"
      >
        <span class="header-status header-status--off" @click.stop>
          <svg viewBox="0 0 20 20" fill="none" aria-hidden="true">
            <path
              d="M10 2.2v6.6"
              stroke="currentColor"
              stroke-width="1.625"
              stroke-linecap="round"
            />
            <path
              d="M15.3 4.7a7.5 7.5 0 1 1-10.6 0"
              stroke="currentColor"
              stroke-width="1.625"
              stroke-linecap="round"
            />
          </svg>
        </span>
      </el-tooltip>
      <!-- 非关机：有原因显示问号，悬浮展示原因 -->
      <el-tooltip
        v-else-if="cornerHint"
        :content="cornerHint"
        placement="top"
        popper-class="matrix-hint-tooltip"
      >
        <span class="header-status header-status--hint" @click.stop>
          <svg viewBox="0 0 20 20" fill="none" aria-hidden="true">
            <path
              d="M7.55 7.5a2.45 2.45 0 1 1 3.4 2.25c-.6.3-.95.85-.95 1.5v.35"
              stroke="currentColor"
              stroke-width="1.625"
              stroke-linecap="round"
            />
            <circle cx="10" cy="14.4" r="1" fill="currentColor" />
          </svg>
        </span>
      </el-tooltip>
      <!-- 右上角仅按 taskSummary.badge：IDLE 不显示，其余四种任务态角标 -->
      <img
        v-else-if="headerTaskIcon"
        class="header-task-icon"
        :class="{ 'is-fatal': headerBadge === CURRENT_TASK_STATUS.FATAL }"
        :src="headerTaskIcon"
        alt=""
        draggable="false"
      />
    </div>

    <div class="card-body">
      <!-- 关联状态：平台图标统一尺寸、居中对齐；不可用仅靠外层样式，不改内容 -->
      <template v-if="displayMode === MATRIX_DISPLAY_MODE.BINDING">
        <div
          v-if="device.accounts.length"
          class="apps"
          :class="{ 'apps-grid': device.accounts.length > 4 }"
        >
          <el-tooltip
            v-for="p in device.accounts.slice(0, 8)"
            :key="`${p.appId}-${p.accountId}`"
            :content="p.appAccount || p.handle || ''"
            :disabled="!p.appAccount && !p.handle"
            placement="top"
            :show-after="120"
          >
            <PlatformLogo :account="p" :size="ICON_SIZE" />
          </el-tooltip>
        </div>
        <span v-else class="empty">—</span>
      </template>

      <!-- 账号概览：仅展示当前单选社媒平台的账号状态 -->
      <template v-else-if="displayMode === MATRIX_DISPLAY_MODE.ACCOUNT">
        <span v-if="needSelectPlatform" class="empty muted">
          {{ $t('matrixView.card.selectPlatform') }}
        </span>
        <div v-else-if="primary" class="profile">
          <div v-if="showPrimaryAvatar" class="avatar avatar-img">
            <img
              :key="primaryAvatarSrc"
              :src="primaryAvatarSrc"
              alt=""
              draggable="false"
              @error="onPrimaryAvatarError"
            />
          </div>
          <div v-else class="avatar avatar-logo">
            <PlatformLogo :account="primary" :size="22">
              <User class="avatar-default" aria-hidden="true" />
            </PlatformLogo>
          </div>
          <div class="profile-info">
            <div class="uname">{{ primary.handle }}</div>
            <div class="meta">{{ primary.riskLevel }}</div>
          </div>
        </div>
        <span v-else class="empty">{{ $t('matrixView.card.unbound') }}</span>
      </template>

      <!-- 网络质量：主文案后跟启用态，只渲染一处 -->
      <template v-else-if="displayMode === MATRIX_DISPLAY_MODE.NETWORK">
        <div v-if="device.network" class="network">
          <div
            v-if="networkRegionLabel && networkLatencyLabel"
            class="region"
          >
            {{ networkRegionLabel }}
          </div>
          <div :class="networkLatencyLabel ? 'latency' : 'region'">
            {{
              networkLatencyLabel ||
              networkRegionLabel ||
              $t('matrixView.card.noProxy')
            }}
            <span
              v-if="networkProxyEnabled != null"
              class="proxy-state"
              :class="networkProxyEnabled ? 'is-on' : 'is-off'"
            >
              （{{
                networkProxyEnabled
                  ? $t('matrixView.card.proxyEnabled')
                  : $t('matrixView.card.proxyDisabled')
              }}）
            </span>
          </div>
        </div>
        <span v-else class="empty">{{ $t('matrixView.card.noProxy') }}</span>
      </template>

      <!-- 信息提醒：须先选社媒平台；平台图标 + 聊天图标；有未读再出角标；点击走 notify-alert -->
      <template v-else-if="displayMode === MATRIX_DISPLAY_MODE.NOTIFICATION">
        <span v-if="needSelectPlatform" class="empty muted">
          {{ $t('matrixView.card.selectPlatform') }}
        </span>
        <div v-else-if="primary" class="reminder">
          <span class="reminder-slot">
            <PlatformLogo :account="primary" :size="ICON_SIZE" />
          </span>
          <button
            type="button"
            class="reminder-badge"
            @click="onNotifyBadgeClick($event)"
          >
            <img
              class="reminder-icon"
              :src="messageReminder"
              alt=""
              draggable="false"
            />
            <i v-if="unreadCount" class="count">
              {{ unreadCount > 99 ? '99+' : unreadCount }}
            </i>
          </button>
        </div>
        <span v-else class="empty muted">—</span>
      </template>

    </div>

    <!-- 始终占位，保证有/无底栏时中间 icon 横向对齐 -->
    <div
      class="card-footer"
      :class="[taskFooter?.badge, { empty: !taskFooter }]"
    >
      <template v-if="taskFooter">
        <!-- COMPLETED：绿色勾 -->
        <svg
          v-if="taskFooter.badge === CURRENT_TASK_STATUS.COMPLETED"
          class="ft-icon"
          viewBox="0 0 16 16"
          fill="none"
          aria-hidden="true"
        >
          <path
            d="M3.2 8.2L6.6 11.6L12.8 4.4"
            stroke="currentColor"
            stroke-width="1.6"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
        </svg>
        <!-- RUNNING：主题色机器人 -->
        <svg
          v-else-if="taskFooter.badge === CURRENT_TASK_STATUS.RUNNING"
          class="ft-icon"
          viewBox="0 0 26 26"
          fill="none"
          aria-hidden="true"
        >
          <path
            d="M20.0417 9.75H5.95833C5.36002 9.75 4.875 10.235 4.875 10.8333V21.6667C4.875 22.265 5.36002 22.75 5.95833 22.75H20.0417C20.64 22.75 21.125 22.265 21.125 21.6667V10.8333C21.125 10.235 20.64 9.75 20.0417 9.75Z"
            fill="currentColor"
            stroke="currentColor"
            stroke-width="1.625"
          />
          <path
            d="M9.20833 15.1667C9.80664 15.1667 10.2917 14.6816 10.2917 14.0833C10.2917 13.485 9.80664 13 9.20833 13C8.61002 13 8.125 13.485 8.125 14.0833C8.125 14.6816 8.61002 15.1667 9.20833 15.1667Z"
            fill="#fff"
          />
          <path
            d="M16.7904 15.1667C17.3887 15.1667 17.8737 14.6816 17.8737 14.0833C17.8737 13.485 17.3887 13 16.7904 13C16.1921 13 15.707 13.485 15.707 14.0833C15.707 14.6816 16.1921 15.1667 16.7904 15.1667Z"
            fill="#fff"
          />
          <path
            d="M10.8333 17.333C10.235 17.333 9.75 17.818 9.75 18.4163C9.75 19.0147 10.235 19.4997 10.8333 19.4997V17.333ZM15.1667 19.4997C15.765 19.4997 16.25 19.0147 16.25 18.4163C16.25 17.818 15.765 17.333 15.1667 17.333V19.4997ZM10.8333 19.4997H15.1667V17.333H10.8333V19.4997Z"
            fill="#fff"
          />
          <path
            d="M13 5.41699V9.75033"
            stroke="currentColor"
            stroke-width="1.625"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
          <path
            d="M2.16797 14.083V18.4163"
            stroke="currentColor"
            stroke-width="1.625"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
          <path
            d="M23.832 14.083V18.4163"
            stroke="currentColor"
            stroke-width="1.625"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
          <path
            d="M13.0013 5.41667C13.5996 5.41667 14.0846 4.93164 14.0846 4.33333C14.0846 3.73502 13.5996 3.25 13.0013 3.25C12.403 3.25 11.918 3.73502 11.918 4.33333C11.918 4.93164 12.403 5.41667 13.0013 5.41667Z"
            stroke="currentColor"
            stroke-width="1.625"
          />
        </svg>
        <!-- PENDING：沙漏跟随文字色 -->
        <svg
          v-else-if="taskFooter.badge === CURRENT_TASK_STATUS.PENDING"
          class="ft-icon"
          viewBox="0 0 15 15"
          fill="none"
          aria-hidden="true"
        >
          <path
            d="M2.1875 1.25H12.8125"
            stroke="currentColor"
            stroke-width="1.33333"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
          <path
            d="M2.1875 13.75H12.8125"
            stroke="currentColor"
            stroke-width="1.33333"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
          <path
            d="M3.4375 13.75C4.27084 9.5816 5.625 7.49825 7.5 7.5C9.375 7.50175 10.7292 9.58506 11.5625 13.75H3.4375Z"
            stroke="currentColor"
            stroke-width="1.33333"
            stroke-linejoin="round"
          />
          <path
            d="M11.5625 1.25C10.7292 5.41841 9.375 7.50175 7.5 7.5C5.625 7.49825 4.27084 5.41494 3.4375 1.25H11.5625Z"
            stroke="currentColor"
            stroke-width="1.33333"
            stroke-linejoin="round"
          />
        </svg>
        <img
          v-else-if="taskFooter.icon"
          class="ft-icon"
          :src="taskFooter.icon"
          alt=""
          draggable="false"
        />
        <span class="ft-text">{{ taskFooter.text }}</span>
      </template>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.device-card {
  position: relative;
  display: flex;
  flex: 0 0 auto;
  flex-direction: column;
  width: 188px;
  min-width: 188px;
  max-width: 188px;
  height: 136px;
  padding: 8px 12px;
  overflow: hidden;
  cursor: pointer;
  user-select: none;
  /* 卡片：白底 + 发丝线 + 悬停轻浮起 */
  background: var(--surface, #fff);
  border: 1px solid var(--line, #e7ebf0);
  border-radius: 12px;
  box-shadow: var(--shadow-1, 0 1px 2px rgb(15 23 42 / 5%));
  transition:
    border-color 0.15s,
    box-shadow 0.15s,
    transform 0.15s,
    opacity 0.15s;

  &:hover {
    border-color: var(--line-strong, #dce3ec);
    box-shadow: var(--shadow-2, 0 10px 24px -16px rgb(15 23 42 / 18%));
    transform: translateY(-1px);
  }

  /* 选中：主题色描边 + 外圈光晕 */
  &.selected {
    border-color: var(--brand, var(--el-color-primary));
    box-shadow:
      0 0 0 2px rgb(79 70 229 / 16%),
      var(--shadow-2, 0 10px 24px -16px rgb(15 23 42 / 18%));
  }

  /* 关机：略灰于在线白底，只做轻微区分（选中/悬停也保持） */
  &.is-offline {
    background: var(--surface-2, #f7f8fa);
  }

  &.is-offline.selected {
    border-color: var(--el-color-primary);
    box-shadow: 0 0 0 1px
      color-mix(in srgb, var(--el-color-primary) 25%, transparent);
  }

  &.operating {
    pointer-events: none;
  }

  .card-op-loading {
    position: absolute;
    inset: 0;
    z-index: 5;
    display: flex;
    align-items: center;
    justify-content: center;
    /* 用 el-icon 默认字色，不强制主题色 */
    color: var(--el-text-color-regular);
    pointer-events: none;
    background: rgb(255 255 255 / 55%);
    border-radius: inherit;
  }

  &.project-highlight,
  &.edit-highlight {
    border-color: #e6a23c;
  }

  &.selected.project-selected {
    border-color: #1677ff;
  }

  /* 未筛选（浅色）：淡灰雾 + 细颗粒；选中时仍保留灰度，仅叠加选中边框 */
  &.not-filtered {
    &::before {
      position: absolute;
      inset: 0;
      z-index: 2;
      pointer-events: none;
      content: '';
      border-radius: inherit;
      background: rgb(0 0 0 / 9%);
    }

    &::after {
      position: absolute;
      inset: 0;
      z-index: 3;
      pointer-events: none;
      content: '';
      border-radius: inherit;
      opacity: 0.28;
      background-image: url("data:image/svg+xml,%3Csvg viewBox='0 0 200 200' xmlns='http://www.w3.org/2000/svg'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='0.95' numOctaves='3' stitchTiles='stitch'/%3E%3C/filter%3E%3Crect width='100%25' height='100%25' filter='url(%23n)'/%3E%3C/svg%3E");
      background-size: 70px 70px;
      mix-blend-mode: multiply;
    }
  }

  /* 不可用：整卡弱化样式，不展示原因码 */
  &.unavailable {
    cursor: pointer;
    opacity: 0.55;

    .card-header {
      .slot,
      .ip {
        color: var(--el-text-color-placeholder);
      }
    }
  }

  /* 无权限：整卡灰底 + 内容模糊，不加文案 */
  &.no-permission {
    cursor: not-allowed;
    background: #d0d0d0;
    border-color: #c8c8c8;

    .card-header,
    .card-body,
    .card-footer {
      filter: blur(3px);
      opacity: 0.55;
    }
  }
}

/* 暗色：卡片亮于画布，描边和阴影跟随主题变量 */
html.dark .device-card {
  background: var(--surface, #151a23);
  border-color: var(--line, #232a36);
  box-shadow: var(--shadow-1, 0 1px 2px rgb(0 0 0 / 30%));

  .card-op-loading {
    background: rgb(0 0 0 / 45%);
  }

  &:hover {
    border-color: var(--line-strong, #2c3542);
    box-shadow: var(--shadow-2, 0 10px 24px -16px rgb(0 0 0 / 55%));
  }

  &.selected {
    border-color: var(--brand, var(--el-color-primary));
    box-shadow:
      0 0 0 2px rgb(45 212 191 / 22%),
      var(--shadow-2, 0 10px 24px -16px rgb(0 0 0 / 55%));
  }

  /* 关机：暗色下略亮于在线卡，选中/悬停也保持 */
  &.is-offline {
    background: var(--surface-2, #11161f);
  }

  &.is-offline.selected {
    border-color: var(--brand, var(--el-color-primary));
    box-shadow: 0 0 0 2px rgb(45 212 191 / 22%);
  }

  &.project-highlight,
  &.edit-highlight {
    border-color: #e6a23c;
  }

  &.selected.project-selected {
    border-color: #409eff;
  }

  &.not-filtered {
    &::before {
      background: rgb(255 255 255 / 8%);
    }

    &::after {
      opacity: 0.45;
      mix-blend-mode: soft-light;
    }
  }

  &.no-permission {
    background: #3a3a3a;
    border-color: transparent;

    .card-header,
    .card-body,
    .card-footer {
      filter: blur(3px);
      opacity: 0.5;
    }
  }
}

.card-header {
  display: flex;
  flex-shrink: 0;
  gap: 6px;
  align-items: center;
  /* 实线通栏贴边（负边距抵消 padding） */
  margin: 0 -12px;
  padding: 0 12px 8px;
  border-bottom: 1px solid var(--el-border-color-lighter);

  .slot {
    flex-shrink: 0;
    color: #fff;
    font-size: 12px;
    font-weight: 700;
    line-height: 1.2;
  }

  .ip {
    flex: 1;
    overflow: hidden;
    color: #fff;
    font-size: 11px;
    font-weight: 600;
    line-height: 1.2;
    text-align: center;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.header-task-icon {
  display: block;
  flex-shrink: 0;
  width: 20px;
  height: 20px;

  &.is-fatal {
    width: 16px;
    height: 16px;
  }
}

/* 右上角状态图标：问号（有原因）/ 关机，统一 18px、同一套描边风格 */
.header-status {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  box-sizing: border-box;
  width: 18px;
  height: 18px;
  color: #4e5969;
  cursor: pointer;
  background: #f2f3f5;
  border: 1px solid #d0d3da;
  border-radius: 50%;

  svg {
    display: block;
    width: 14px;
    height: 14px;
  }

  /* 关机图标线条占比更大，缩一点让两个图标视觉大小一致 */
  &.header-status--off svg {
    width: 12px;
    height: 12px;
  }
}

html.dark .header-status {
  color: #d6dae2;
  background: #333843;
  border-color: #525863;
}

/* 浅色主题：白字不可读，改回主/次文字色 */
html:not(.dark) .card-header {
  .slot {
    color: var(--el-text-color-primary);
  }

  .ip {
    color: var(--el-text-color-regular);
  }
}

html:not(.dark) .device-card.unavailable .card-header {
  .slot,
  .ip {
    color: var(--el-text-color-placeholder);
  }
}

.card-body {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  min-height: 0;
  padding: 6px 0;
}

.apps {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  justify-content: center;
  width: 100%;
  min-height: 24px;
}

.apps-grid {
  display: grid;
  grid-template-columns: repeat(4, 24px);
  gap: 6px;
  place-items: center;
  justify-content: center;
}

.reminder {
  display: flex;
  gap: 10px;
  align-items: center;
  justify-content: center;
  width: 100%;
  overflow: visible;

  .reminder-slot,
  .reminder-badge {
    position: relative;
    display: flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 28px;
    height: 28px;
    padding: 0;
    overflow: visible;
    cursor: pointer;
    background: transparent;
    border: none;
  }

  .reminder-icon {
    display: block;
    width: 24px;
    height: 24px;
    object-fit: contain;
  }

  .count {
    position: absolute;
    top: -4px;
    right: -6px;
    z-index: 1;
    box-sizing: border-box;
    min-width: 16px;
    height: 16px;
    padding: 0 4px;
    color: #fff;
    font-size: 9px;
    font-weight: 700;
    line-height: 16px;
    text-align: center;
    pointer-events: none;
    background: #d40000;
    border-radius: 999px;
  }
}

.profile {
  display: flex;
  gap: 10px;
  align-items: center;
  width: 100%;

  .avatar {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 36px;
    height: 36px;
    overflow: hidden;
    color: #fff;
    font-size: 13px;
    font-weight: 700;
    background: linear-gradient(135deg, #5b8def, #7c5cbf);
    border-radius: var(--el-border-radius-base);
  }

  .avatar-img {
    background: var(--el-fill-color-darker);

    img {
      display: block;
      width: 100%;
      height: 100%;
      object-fit: cover;
    }
  }

  .avatar-logo {
    background: transparent;
  }

  .avatar-default {
    box-sizing: border-box;
    width: 100%;
    height: 100%;
    padding: 7px;
    background: var(--el-text-color-placeholder);
    border-radius: 50%;
  }

  .profile-info {
    display: flex;
    flex: 1;
    flex-direction: column;
    gap: 3px;
    min-width: 0;
  }

  .uname {
    overflow: hidden;
    font-size: 12px;
    font-weight: 700;
    line-height: 1.25;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .meta,
  .tags {
    overflow: hidden;
    color: var(--el-text-color-regular);
    font-size: 10px;
    line-height: 1.25;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.network {
  text-align: center;

  .region {
    color: var(--el-text-color-primary);
    font-size: 12px;
    line-height: 1.3;
  }

  .latency {
    margin-top: 4px;
    color: var(--matrix-success, #00d952);
    font-size: 14px;
    font-weight: 700;
  }

  /* 启用/未启用字号字重固定，不继承 latency 的 14px/700 */
  .proxy-state {
    font-size: 12px;
    font-weight: 400;

    &.is-on {
      color: var(--matrix-success, #00d952);
    }

    &.is-off {
      color: var(--el-text-color-secondary);
    }
  }
}

.empty {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  text-align: center;

  &.muted {
    opacity: 0.7;
  }
}

.card-footer {
  display: flex;
  flex-shrink: 0;
  gap: 4px;
  align-items: center;
  justify-content: center;
  box-sizing: border-box;
  min-height: 24px;
  margin: 0 -12px;
  padding: 8px 12px 0;
  overflow: hidden;
  font-size: 11px;
  font-weight: 600;
  line-height: 1.2;
  text-align: center;
  background: transparent;
  border-top: 1px solid var(--el-border-color-lighter);

  &.empty {
    visibility: hidden;
  }

  .ft-icon {
    display: block;
    flex-shrink: 0;
    width: 12px;
    height: 12px;
  }

  .ft-text {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  /* IDLE：灰色 */
  &.IDLE {
    color: var(--el-text-color-secondary);

    .ft-text {
      color: var(--el-text-color-secondary);
    }
  }

  /* PENDING：待执行 · 黄 */
  &.PENDING {
    color: #e6a23c;
  }

  /* COMPLETED：今日任务全完成 · 绿 */
  &.COMPLETED {
    color: #009938;

    .ft-text {
      color: #009938;
    }
  }

  /* FATAL：有失败任务 · 红（空心圆 + !，与原型一致） */
  &.FATAL {
    color: #ed0000;

    .ft-text {
      color: #ed0000;
    }

    .ft-icon {
      width: 14px;
      height: 14px;
    }
  }

  /* RUNNING：执行中 · 绿色 */
  &.RUNNING {
    color: var(--matrix-success, #00d952);

    .ft-icon {
      width: 16px;
      height: 16px;
    }
  }
}

.card-header .shared-owner-tag {
  flex-shrink: 1;
  min-width: 0;
  padding: 1px 5px;
  overflow: hidden;
  font-size: 11px;
  line-height: 16px;
  color: #4b4bd6;
  text-overflow: ellipsis;
  white-space: nowrap;
  background: #eef0ff;
  border-radius: 4px;
}
</style>
