<script lang="ts" setup>
import { computed, ref, watch } from 'vue';

import {
  Bell,
  CircleCloseFilled,
  Monitor,
  Setting,
  WarningFilled,
} from '@element-plus/icons-vue';
import { $t } from '@vben/locales';
import { useAccessStore } from '@vben/stores';

import { type NotifyCategory, useNotifyStore } from '#/store/notify';

defineOptions({ name: 'NotificationCenter' });

const notifyStore = useNotifyStore();
const accessStore = useAccessStore();
const open = ref(false);
const drawerOpen = ref(false);

type TabKey = 'all' | NotifyCategory;
type TabTone = 'danger' | 'primary' | 'warning';

const tabs = computed(() => {
  const list: Array<{ key: TabKey; label: string; tone: TabTone }> = [
    { key: 'all', label: $t('notification.tabs.all'), tone: 'primary' },
    { key: 'alerts', label: $t('notification.tabs.alerts'), tone: 'danger' },
    { key: 'tasks', label: $t('notification.tabs.tasks'), tone: 'warning' },
    { key: 'devices', label: $t('notification.tabs.devices'), tone: 'warning' },
  ];
  return list;
});

const CATEGORY_ICON = {
  alerts: CircleCloseFilled,
  tasks: WarningFilled,
  devices: Monitor,
} as const;

function formatRelativeTime(time: number): string {
  const sec = Math.floor(Math.max(0, Date.now() - time) / 1000);
  if (sec < 60) return $t('notification.time.justNow');
  const min = Math.floor(sec / 60);
  if (min < 60) return $t('notification.time.minutesAgo', { n: min });
  const hour = Math.floor(min / 60);
  if (hour < 24) return $t('notification.time.hoursAgo', { n: hour });
  return $t('notification.time.daysAgo', { n: Math.floor(hour / 24) });
}

function openViewAll() {
  open.value = false;
  drawerOpen.value = true;
}

watch(
  () => accessStore.accessToken,
  (token) => {
    if (token) notifyStore.start();
    else notifyStore.stop();
  },
  { immediate: true },
);
</script>

