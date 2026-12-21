<script lang="ts" setup>
import { Download, Loading } from '#/components/AppIcon/element-plus';
import { onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { mccAppInstallApi, mccAppUploadPageApi } from '#/api';
import { formatProcessUrl } from '#/utils/asset-url';

const props = defineProps<{
  deviceIds: Array<number | string>;
  filter: { appName?: string; deviceId?: number | string; ip?: string };
  refreshTick: number;
}>();

const emit = defineEmits<{
  refreshInstalled: [];
  totalChange: [total: number];
}>();

const shared = ref({
  list: [] as any[],
  loading: false,
  pagination: {
    current: 1,
    pageSize: 10,
    total: 0,
  },
});

function mccSuccess(res: any) {
  const c = Number(res?.code);
  return c === 200;
}

function formatSize(bytes?: number | string) {
  const n = Number(bytes);
  if (!Number.isFinite(n) || Number.isNaN(n)) {
    return typeof bytes === 'string' ? bytes : '';
  }
  const sizes = ['Bytes', 'KB', 'MB', 'GB'];
  let i = 0;
  let b = n;
  for (; i < sizes.length && b >= 1024; i++) b /= 1024;
  return `${Math.round(b * 100) / 100} ${sizes[Math.min(i, sizes.length - 1)]}`;
}

function installTargets(): Array<number | string> {
  const id = props.filter.deviceId;
  if (id !== undefined && id !== null && id !== '') return [id];
  return [...props.deviceIds];
}

watch(
  () => [props.refreshTick, props.filter.appName] as const,
  () => {
    shared.value.pagination.current = 1;
    void fetchList();
  },
);

onMounted(() => {
  void fetchList();
});

async function fetchList() {
  shared.value.loading = true;
  try {
    const params: Record<string, unknown> = {
      pageNum: shared.value.pagination.current,
      pageSize: shared.value.pagination.pageSize,
    };
    if (props.filter.appName) params.appName = props.filter.appName;

    const res: any = await mccAppUploadPageApi(params);
    const body = res.data;
    const results = body.records ?? [];
    shared.value.pagination.total = body.total ?? 0;
    shared.value.list = results.map((el: any) => {
      el.installStatus = '';
      return el;
    });
    emit('totalChange', shared.value.pagination.total);
  } catch {
    shared.value.list = [];
    shared.value.pagination.total = 0;
    emit('totalChange', 0);
  } finally {
    shared.value.loading = false;
  }
}

async function installApp(appId: number | string) {
  const row = shared.value.list.find((ele) => ele.appId === appId);
  if (!row) return;
  row.installStatus = 'pending';

  try {
    const res: any = await mccAppInstallApi({
      deviceIds: installTargets(),
      appId,
    });
    if (mccSuccess(res)) {
      row.installStatus = 'success';
      emit('refreshInstalled');
    } else {
      row.installStatus = 'error';
    }
  } catch {
    row.installStatus = 'error';
  }
}

function onPageChange(p: number) {
  shared.value.pagination.current = p;
  void fetchList();
}

function onSizeChange(s: number) {
  shared.value.pagination.pageSize = s;
  shared.value.pagination.current = 1;
  void fetchList();
}
</script>

<template>
  <div class="module-team-shared">
    <div class="header">
      <div class="title">
        {{ $t('upload.commonApp') }} ({{ shared.pagination.total }})
      </div>
    </div>

    <div v-loading="shared.loading" class="app-list">
      <div v-for="(item, index) in shared.list" :key="index" class="item">
        <img :src="formatProcessUrl(item.appIcon)" alt="" class="logo" />
        <div class="center">
          <div class="name">{{ item.appName }}</div>
          <div v-if="item.appVersion" class="desc">
            {{ $t('upload.version') }}:{{ item.appVersion }}-{{
              formatSize(item.packageSize)
            }}
          </div>
        </div>
        <div class="right actions-right">
          <el-icon
            v-if="item.installStatus === 'pending'"
            class="spin"
            :size="26"
            ><Loading
          /></el-icon>
          <el-icon
            v-else
            class="install-ico"
            :size="22"
            @click.stop="installApp(item.appId)"
          >
            <Download />
          </el-icon>
        </div>
      </div>

      <el-empty
        v-if="!shared.loading && shared.list.length === 0"
        class="list-empty"
        :description="$t('common.noData')"
      />
    </div>

    <div v-if="shared.pagination.total > 0" class="pagination">
      <el-pagination
        v-model:page-size="shared.pagination.pageSize"
        hide-on-single-page
        :page-sizes="[10, 20, 30, 40]"
        layout="total, sizes, prev, pager, next"
        :total="shared.pagination.total"
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </div>
  </div>
</template>

<style scoped>
.module-team-shared {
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
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-fill-color-light);
  border-radius: 6px;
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

.actions-right {
  align-self: center;
  margin-top: 0;
}

.install-ico {
  flex-shrink: 0;
  color: #176ac5;
  cursor: pointer;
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
