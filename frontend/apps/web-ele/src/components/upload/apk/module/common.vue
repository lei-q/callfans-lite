<script lang="ts" setup>
import { Download, Loading } from '#/components/AppIcon/element-plus';
import { onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { mccAppDelApi, mccAppInstallApi, mccAppPageApi } from '#/api';
import { formatProcessUrl } from '#/utils/asset-url';

const props = defineProps<{
  deviceIds: Array<number | string>;
  filter: { appName?: string; deviceId?: number | string; ip?: string };
  refreshTick: number;
}>();

const emit = defineEmits<{
  commonIds: [ids: Array<number | string>];
  refreshInstalled: [];
  totalChange: [total: number];
}>();

const common = ref({
  checked: [] as Array<number | string>,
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

function formatSize(bytes?: number) {
  if (typeof bytes !== 'number' || Number.isNaN(bytes)) return '';
  const sizes = ['Bytes', 'KB', 'MB', 'GB'];
  let i = 0;
  let b = bytes;
  for (; i < sizes.length && b >= 1024; i++) b /= 1024;
  return `${Math.round(b * 100) / 100} ${sizes[Math.min(i, sizes.length - 1)]}`;
}

/** 单设备筛选时有 deviceId，否则向全部勾选设备推送安装 */
function installTargets(): Array<number | string> {
  const id = props.filter.deviceId;
  if (id !== undefined && id !== null && id !== '') return [id];
  return [...props.deviceIds];
}

function chooseApp(appId?: number | string) {
  if (appId === undefined || appId === null) return;
  const idx = common.value.checked.indexOf(appId);
  if (idx === -1) common.value.checked.push(appId);
  else common.value.checked.splice(idx, 1);
}

watch(
  () => [props.refreshTick, props.filter.appName] as const,
  () => {
    common.value.pagination.current = 1;
    void fetchList();
  },
);

onMounted(() => {
  void fetchList();
});

async function fetchList() {
  common.value.loading = true;
  try {
    const params: Record<string, unknown> = {
      pageNum: common.value.pagination.current,
      pageSize: common.value.pagination.pageSize,
    };
    if (props.filter.appName) params.appName = props.filter.appName;

    const res: any = await mccAppPageApi(params);
    const body = res.data;
    const results = body.records;
    common.value.pagination.total = body.total;
    common.value.list = results.map((el: any) => {
      el.installStatus = '';
      return el;
    });
    emit(
      'commonIds',
      common.value.list.map((el: any) => el.appId),
    );
    emit('totalChange', common.value.pagination.total);
  } catch {
    common.value.list = [];
    common.value.pagination.total = 0;
    emit('commonIds', []);
    emit('totalChange', 0);
  } finally {
    common.value.loading = false;
  }
}

async function deleteApp(appIds: Array<number | string>) {
  common.value.loading = true;
  try {
    const res: any = await mccAppDelApi({
      appFileType: 'often',
      appIds,
    });
    if (mccSuccess(res)) {
      common.value.checked = [];
      common.value.pagination.current = 1;
      await fetchList();
    }
  } finally {
    common.value.loading = false;
  }
}

async function installApp(appId: number | string) {
  const row = common.value.list.find((ele) => ele.appId === appId);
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
  common.value.pagination.current = p;
  void fetchList();
}

function onSizeChange(s: number) {
  common.value.pagination.pageSize = s;
  common.value.pagination.current = 1;
  void fetchList();
}
</script>

<template>
  <div class="module-common">
    <div class="header">
      <div class="title">
        {{ $t('upload.commonApp') }} ({{ common.pagination.total }})
      </div>
      <el-button
        v-if="common.checked.length"
        type="danger"
        size="small"
        @click="deleteApp(common.checked)"
      >
        {{ $t('upload.remove') }}
      </el-button>
    </div>

    <div v-loading="common.loading" class="app-list">
      <div
        v-for="(item, index) in common.list"
        :key="index"
        class="item"
        :class="{ active: common.checked.includes(item.appId) }"
        @click="chooseApp(item.appId)"
      >
        <img :src="formatProcessUrl(item.appIcon)" alt="" class="logo" />
        <div class="center">
          <div class="name">{{ item.appName }}</div>
          <div v-if="item.appVersion" class="desc">
            {{ $t('upload.version') }}:{{ item.appVersion }}-{{
              formatSize(Number(item.packageSize))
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
        v-if="!common.loading && common.list.length === 0"
        class="list-empty"
        :description="$t('common.noData')"
      />
    </div>

    <div v-if="common.pagination.total > 0" class="pagination">
      <el-pagination
        v-model:page-size="common.pagination.pageSize"
        hide-on-single-page
        :page-sizes="[10, 20, 30, 40]"
        layout="total, sizes, prev, pager, next"
        :total="common.pagination.total"
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </div>
  </div>
</template>

<style scoped>
.module-common {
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
