<script lang="ts" setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';

import { ArrowRight, Bell, Check, Close } from '@element-plus/icons-vue';
import { $t } from '@vben/locales';
import { useAccessStore } from '@vben/stores';
import { ElMessageBox } from 'element-plus';
import { useRouter } from 'vue-router';

import { saveNoticeDeepLinkFilter } from '#/composables/useNoticeDeepLinkFilter';
import {
  getNoticePage,
  getNoticeStats,
  ignoreNotice,
  readAllNotices,
  readNotice,
  type NoticeItem,
} from '#/api/core/notice';
import { useNotifyWebSocket } from '#/composables/useNotifyWebSocket';

defineOptions({ name: 'NoticeCenter' });

const accessStore = useAccessStore();
const router = useRouter();
const notifyWs = useNotifyWebSocket();
const open = ref(false);
const loading = ref(false);
const items = ref<NoticeItem[]>([]);
const count = ref(0);
const updatingIds = ref(new Set<string>());
const expandedObjects = ref(new Set<string>());
const watchExpanded = ref(false);
const autoExpanded = ref(false);
let timer: ReturnType<typeof setInterval> | undefined;
let refreshPending = false;

type NoticeTab = 'all' | 'read' | 'unread';

const activeTab = ref<NoticeTab>('all');

function isRead(item: NoticeItem) {
  return Number(item.readFlag) === 1;
}

function isOneTime(item: NoticeItem) {
  return ['N6', 'N7', 'N8'].includes(item.noticeType);
}

function toggleObjects(id: string) {
  if (expandedObjects.value.has(id)) expandedObjects.value.delete(id);
  else expandedObjects.value.add(id);
}

const tabs = computed(() => [
  { key: 'all' as const, label: $t('notification.center.tabAll') },
  { key: 'unread' as const, label: $t('notification.center.tabUnread') },
  { key: 'read' as const, label: $t('notification.center.tabRead') },
]);

const remoteTabCounts = ref<{ all: number; read: number; unread: number } | null>(null);
const expanded = ref(false);

const tabCounts = computed(() => {
  if (remoteTabCounts.value) return remoteTabCounts.value;
  const unread = items.value.filter((item) => !isRead(item)).length;
  return {
    all: items.value.length,
    read: items.value.length - unread,
    unread,
  };
});

const filteredItems = computed(() => {
  if (activeTab.value === 'unread') {
    return items.value.filter((item) => !isRead(item));
  }
  if (activeTab.value === 'read') {
    return items.value.filter((item) => isRead(item));
  }
  return items.value;
});

const sections = computed(() => [
  {
    key: 'PENDING',
    label: $t('notification.center.sectionPending'),
    items: filteredItems.value.filter((item) => item.section === 'PENDING'),
  },
  {
    key: 'WATCH',
    label: $t('notification.center.sectionWatch'),
    items: filteredItems.value.filter((item) => item.section === 'WATCH'),
  },
  ...(activeTab.value === 'read'
    ? [
        {
          key: 'AUTO',
          label: $t('notification.center.sectionAuto'),
          items: filteredItems.value.filter((item) => item.section === 'AUTO'),
        },
      ]
    : []),
]);

const visibleSectionCount = computed(() =>
  sections.value.reduce((sum, section) => sum + section.items.length, 0),
);

const emptyText = computed(() => {
  if (activeTab.value === 'unread') return $t('notification.center.emptyUnread');
  if (activeTab.value === 'read') return $t('notification.center.emptyRead');
  return $t('notification.center.emptyAll');
});

const badgeText = computed(() => (count.value > 9 ? '9+' : String(count.value)));

async function load() {
  if (!accessStore.accessToken) return;
  if (loading.value) {
    refreshPending = true;
    return;
  }
  loading.value = true;
  try {
    do {
      refreshPending = false;
      const token: null | string = accessStore.accessToken;
      try {
        const [page, stats] = await Promise.all([
          getNoticePage({ current: 1, size: expanded.value ? 50 : 20 }),
          getNoticeStats(),
        ]);
        if (token === accessStore.accessToken) {
          items.value = page.records || [];
          remoteTabCounts.value = stats;
          count.value = stats.total;
        }
      } catch {
        // 通知接口失败不影响主流程
      }
    } while (refreshPending && accessStore.accessToken);
  } finally {
    loading.value = false;
  }
}

async function markAllRead() {
  await readAllNotices();
  await load();
}

async function markRead(item: NoticeItem) {
  if (isRead(item) && !isOneTime(item)) return;
  await updateItem(item, 'read');
}