<template>
  <el-popover
    v-model:visible="open"
    placement="bottom-end"
    :width="420"
    trigger="click"
    popper-class="notify-center-popper"
    :show-arrow="false"
    :offset="8"
  >
    <template #reference>
      <div class="notify-bell-trigger">
        <el-tooltip :content="$t('notification.title')" placement="bottom">
          <button type="button" class="notify-bell" aria-label="notifications">
            <el-badge
              :value="notifyStore.unreadCount"
              :hidden="notifyStore.unreadCount <= 0"
              :max="99"
            >
              <el-icon :size="18" class="notify-bell__icon">
                <Bell />
              </el-icon>
            </el-badge>
          </button>
        </el-tooltip>
      </div>
    </template>

    <div class="notify-panel">
      <div class="notify-panel__header">
        <div class="notify-panel__title">{{ $t('notification.title') }}</div>
        <div class="notify-panel__actions">
          <button
            type="button"
            class="link-btn"
            @click="notifyStore.markAllRead()"
          >
            {{ $t('notification.markAllRead') }}
          </button>
          <button
            type="button"
            class="link-btn"
            @click="notifyStore.clearAll()"
          >
            {{ $t('notification.clearAll') }}
          </button>
          <el-icon class="gear" :size="18"><Setting /></el-icon>
        </div>
      </div>

      <div class="notify-tabs">
        <button
          v-for="tab in tabs"
          :key="tab.key"
          type="button"
          class="notify-tab"
          :class="{
            'is-active': notifyStore.activeTab === tab.key,
          }"
          @click="notifyStore.setActiveTab(tab.key)"
        >
          <span>{{ tab.label }}</span>
          <span class="notify-tab__badge" :class="`badge-${tab.tone}`">
            {{ notifyStore.counts[tab.key] }}
          </span>
        </button>
      </div>

      <div v-if="notifyStore.filteredItems.length" class="notify-list">
        <button
          v-for="item in notifyStore.filteredItems"
          :key="item.id"
          type="button"
          class="notify-item"
          @click="notifyStore.markRead(item.id)"
        >
          <span
            class="notify-item__dot"
            :class="[`dot-${item.category}`, { 'is-read': item.isRead }]"
          />
          <span class="notify-item__icon" :class="`icon-${item.category}`">
            <el-icon :size="18">
              <component :is="CATEGORY_ICON[item.category]" />
            </el-icon>
          </span>
          <div class="notify-item__body">
            <div class="notify-item__row">
              <div class="notify-item__title">{{ item.title }}</div>
              <div class="notify-item__time">
                {{ formatRelativeTime(item.time) }}
              </div>
            </div>
            <div class="notify-item__desc">{{ item.description }}</div>
          </div>
        </button>
      </div>

      <div v-else class="notify-empty">
        {{ $t('common.noData') }}
      </div>

      <div class="notify-panel__footer">
        <button
          type="button"
          class="link-btn footer-link"
          @click="openViewAll"
        >
          {{ $t('notification.viewAll') }}
        </button>
      </div>
    </div>
  </el-popover>

  <el-drawer
    v-model="drawerOpen"
    :title="$t('notification.title')"
    direction="rtl"
    size="420px"
    append-to-body
  >
    <div class="notify-drawer-actions">
      <button
        type="button"
        class="link-btn"
        @click="notifyStore.markAllRead()"
      >
        {{ $t('notification.markAllRead') }}
      </button>
      <button type="button" class="link-btn" @click="notifyStore.clearAll()">
        {{ $t('notification.clearAll') }}
      </button>
    </div>

    <div class="notify-tabs">
      <button
        v-for="tab in tabs"
        :key="tab.key"
        type="button"
        class="notify-tab"
        :class="{ 'is-active': notifyStore.activeTab === tab.key }"
        @click="notifyStore.setActiveTab(tab.key)"
      >
        <span>{{ tab.label }}</span>
        <span class="notify-tab__badge" :class="`badge-${tab.tone}`">
          {{ notifyStore.counts[tab.key] }}
        </span>
      </button>
    </div>

    <div v-if="notifyStore.filteredItems.length" class="notify-drawer-list">
      <button
        v-for="item in notifyStore.filteredItems"
        :key="item.id"
        type="button"
        class="notify-item"
        @click="notifyStore.markRead(item.id)"
      >
        <span
          class="notify-item__dot"
          :class="[`dot-${item.category}`, { 'is-read': item.isRead }]"
        />
        <span class="notify-item__icon" :class="`icon-${item.category}`">
          <el-icon :size="18">
            <component :is="CATEGORY_ICON[item.category]" />
          </el-icon>
        </span>
        <div class="notify-item__body">
          <div class="notify-item__row">
            <div class="notify-item__title">{{ item.title }}</div>
            <div class="notify-item__time">
              {{ formatRelativeTime(item.time) }}
            </div>
          </div>
          <div class="notify-item__desc">{{ item.description }}</div>
        </div>
      </button>
    </div>
    <div v-else class="notify-empty">
      {{ $t('common.noData') }}
    </div>
  </el-drawer>
</template>

<style scoped>
.notify-bell-trigger {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 32px;
  margin-right: 4px;
  line-height: 1;
}

.notify-bell {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--el-text-color-primary);
  line-height: 1;
  cursor: pointer;
}

.notify-bell:hover {
  color: var(--el-color-primary);
}

.notify-bell :deep(.el-badge) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  line-height: 1;
  height: auto;
}

.notify-bell__icon {
  display: block;
  line-height: 1;
}

.notify-panel {
  margin: -12px;
}

.notify-panel__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px 10px;
}

.notify-panel__title {
  font-size: 15px;
  font-weight: 700;
  color: #1f2937;
}

