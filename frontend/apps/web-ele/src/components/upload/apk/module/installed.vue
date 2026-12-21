<script lang="ts" setup>
import { Loading } from '#/components/AppIcon/element-plus';
import { onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { mccAppRecordPageApi, mccAppSetOftenApi, mccAppUnloadApi } from '#/api';
import { formatProcessUrl } from '#/utils/asset-url';

const props = defineProps<{
  commonAppIds: Array<number | string>;
  deviceIds: Array<number | string>;
  filter: { appName?: string; deviceId?: number | string; ip?: string };
  refreshTick: number;
}>();

const emit = defineEmits<{
  (e: 'app-list-changed'): void;
}>();

const record = ref({
  checked: [] as Array<number | string>,
  list: [] as any[],
  loading: false,
  pagination: {
    current: 1,
    pageSize: 10,
    total: 0,
  },
});

function mccOk(res: any) {
  const c = res?.code;
  if (c === undefined || c === null) return true;
  const n = Number(c);
  return n === 200;
}

function formatSize(bytes?: number) {
  if (typeof bytes !== 'number' || Number.isNaN(bytes)) return '';
  const sizes = ['Bytes', 'KB', 'MB', 'GB'];
  let i = 0;
  let b = bytes;
  for (; i < sizes.length && b >= 1024; i++) b /= 1024;
  return `${Math.round(b * 100) / 100} ${sizes[i]}`;
}

/** 已安装 App 的 appIcon 常为裸 base64，补 data URI（同 Scrcpy formatAppListItem） */
function formatAppIcon(icon?: string) {
  if (!icon) return '';
  if (icon.startsWith('data:') || icon.startsWith('blob:')) return icon;
  const trimmed = icon.replace(/\s/g, '');
  if (trimmed.startsWith('iVBORw0KGgo') || trimmed.startsWith('/9j/')) {
    const mime = trimmed.startsWith('/9j/') ? 'image/jpeg' : 'image/png';
    return `data:${mime};base64,${trimmed}`;
  }
  return formatProcessUrl(icon) || '';
}

function chooseApp(appId?: number | string) {
  if (appId === undefined || appId === null) return;
  const idx = record.value.checked.indexOf(appId);
  if (idx === -1) record.value.checked.push(appId);
  else record.value.checked.splice(idx, 1);
}

function deviceIdsParam(): string {
  if (
    props.filter.deviceId !== '' &&
    props.filter.deviceId !== undefined &&
    props.filter.deviceId !== null
  ) {
    return String(props.filter.deviceId);
  }
  return props.deviceIds.map((id) => String(id)).join(',');
}

function targetDeviceIdsForUnload(): Array<string | number> {
  if (
    props.filter.deviceId !== '' &&
    props.filter.deviceId !== undefined &&
    props.filter.deviceId !== null
  ) {
    return [props.filter.deviceId];
  }
  return [...props.deviceIds];
}

async function setOften() {
  const ids = record.value.checked.filter(
    (id) => !props.commonAppIds.includes(id),
  );
  record.value.checked = ids;
  if (!ids.length) return;

  record.value.loading = true;
  try {
    const res: any = await mccAppSetOftenApi({
      filePathIds: ids,
    });
    if (mccOk(res)) {
      record.value.checked = [];
      await fetchList();
    }
  } finally {
    record.value.loading = false;
  }
}

watch(
  () => props.refreshTick,
  async () => {
    record.value.pagination.current = 1;
    await fetchList();
  },
);

onMounted(() => {
  void fetchList();
});

watch(
  () => props.filter.appName,
  async () => {
    record.value.pagination.current = 1;
    await fetchList();
  },
);

async function fetchList() {
  const pageNum = record.value.pagination.current;
  const pageSize = record.value.pagination.pageSize;
  const data: Record<string, unknown> = {
    pageNum,
    pageSize,
    deviceIds: deviceIdsParam(),
  };
  if (props.filter.appName) data.appName = props.filter.appName;

  record.value.loading = true;
  try {
    const res: any = await mccAppRecordPageApi(data);
    const inner = res?.data;
    const results = inner.records;
    results.forEach((ele: any) => {
      ele.unloadStatus = '';
    });
    record.value.pagination.total = inner.total;
    record.value.list = results;
  } catch {
    record.value.list = [];
  } finally {
    record.value.loading = false;
  }
}

function unloadApp(
  recordId: string | number,
  appId: string | number,
  appName: string,
) {
  record.value.list.forEach((ele) => {
    if (recordId === ele.recordId && appId === ele.appId)
      ele.unloadStatus = 'pending';
  });
  setTimeout(async () => {
    try {
      const res: any = await mccAppUnloadApi({
        appFileType: 'direct',
        deviceIds: targetDeviceIdsForUnload(),
        recordId,
        appId,
        appName,
      });
      record.value.pagination.current = 1;
      if (mccOk(res)) {
        await fetchList();
        emit('app-list-changed');
      } else {
        await fetchList();
      }
    } catch {
      await fetchList();
    }
  }, 400);
}

function onPageChange(p: number) {
  record.value.pagination.current = p;
  void fetchList();
}

function onSizeChange(s: number) {
  record.value.pagination.pageSize = s;
  record.value.pagination.current = 1;
  void fetchList();
}
</script>

<template>
  <div class="module-installed">
    <div class="header">
      <div class="title">
        {{ $t('upload.installedApp') }} ({{ record.pagination.total }})
      </div>
      <el-button
        v-if="record.checked.length"
        type="primary"
        size="small"
        :disabled="record.loading"
        @click="setOften"
      >
        {{ $t('upload.setAsCommon') }}
      </el-button>
    </div>

    <div v-loading="record.loading" class="app-list">
      <div
        v-for="(item, index) in record.list"
        :key="index"
        class="item"
        :class="{ active: record.checked.includes(item.appId) }"
        @click="chooseApp(item.appId)"
      >
        <img
          v-if="item.appIcon"
          :src="formatAppIcon(item.appIcon)"
          alt=""
          class="logo"
        />
        <div class="center">
          <div class="name">{{ item.appName }}</div>
          <div v-if="item.appVersion" class="desc">
            {{ $t('upload.version') }}:{{ item.appVersion }}-{{
              formatSize(Number(item.packageSize))
            }}
          </div>
        </div>
        <div class="right actions-right">
          <div v-if="item.unloadStatus === 'pending'" class="loading">
            <el-icon class="spin" :size="28"><Loading /></el-icon>
          </div>
          <div
            v-else
            class="unload"
            @click.stop="unloadApp(item.recordId, item.appId, item.appName)"
          >
            {{ $t('upload.uninstall') }}
          </div>
        </div>
      </div>

      <el-empty
        v-if="!record.loading && record.list.length === 0"
        class="list-empty"
        :description="$t('common.noData')"
      />
    </div>

    <div v-if="record.pagination.total > 0" class="pagination">
      <el-pagination
        v-model:page-size="record.pagination.pageSize"
        :page-sizes="[10, 20, 30, 40]"
        layout="total, sizes, prev, pager, next"
        :total="record.pagination.total"
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </div>
  </div>
</template>

<style scoped>
.module-installed {
  padding: 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.title {
  font-size: 13px;
  font-weight: 600;
}

.app-list {
  position: relative;
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  align-items: start;
  width: 100%;
  min-height: 72px;
  margin-bottom: 8px;
}

.item {
  box-sizing: border-box;
  display: flex;
  gap: 8px;
  align-items: center;
  min-width: 0;
  padding: 14px 8px;
  cursor: pointer;
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-fill-color-light);
  border-radius: 6px;
}

.item.active {
  border-color: #176ac5;
}

.logo {
  flex-shrink: 0;
  width: 28px;
  height: 28px;
  object-fit: cover;
  border-radius: 4px;
}

.center {
  flex: 1;
  min-width: 0;
}

.name {
  font-size: 13px;
  font-weight: 700;
  line-height: 1.25;
  color: var(--el-text-color-primary);
}

.desc {
  margin-top: 1px;
  font-size: 12px;
  line-height: 1.25;
  color: var(--el-text-color-secondary);
}

.unload {
  flex-shrink: 0;
  padding: 2px 8px;
  font-size: 12px;
  font-weight: 600;
  color: #ff4d4f;
  cursor: pointer;
  border: 1px solid #ff4d4f;
  border-radius: 40px;
  transition:
    background 0.2s,
    color 0.2s;
}

.unload:hover {
  color: #fff;
  background: #ff4d4f;
}

.actions-right {
  align-self: flex-start;
  margin-top: 2px;
}

.loading {
  display: flex;
  align-items: center;
  justify-content: center;
}

.spin {
  animation: spin 1s linear infinite;
}

@keyframes spin {
  from {
    transform: rotate(0);
  }

  to {
    transform: rotate(360deg);
  }
}

.list-empty {
  grid-column: 1 / -1;
  padding: 16px 0;
}

.pagination {
  display: flex;
  justify-content: flex-end;
  width: 100%;
  margin-top: 8px;
}
</style>