async function updateItem(item: NoticeItem, action: 'ignore' | 'read') {
  if (updatingIds.value.has(item.id)) return;
  const token = accessStore.accessToken;
  updatingIds.value.add(item.id);
  try {
    if (action === 'read') {
      await readNotice(item.id);
      if (token === accessStore.accessToken) {
        if (isOneTime(item)) {
          items.value = items.value.filter(({ id }) => id !== item.id);
        } else {
          const row = items.value.find(({ id }) => id === item.id);
          if (row) row.readFlag = 1;
        }
      }
    } else {
      await ignoreNotice(item.id);
      if (token === accessStore.accessToken) {
        items.value = items.value.filter(({ id }) => id !== item.id);
      }
    }
  } catch {
    // 请求拦截器已提示失败，重新同步列表和角标。
  } finally {
    updatingIds.value.delete(item.id);
    if (token === accessStore.accessToken) await load();
  }
}

function noticeLink(item: NoticeItem) {
  if (isOneTime(item) || item.bizType === 'license') return undefined;
  const path = item.noticeType === 'N2' && ['device', 'proxy'].includes(item.bizType || '')
    ? '/Device/NetWorkConfig'
    : item.bizLink;
  if (!path?.startsWith('/') || path.startsWith('//')) return undefined;
  // 动态菜单路由不一定能被 router.resolve 命中，这里只放行已知业务入口
  const allowed = ['/Account', '/Task', '/Planned', '/Device'];
  return allowed.some((prefix) => path === prefix || path.startsWith(`${prefix}/`))
    ? path
    : undefined;
}

function actionLabel(item: NoticeItem) {
  const link = noticeLink(item);
  if (link?.startsWith('/Account')) return $t('notification.center.openAccounts');
  if (link?.startsWith('/Task')) return $t('notification.center.openTasks');
  if (link?.startsWith('/Planned')) return $t('notification.center.openPlans');
  if (link === '/Device/NetWorkConfig') return $t('notification.center.openNetwork');
  if (link?.startsWith('/Device/')) return $t('notification.center.openDevices');
  return $t('notification.center.openDetails');
}

function noticeSummary(item: NoticeItem) {
  const title = item.title.trim();
  const text = item.impactText?.trim() ?? '';
  if (text === title) return '';
  const suffix = title && text.startsWith(title) ? text.slice(title.length) : '';
  const summary = /^[，,：:。；;\s]/.test(suffix)
    ? suffix.replace(/^[，,：:。；;\s]+/, '')
    : text;
  const total = /^累计\s*(\d+)\s*次[。.]?$/.exec(summary);
  return total && Number(total[1]) === item.occurrenceCount ? '' : summary;
}

async function handleItem(item: NoticeItem) {
  void markRead(item);
  const bizLink = noticeLink(item);
  if (!bizLink) {
    open.value = false;
    const lines = [
      noticeSummary(item),
      item.bizType === 'license' ? $t('notification.center.licenseContact') : undefined,
    ].filter(Boolean);
    await ElMessageBox.alert(
      lines.join('\n') || formatTime(item.lastAt),
      item.title,
      { confirmButtonText: $t('notification.center.closeDetails') },
    ).catch(() => {});
    return;
  }
  const ids = item.bizIds ?? [];
  const query: Record<string, string | string[]> = { notice_id: item.id };
  if (bizLink === '/Device/NetWorkConfig') {
    query[item.bizType === 'device' ? 'deviceIds' : 'proxyIds'] = ids;
  } else if (bizLink?.startsWith('/Task') && item.noticeType === 'N3') {
    query.noticeTaskStatus = 'FAIL';
    query.noticeTaskIds = ids;
  } else if (bizLink?.startsWith('/Account') && ['account', 'device'].includes(item.bizType || '') && ids.length > 1) {
    query.accountIds = ids;
  }
  const pageKey = bizLink?.startsWith('/Account')
    ? 'account'
    : bizLink?.startsWith('/Task')
      ? 'task'
      : bizLink?.startsWith('/Planned')
        ? 'planned'
        : undefined;
  const [accountId] = ids;
  const filter = pageKey === 'account' && item.bizType === 'account'
    && item.bizIds?.length === 1 && accountId
    ? { ...item.filterPayload, accountId }
    : item.filterPayload;
  saveNoticeDeepLinkFilter(filter, item.id, pageKey);

  open.value = false;
  await router.push({ path: bizLink, query });
}