.notify-panel__actions,
.notify-drawer-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.notify-drawer-actions {
  margin-bottom: 8px;
  justify-content: flex-end;
}

.link-btn {
  border: 0;
  background: transparent;
  color: #3b82f6;
  font-size: 13px;
  cursor: pointer;
  padding: 0;
}

.link-btn:hover {
  text-decoration: underline;
}

.gear {
  color: #9ca3af;
  cursor: pointer;
}

.notify-tabs {
  display: flex;
  gap: 4px;
  padding: 0 12px;
  border-bottom: 1px solid #eef2f7;
  overflow-x: auto;
}

.notify-tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: 0;
  background: transparent;
  padding: 10px 8px;
  font-size: 13px;
  color: #6b7280;
  cursor: pointer;
  white-space: nowrap;
  border-bottom: 2px solid transparent;
}

.notify-tab.is-active {
  color: #2563eb;
  border-bottom-color: #2563eb;
  font-weight: 600;
}

.notify-tab__badge {
  min-width: 18px;
  height: 18px;
  padding: 0 6px;
  border-radius: 999px;
  font-size: 11px;
  line-height: 18px;
  text-align: center;
  color: #fff;
}

.badge-primary {
  background: #3b82f6;
}
.badge-danger {
  background: #ef4444;
}
.badge-warning {
  background: #f59e0b;
}

.notify-list,
.notify-drawer-list {
  max-height: 360px;
  overflow: auto;
  scrollbar-width: thin;
  scrollbar-color: rgba(148, 163, 184, 0.7) transparent;
}

.notify-drawer-list {
  max-height: calc(100vh - 180px);
}

.notify-list::-webkit-scrollbar,
.notify-drawer-list::-webkit-scrollbar {
  width: 4px;
}

.notify-list::-webkit-scrollbar-thumb,
.notify-drawer-list::-webkit-scrollbar-thumb {
  border-radius: 999px;
  background: rgba(148, 163, 184, 0.7);
}

.notify-list::-webkit-scrollbar-track,
.notify-drawer-list::-webkit-scrollbar-track {
  background: transparent;
}

.notify-item {
  width: 100%;
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 12px 14px 12px 10px;
  border: 0;
  border-bottom: 1px solid #f3f4f6;
  background: #fff;
  text-align: left;
  cursor: pointer;
}

.notify-item:hover {
  background: #f8fafc;
}

.notify-item__dot {
  width: 8px;
  height: 8px;
  margin-top: 14px;
  border-radius: 50%;
  flex-shrink: 0;
}

.notify-item__dot.is-read {
  background: transparent !important;
}

.dot-alerts {
  background: #ef4444;
}
.dot-tasks,
.dot-devices {
  background: #f59e0b;
}

.notify-item__icon {
  width: 36px;
  height: 36px;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.icon-alerts {
  background: #fee2e2;
  color: #dc2626;
}
.icon-tasks {
  background: #ffedd5;
  color: #ea580c;
}
.icon-devices {
  background: #ffedd5;
  color: #d97706;
}

.notify-item__body {
  flex: 1;
  min-width: 0;
}

.notify-item__row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

.notify-item__title {
  font-size: 13px;
  font-weight: 600;
  color: #111827;
  line-height: 1.35;
}

.notify-item__time {
  flex-shrink: 0;
  font-size: 12px;
  color: #9ca3af;
}

.notify-item__desc {
  margin-top: 4px;
  font-size: 12px;
  color: #6b7280;
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.notify-empty {
  min-height: 140px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #9ca3af;
  font-size: 13px;
}

.notify-panel__footer {
  border-top: 1px solid #eef2f7;
  padding: 12px;
  text-align: center;
}

.footer-link {
  font-weight: 600;
}
</style>

<style>
.notify-center-popper {
  padding: 12px !important;
  border-radius: 12px !important;
  box-shadow:
    0 10px 30px rgba(15, 23, 42, 0.12),
    0 2px 8px rgba(15, 23, 42, 0.06) !important;
}
</style>