function formatTime(value?: string) {
  if (!value) return '';
  const time = new Date(value.replace(' ', 'T')).getTime();
  if (!Number.isFinite(time)) return value;
  const diff = Math.max(0, Date.now() - time);
  const minutes = Math.floor(diff / 60000);
  if (minutes < 1) return $t('notification.time.justNow');
  if (minutes < 60) return $t('notification.time.minutesAgo', { n: minutes });
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return $t('notification.time.hoursAgo', { n: hours });
  return $t('notification.time.daysAgo', { n: Math.floor(hours / 24) });
}

function handleWsFrame(data: unknown) {
  const frame = data as { payloadJson?: string; msgId?: string } | null;
  if (!frame) return;
  // 收到即回 ACK：否则 mobile_system_notify.delivered 永远为 0，
  // 每次重连 pullUndelivered 都会把最近 200 条再推一遍，实时通道形同虚设。
  if (frame.msgId) {
    notifyWs.sendAck(String(frame.msgId));
  }
  if (!frame.payloadJson) return;
  try {
    const payload = JSON.parse(frame.payloadJson) as { frameType?: string };
    if (payload.frameType === 'notice' || payload.frameType === 'noticeCenter') void load();
  } catch {
    // 非通知帧忽略
  }
}

watch(
  () => accessStore.accessToken,
  (token) => {
    if (token) {
      void load();
      notifyWs.connect(handleWsFrame);
    } else {
      notifyWs.disconnect();
      items.value = [];
      count.value = 0;
      remoteTabCounts.value = null;
    }
  },
  { immediate: true },
);

watch(open, (visible) => {
  if (visible) void load();
  else {
    watchExpanded.value = false;
    autoExpanded.value = false;
    expandedObjects.value.clear();
  }
});

onMounted(() => {
  timer = setInterval(() => void load(), 60_000);
});

onBeforeUnmount(() => {
  if (timer) clearInterval(timer);
  notifyWs.disconnect();
});
</script>

<template>
  <el-popover
    v-model:visible="open"
    placement="bottom-end"
    width="min(420px, calc(100vw - 24px))"
    trigger="click"
    popper-class="notice-center-popper"
    :popper-options="{ modifiers: [{ name: 'preventOverflow', options: { rootBoundary: 'viewport', padding: 8, tether: false, altAxis: true } }] }"
    :show-arrow="false"
  >
    <template #reference>
      <el-badge :value="badgeText" :hidden="count <= 0" :max="9">
        <button type="button" class="notice-bell" aria-label="notices">
          <el-icon :size="18"><Bell /></el-icon>
        </button>
      </el-badge>
    </template>

    <div
      class="notice-panel"
      @click.stop
      @mousedown.stop
      @mouseup.stop
      @pointerdown.stop
    >
      <div class="notice-panel__header">
        <div class="notice-panel__title">{{ $t('notification.center.title') }}</div>
        <button type="button" class="notice-link notice-mark-all" :disabled="tabCounts.unread === 0" @click="markAllRead">
          {{ $t('notification.center.markAllRead') }}
        </button>
      </div>

      <div class="notice-tabs">
        <button
          v-for="tab in tabs"
          :key="tab.key"
          type="button"
          class="notice-tab"
          :class="{ 'is-active': activeTab === tab.key }"
          @click="activeTab = tab.key"
        >
          <span>{{ tab.label }}</span>
          <span class="notice-tab__count">{{ tabCounts[tab.key] }}</span>
        </button>
      </div>

      <div v-if="loading && items.length === 0" class="notice-empty">{{ $t('notification.center.loading') }}</div>
      <div v-else-if="visibleSectionCount === 0" class="notice-empty">
        {{ emptyText }}
      </div>
      <div v-else class="notice-groups">
        <section
          v-for="section in sections"
          :key="section.key"
          class="notice-group"
          :class="`notice-group--${section.key.toLowerCase()}`"
        >
          <template v-if="section.items.length">
            <div class="notice-group__title">
              {{ section.label }}
              <span>{{ section.items.length }}</span>
            </div>
            <div
              v-for="item in (section.key === 'WATCH' && !watchExpanded) || (section.key === 'AUTO' && !autoExpanded) ? section.items.slice(0, 3) : section.items"
              :key="item.id"
              class="notice-card"
            >
              <div class="notice-item" :class="{ 'is-read': isRead(item), 'is-unread': !isRead(item) }">
                <span class="notice-dot" :class="`is-${item.level.toLowerCase()}`" aria-hidden="true" />
                <div class="notice-item__body">
                  <div class="notice-item__heading">
                    <p class="notice-item__title">{{ item.title }}</p>
                    <div class="notice-item__actions">
                      <button
                        v-if="!isRead(item)"
                        type="button"
                        class="notice-read"
                        :title="$t('notification.center.markRead')"
                        :aria-label="$t('notification.center.markRead')"
                        :disabled="updatingIds.has(item.id)"
                        @click.stop="markRead(item)"
                      >
                        <el-icon :size="14"><Check /></el-icon>
                      </button>
                      <button
                        type="button"
                        class="notice-ignore"
                        :title="$t('notification.center.ignore')"
                        :aria-label="$t('notification.center.ignore')"
                        :disabled="updatingIds.has(item.id)"
                        @click.stop="updateItem(item, 'ignore')"
                      >
                        <el-icon :size="14"><Close /></el-icon>
                      </button>
                    </div>
                  </div>
                  <p v-if="noticeSummary(item)" class="notice-item__desc">{{ noticeSummary(item) }}</p>
                  <div class="notice-item__footer">
                    <div class="notice-item__meta">
                      <span v-if="formatTime(item.lastAt)">{{ formatTime(item.lastAt) }}</span>
                      <span v-if="item.occurrenceCount > 1">
                        {{ $t('notification.center.occurrenceCount', { n: item.occurrenceCount }) }}
                      </span>
                    </div>
                    <div class="notice-item__links">
                      <button
                        v-if="(item.bizIds?.length ?? 0) > 1"
                        type="button"
                        class="notice-link notice-batch-toggle"
                        :aria-expanded="expandedObjects.has(item.id)"
                        @click.stop="toggleObjects(item.id)"
                      >
                        {{ expandedObjects.has(item.id) ? $t('notification.center.collapse') : $t('notification.center.showObjects', { n: item.bizIds?.length }) }}
                      </button>
                      <button type="button" class="notice-item__action" @click.stop="handleItem(item)">
                        {{ actionLabel(item) }}
                        <el-icon v-if="noticeLink(item)" aria-hidden="true"><ArrowRight /></el-icon>
                      </button>
                    </div>
                  </div>
                </div>
              </div>
              <ul v-if="expandedObjects.has(item.id)" class="notice-object-list">
                <li v-for="id in item.bizIds" :key="id">{{ id }}</li>
              </ul>
            </div>
            <button
              v-if="(section.key === 'WATCH' || section.key === 'AUTO') && section.items.length > 3"
              type="button"
              class="notice-link notice-watch-toggle"
              :aria-expanded="section.key === 'AUTO' ? autoExpanded : watchExpanded"
              @click.stop="section.key === 'AUTO' ? (autoExpanded = !autoExpanded) : (watchExpanded = !watchExpanded)"
            >
              {{ (section.key === 'AUTO' ? autoExpanded : watchExpanded) ? $t('notification.center.collapse') : $t('notification.center.moreItems', { n: section.items.length - 3 }) }}
            </button>
          </template>
        </section>
        <button
          v-if="!expanded && remoteTabCounts && remoteTabCounts.all > items.length"
          type="button"
          class="notice-more"
          @click="expanded = true; void load()"
        >
          {{ $t('notification.center.moreItems', { n: remoteTabCounts.all - items.length }) }}
        </button>
      </div>
    </div>
  </el-popover>
</template>

<style scoped>
.notice-batch-toggle {
  flex: none;
  font-size: 11px;
}

.notice-object-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 5px 12px;
  padding: 8px 10px 8px 25px;
  margin: 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
  border-radius: 0 0 8px 8px;
  overflow-wrap: anywhere;
}

.notice-watch-toggle {
  margin: 7px 12px;
}

.notice-bell {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  cursor: pointer;
  background: transparent;
  border: 0;
  border-radius: 8px;
}

.notice-bell:hover {
  background: var(--el-fill-color-light);
}

.notice-panel {
  min-height: 80px;
}

.notice-panel__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 2px 2px 12px;
}

.notice-panel__title {
  font-size: 16px;
  font-weight: 650;
  color: var(--el-text-color-primary);
}

.notice-tabs {
  display: flex;
  gap: 4px;
  margin-bottom: 2px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.notice-tab {
  display: flex;
  flex: 1;
  gap: 5px;
  align-items: center;
  justify-content: center;
  padding: 8px 4px;
  font-size: 13px;
  color: var(--el-text-color-regular);
  cursor: pointer;
  background: transparent;
  border: 0;
  border-bottom: 2px solid transparent;
  transition: color 0.15s, border-color 0.15s;
}

.notice-tab:hover {
  color: var(--el-color-primary);
}

.notice-tab.is-active {
  font-weight: 600;
  color: var(--el-color-primary);
  border-bottom-color: var(--el-color-primary);
}

.notice-tab__count {
  min-width: 18px;
  padding: 0 5px;
  font-size: 11px;
  line-height: 16px;
  color: var(--el-text-color-secondary);
  text-align: center;
  background: var(--el-fill-color);
  border-radius: 999px;
}

.notice-tab.is-active .notice-tab__count {
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}

.notice-link {
  padding: 0;
  font-size: 12px;
  color: var(--el-color-primary);
  cursor: pointer;
  background: transparent;
  border: 0;
}

.notice-mark-all:disabled {
  color: var(--el-text-color-disabled);
  cursor: default;
}

.notice-more {
  width: 100%;
  padding: 10px 0;
  color: var(--el-color-primary);
  cursor: pointer;
  background: transparent;
  border: 0;
  border-top: 1px solid var(--el-border-color-lighter);
}

.notice-groups {
  max-height: min(480px, calc(100vh - 190px));
  overflow-y: auto;
  scrollbar-width: thin;
}

.notice-group__title {
  display: flex;
  gap: 6px;
  padding: 12px 8px 5px;
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-regular);
}

.notice-group__title span {
  color: var(--el-text-color-secondary);
  font-weight: 400;
}

.notice-card + .notice-card {
  border-top: 1px solid var(--el-border-color-extra-light);
}

.notice-item {
  display: flex;
  gap: 9px;
  padding: 7px 8px 8px;
  border-radius: 6px;
  transition: background 0.15s;
}

.notice-item:hover {
  background: var(--el-fill-color-light);
}

.notice-item.is-unread {
  background: var(--el-fill-color-lighter);
}

.notice-dot {
  box-sizing: border-box;
  flex: 0 0 8px;
  width: 8px;
  height: 8px;
  margin-top: 8px;
  border-radius: 50%;
  background: var(--el-text-color-placeholder);
}

.notice-group--pending .notice-dot {
  background: var(--el-color-primary);
}

.notice-group--pending .notice-dot.is-red {
  background: var(--el-color-danger);
}

.notice-group--pending .notice-dot.is-amber {
  background: var(--el-color-warning);
}

.notice-group--watch .notice-dot {
  border: 2px solid var(--el-color-warning);
  background: transparent;
}

.notice-item__body {
  flex: 1;
  min-width: 0;
}

.notice-item__heading,
.notice-item__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 7px;
}

.notice-item__title {
  min-width: 0;
  margin: 0;
  font-size: 13px;
  line-height: 1.45;
  font-weight: 580;
  color: var(--el-text-color-primary);
  overflow-wrap: anywhere;
}

.notice-item.is-unread .notice-item__title {
  font-weight: 600;
}

.notice-item__desc {
  margin: 2px 0 0;
  font-size: 12px;
  line-height: 1.45;
  color: var(--el-text-color-secondary);
  overflow-wrap: anywhere;
}

.notice-item__footer {
  flex-wrap: wrap;
  margin-top: 4px;
}

.notice-item__meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 8px;
  align-items: center;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.notice-item__links {
  display: inline-flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
  align-items: center;
  margin-inline-start: auto;
}

.notice-item__links .notice-link {
  color: var(--el-text-color-secondary);
}

.notice-item__action {
  display: inline-flex;
  gap: 3px;
  align-items: center;
  min-height: 23px;
  padding: 3px 7px;
  font-size: 12px;
  font-weight: 550;
  color: var(--el-color-primary);
  cursor: pointer;
  background: transparent;
  border: 0;
  border-radius: 4px;
}

.notice-item__action:hover {
  background: var(--el-color-primary-light-9);
}

.notice-item__action:focus-visible,
.notice-link:focus-visible,
.notice-read:focus-visible,
.notice-ignore:focus-visible,
.notice-tab:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}

.notice-item__actions {
  display: flex;
  flex: none;
  gap: 1px;
  align-items: center;
}

.notice-read,
.notice-ignore {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  color: var(--el-text-color-secondary);
  cursor: pointer;
  background: transparent;
  border: 0;
  border-radius: 50%;
}

.notice-read:hover {
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}

.notice-ignore:hover {
  color: var(--el-color-danger);
  background: var(--el-color-danger-light-9);
}

@media (hover: none) {
  .notice-item__actions {
    opacity: 1;
  }
}

.notice-empty {
  padding: 24px 0;
  font-size: 13px;
  color: var(--el-text-color-secondary);
  text-align: center;
}
</style>
