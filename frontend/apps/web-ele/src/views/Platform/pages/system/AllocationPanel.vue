<script lang="ts" setup>
/**
 * 「左右分配」面板：社媒账号 / 代理管理 / 容器资源管理共用。
 * 两个页签：
 *  - 为资源分配系统用户：左边勾选资源，右边会自动勾上这些资源共有的用户，调整用户后点「分配」。
 *  - 为系统用户分配资源：左边勾选用户，右边会自动勾上这些用户已有的资源，调整资源后点「分配」。
 * 提交时把「原来有、现在取消勾选」的绑定作为 delIds 一起带给后端。
 */
import type {
  AllocationApp,
  AllocationConfig,
  AllocationLockContext,
  AllocationMode,
} from './allocation-types';

import { computed, nextTick, onMounted, reactive, ref } from 'vue';

import { useUserStore } from '@vben/stores';

import { Refresh, Search } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';

import { formatProcessUrl } from '#/utils/asset-url';

const props = defineProps<{ config: AllocationConfig }>();

// 分配只在企业账号下有意义（用户目录、分配关系都以 OneCloud 平台为准）；个人账号不显示
const userStore = useUserStore();
const isEnterprise = computed(() => {
  const realm = (userStore.userInfo as any)?.realm;
  return !realm || realm === 'business';
});

const PAGE_SIZES = [10, 20, 50, 100];

const mode = ref<AllocationMode>('users');
const apps = ref<AllocationApp[]>([]);
const appId = ref<number | string>('');

interface Side {
  keyword: string;
  loading: boolean;
  onlySelected: boolean;
  page: number;
  rows: any[];
  selected: any[];
  size: number;
  total: number;
}
const newSide = (): Side => ({
  keyword: '',
  loading: false,
  onlySelected: false,
  page: 1,
  rows: [],
  selected: [],
  size: 20,
  total: 0,
});
const res = reactive<Side>(newSide());
const usr = reactive<Side>(newSide());
/** 驱动方（先选的一方）已有的绑定：用于计算 delIds */
const baseline = ref<string[]>([]);
const dirty = ref(false);
const submitting = ref(false);

const resTable = ref<any>();
const usrTable = ref<any>();

const resKey = (row: any) => String(props.config.resourceKey(row) ?? '');
const usrKey = (row: any) => String(row?.userId ?? row?.id ?? '');

const lockCtx = computed<AllocationLockContext>(() => ({
  mode: mode.value,
  selectedResources: res.selected,
  selectedUsers: usr.selected,
}));
function resLocked(row: any) {
  const fn = props.config.isResourceLocked;
  return fn ? fn(row, lockCtx.value) : row?.isLock === true;
}
function usrLocked(row: any) {
  const fn = props.config.isUserLocked;
  return fn ? fn(row, lockCtx.value) : row?.status === '1' || row?.status === 1;
}

const normRes = (r: any) =>
  props.config.normalizeResource ? props.config.normalizeResource(r) : r;
const normUsr = (r: any) =>
  props.config.normalizeUser ? props.config.normalizeUser(r) : r;

/** mode=users：资源是驱动方；mode=resources：用户是驱动方 */
const driver = computed(() => (mode.value === 'users' ? res : usr));
const driven = computed(() => (mode.value === 'users' ? usr : res));
const idOf = (side: 'res' | 'usr') => (side === 'res' ? resKey : usrKey);

const resShown = computed(() =>
  mode.value === 'resources' && res.onlySelected ? res.selected : res.rows,
);
const usrShown = computed(() =>
  mode.value === 'users' && usr.onlySelected ? usr.selected : usr.rows,
);

function selectedIdSet(side: 'res' | 'usr') {
  const s = side === 'res' ? res : usr;
  return new Set(s.selected.map((r) => idOf(side)(r)));
}

/** 按当前选中集合，把表格里可见行的勾选状态同步一遍（程序勾选不会触发 select 事件） */
async function syncChecks(side: 'res' | 'usr') {
  await nextTick();
  const table = (side === 'res' ? resTable : usrTable).value;
  if (!table) return;
  const ids = selectedIdSet(side);
  table.clearSelection();
  for (const row of side === 'res' ? resShown.value : usrShown.value) {
    if (ids.has(idOf(side)(row))) table.toggleRowSelection(row, true, true);
  }
}

async function loadResources() {
  res.loading = true;
  try {
    const r = await props.config.fetchResources({
      appId: appId.value || undefined,
      current: res.page,
      keyword: res.keyword.trim() || undefined,
      size: res.size,
    });
    res.rows = r.records.map((x) => normRes(x));
    res.total = r.total;
  } catch {
    res.rows = [];
    res.total = 0;
  } finally {
    res.loading = false;
  }
  await syncChecks('res');
}
async function loadUsers() {
  usr.loading = true;
  try {
    const r = await props.config.fetchUsers({
      current: usr.page,
      keyword: usr.keyword.trim() || undefined,
      size: usr.size,
    });
    usr.rows = r.records.map((x) => normUsr(x));
    usr.total = r.total;
  } catch {
    usr.rows = [];
    usr.total = 0;
  } finally {
    usr.loading = false;
  }
  await syncChecks('usr');
}

function upsert(list: any[], row: any, keyFn: (r: any) => string) {
  const k = keyFn(row);
  return list.some((x) => keyFn(x) === k) ? list : [...list, row];
}
function removeRow(list: any[], row: any, keyFn: (r: any) => string) {
  const k = keyFn(row);
  return list.filter((x) => keyFn(x) !== k);
}

/** 驱动方勾选变化后，向后端取这些记录已有的绑定，作为被驱动方的初始勾选 */
async function refreshDriven() {
  const isUsers = mode.value === 'users';
  const drv = driver.value;
  const target = driven.value;
  const ids = drv.selected.filter(
    (r) => !(isUsers ? resLocked(r) : usrLocked(r)),
  );
  const driverIds = ids.map((r) => (isUsers ? resKey(r) : usrKey(r)));
  if (driverIds.length === 0) {
    target.selected = [];
    baseline.value = [];
    await syncChecks(isUsers ? 'usr' : 'res');
    return;
  }
  try {
    const raw = isUsers
      ? await props.config.fetchUsersByResources(
          driverIds,
          appId.value || undefined,
        )
      : await props.config.fetchResourcesByUsers(
          driverIds,
          appId.value || undefined,
        );
    const rows = raw.map((x) => (isUsers ? normUsr(x) : normRes(x)));
    target.selected = rows.filter((r) => (isUsers ? usrKey(r) : resKey(r)));
    baseline.value = rows
      .map((r) => (isUsers ? usrKey(r) : resKey(r)))
      .filter(Boolean);
  } catch {
    target.selected = [];
    baseline.value = [];
  }
  await syncChecks(isUsers ? 'usr' : 'res');
}

function toggle(side: 'res' | 'usr', row: any, checked: boolean) {
  dirty.value = true;
  const s = side === 'res' ? res : usr;
  const keyFn = idOf(side);
  s.selected = checked
    ? upsert(s.selected, row, keyFn)
    : removeRow(s.selected, row, keyFn);
}
async function onSelect(side: 'res' | 'usr', selection: any[], row: any) {
  const checked = selection.some((x) => idOf(side)(x) === idOf(side)(row));
  toggle(side, row, checked);
  if (isDriver(side)) await refreshDriven();
}
async function onSelectAll(side: 'res' | 'usr', selection: any[]) {
  const rows = side === 'res' ? resShown.value : usrShown.value;
  const locked = side === 'res' ? resLocked : usrLocked;
  const keyFn = idOf(side);
  const s = side === 'res' ? res : usr;
  dirty.value = true;
  if (selection.length > 0) {
    let next = s.selected;
    for (const r of rows) if (!locked(r)) next = upsert(next, r, keyFn);
    s.selected = next;
  } else {
    let next = s.selected;
    for (const r of rows) if (!locked(r)) next = removeRow(next, r, keyFn);
    s.selected = next;
  }
  await (isDriver(side) ? refreshDriven() : syncChecks(side));
}
const isDriver = (side: 'res' | 'usr') =>
  (mode.value === 'users') === (side === 'res');

function onOnlySelected(side: 'res' | 'usr') {
  void syncChecks(side);
}

async function searchSide(side: 'res' | 'usr') {
  const s = side === 'res' ? res : usr;
  s.page = 1;
  s.onlySelected = false;
  await (side === 'res' ? loadResources() : loadUsers());
}
async function resetSide(side: 'res' | 'usr') {
  (side === 'res' ? res : usr).keyword = '';
  await searchSide(side);
}
async function changePage(side: 'res' | 'usr', page: number) {
  (side === 'res' ? res : usr).page = page;
  await (side === 'res' ? loadResources() : loadUsers());
}
async function changeSize(side: 'res' | 'usr', size: number) {
  const s = side === 'res' ? res : usr;
  s.size = size;
  s.page = 1;
  await (side === 'res' ? loadResources() : loadUsers());
}

function clearSelections() {
  res.selected = [];
  usr.selected = [];
  res.onlySelected = false;
  usr.onlySelected = false;
  baseline.value = [];
}

async function reloadAll() {
  await Promise.all([loadResources(), loadUsers()]);
}

async function switchTab(next: AllocationMode) {
  if (next === mode.value) return;
  if (dirty.value) {
    try {
      await ElMessageBox.confirm(
        '当前分配有未保存的修改，确定要离开吗？',
        '有未保存的修改',
        { type: 'warning' },
      );
    } catch {
      return;
    }
  }
  mode.value = next;
  dirty.value = false;
  clearSelections();
  res.keyword = '';
  usr.keyword = '';
  res.page = 1;
  usr.page = 1;
  await reloadAll();
}

async function pickApp(id: number | string) {
  if (id === appId.value) return;
  appId.value = id;
  clearSelections();
  res.page = 1;
  res.keyword = '';
  await loadResources();
}

// ───── 分配记录 / 结果 ─────
interface LogItem {
  direction: string;
  message: string;
  resourceCount: number;
  success: boolean;
  time: string;
  userCount: number;
}
const logs = ref<LogItem[]>([]);
const result = ref<LogItem | null>(null);
const resultVisible = ref(false);
function pushLog(item: LogItem) {
  logs.value = [item, ...logs.value].slice(0, 20);
  result.value = item;
  resultVisible.value = true;
}

async function assign() {
  const isUsers = mode.value === 'users';
  const resIds = res.selected
    .filter((r) => !resLocked(r))
    .map((r) => resKey(r))
    .filter(Boolean);
  const usrIds = usr.selected
    .filter((r) => !usrLocked(r))
    .map((r) => usrKey(r))
    .filter(Boolean);
  if ((isUsers ? resIds : usrIds).length === 0) {
    ElMessage.warning('请勾选左侧列表信息后再试！');
    return;
  }
  const drivenIds = new Set(isUsers ? usrIds : resIds);
  const drivenSelectedAll = selectedIdSet(isUsers ? 'usr' : 'res');
  const delIds = baseline.value.filter(
    (id) => !drivenIds.has(id) && !drivenSelectedAll.has(id),
  );
  try {
    await ElMessageBox.confirm(
      `确定执行本次分配吗？共 ${resIds.length} 个${props.config.resourceUnit}、${usrIds.length} 个用户。`,
      '确认分配',
      { cancelButtonText: '取消', confirmButtonText: '确定', type: 'warning' },
    );
  } catch {
    return;
  }
  const direction = props.config.directionLabels[isUsers ? 0 : 1];
  submitting.value = true;
  try {
    await props.config.submit({
      appId: appId.value || undefined,
      delIds,
      mode: mode.value,
      resourceIds: resIds,
      userIds: usrIds,
    });
    ElMessage.success(
      `分配成功：${resIds.length} 个${props.config.resourceUnit} / ${usrIds.length} 个用户`,
    );
    logs.value = [
      {
        direction,
        message: '',
        resourceCount: resIds.length,
        success: true,
        time: new Date().toLocaleString(),
        userCount: usrIds.length,
      },
      ...logs.value,
    ].slice(0, 20);
    dirty.value = false;
    clearSelections();
    await reloadAll();
  } catch (error: any) {
    pushLog({
      direction,
      message: error?.message || '分配失败',
      resourceCount: resIds.length,
      success: false,
      time: new Date().toLocaleString(),
      userCount: usrIds.length,
    });
  } finally {
    submitting.value = false;
  }
}

const resultRows = computed(() =>
  result.value
    ? [
        ['分配方向', result.value.direction],
        ['资源数量', String(result.value.resourceCount)],
        ['用户数量', String(result.value.userCount)],
        ['操作时间', result.value.time],
      ]
    : [],
);

onMounted(async () => {
  if (props.config.fetchApps) {
    try {
      apps.value = await props.config.fetchApps();
      if (apps.value.length > 0) appId.value = apps.value[0]!.id;
    } catch {
      apps.value = [];
    }
  }
  await reloadAll();
});
</script>

<template>
  <el-empty
    v-if="!isEnterprise"
    description="分配功能仅企业账号可用：请用企业账号登录后再分配账号、代理与设备"
  />
  <div v-else class="alloc">
    <div class="alloc-head">
      <el-tabs
        :model-value="mode"
        type="card"
        @tab-change="(n: any) => switchTab(n)"
      >
        <el-tab-pane :label="config.tabs[0]" name="users" />
        <el-tab-pane :label="config.tabs[1]" name="resources" />
      </el-tabs>
      <el-button link type="primary" @click="resultVisible = true">
        分配记录
      </el-button>
    </div>

    <div class="alloc-panels" :class="[{ 'is-reverse': mode === 'resources' }]">
      <!-- 资源面板 -->
      <section class="alloc-panel">
        <div v-if="apps.length > 0" class="alloc-apps">
          <el-tooltip
            v-for="a in apps"
            :key="a.id"
            :content="a.name"
            placement="top"
          >
            <div
              class="alloc-app"
              :class="[{ active: a.id === appId }]"
              @click="pickApp(a.id)"
            >
              <el-avatar
                v-if="a.logo"
                :size="36"
                :src="formatProcessUrl(a.logo)"
              />
              <el-avatar v-else :size="36">
                {{ (a.name || '?').slice(0, 1) }}
              </el-avatar>
            </div>
          </el-tooltip>
        </div>
        <div class="alloc-toolbar">
          <el-input
            v-model="res.keyword"
            clearable
            :placeholder="config.resourceSearchPlaceholder"
            @keyup.enter="searchSide('res')"
          />
          <el-button
            :icon="Search"
            circle
            type="primary"
            @click="searchSide('res')"
          />
          <el-button :icon="Refresh" circle @click="resetSide('res')" />
        </div>
        <div class="alloc-only">
          <el-checkbox
            v-if="mode === 'resources'"
            v-model="res.onlySelected"
            @change="onOnlySelected('res')"
          >
            仅展示已勾选
          </el-checkbox>
        </div>
        <div class="alloc-table">
          <el-table
            ref="resTable"
            v-loading="res.loading"
            :data="resShown"
            :row-class-name="
              ({ row }: any) => (resLocked(row) ? 'is-locked' : '')
            "
            :row-key="resKey"
            height="100%"
            @select="(s: any[], r: any) => onSelect('res', s, r)"
            @select-all="(s: any[]) => onSelectAll('res', s)"
          >
            <el-table-column
              type="selection"
              width="48"
              :selectable="(r: any) => !resLocked(r)"
            />
            <el-table-column
              v-for="c in config.resourceColumns"
              :key="c.label"
              :label="c.label"
              :min-width="c.minWidth || 120"
              :prop="c.prop"
              show-overflow-tooltip
            >
              <template v-if="c.formatter" #default="{ row }">
                {{ c.formatter(row) || '—' }}
              </template>
            </el-table-column>
          </el-table>
        </div>
        <div
          v-show="!(mode === 'resources' && res.onlySelected)"
          class="alloc-pager"
        >
          <el-pagination
            background
            layout="total, sizes, prev, pager, next"
            size="small"
            :current-page="res.page"
            :page-size="res.size"
            :page-sizes="PAGE_SIZES"
            :total="res.total"
            @current-change="(p: number) => changePage('res', p)"
            @size-change="(s: number) => changeSize('res', s)"
          />
        </div>
      </section>

      <!-- 中间：分配按钮 -->
      <div class="alloc-action">
        <el-button
          class="alloc-btn"
          :loading="submitting"
          type="primary"
          @click="assign"
        >
          分配
        </el-button>
        <div class="alloc-flow">选择资源 → 选择用户 → 确认分配</div>
      </div>

      <!-- 用户面板 -->
      <section class="alloc-panel alloc-panel--narrow">
        <div v-if="apps.length > 0" class="alloc-apps alloc-apps--spacer"></div>
        <div class="alloc-toolbar">
          <el-input
            v-model="usr.keyword"
            clearable
            :placeholder="config.userSearchPlaceholder"
            @keyup.enter="searchSide('usr')"
          />
          <el-button
            :icon="Search"
            circle
            type="primary"
            @click="searchSide('usr')"
          />
          <el-button :icon="Refresh" circle @click="resetSide('usr')" />
        </div>
        <div class="alloc-only">
          <el-checkbox
            v-if="mode === 'users'"
            v-model="usr.onlySelected"
            @change="onOnlySelected('usr')"
          >
            仅展示已勾选
          </el-checkbox>
        </div>
        <div class="alloc-table">
          <el-table
            ref="usrTable"
            v-loading="usr.loading"
            :data="usrShown"
            :row-class-name="
              ({ row }: any) => (usrLocked(row) ? 'is-locked' : '')
            "
            :row-key="usrKey"
            height="100%"
            @select="(s: any[], r: any) => onSelect('usr', s, r)"
            @select-all="(s: any[]) => onSelectAll('usr', s)"
          >
            <el-table-column
              type="selection"
              width="48"
              :selectable="(r: any) => !usrLocked(r)"
            />
            <el-table-column
              label="用户名"
              min-width="120"
              prop="userName"
              show-overflow-tooltip
            />
            <el-table-column
              label="昵称"
              min-width="120"
              prop="nickName"
              show-overflow-tooltip
            />
          </el-table>
        </div>
        <div
          v-show="!(mode === 'users' && usr.onlySelected)"
          class="alloc-pager"
        >
          <el-pagination
            background
            layout="total, sizes, prev, pager, next"
            size="small"
            :current-page="usr.page"
            :page-size="usr.size"
            :page-sizes="PAGE_SIZES"
            :total="usr.total"
            @current-change="(p: number) => changePage('usr', p)"
            @size-change="(s: number) => changeSize('usr', s)"
          />
        </div>
      </section>
    </div>

    <el-dialog v-model="resultVisible" title="分配结果" width="560px">
      <div v-if="result" class="alloc-result">
        <div
          class="alloc-result-title"
          :class="[result.success ? 'ok' : 'fail']"
        >
          {{ result.success ? '分配成功' : '分配失败' }}
        </div>
        <div v-if="!result.success && result.message" class="alloc-result-msg">
          {{ result.message }}
        </div>
        <div v-for="[k, v] in resultRows" :key="k" class="alloc-result-row">
          <span class="k">{{ k }}</span
          ><span class="v">{{ v }}</span>
        </div>
      </div>
      <div class="alloc-log-title">最近分配记录</div>
      <el-table :data="logs" empty-text="-" max-height="220" size="small">
        <el-table-column label="操作时间" prop="time" width="170" />
        <el-table-column label="分配方向" min-width="170" prop="direction" />
        <el-table-column label="资源数量" prop="resourceCount" width="90" />
        <el-table-column label="用户数量" prop="userCount" width="90" />
        <el-table-column label="结果" width="80">
          <template #default="{ row }">
            {{ row.success ? '成功' : '失败' }}
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button type="primary" @click="resultVisible = false">
          确定
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.alloc {
  width: 100%;
  min-width: 0;
}
.alloc-head {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  justify-content: space-between;
  min-width: 0;
}
.alloc-head :deep(.el-tabs) {
  flex: 1 1 0;
  min-width: 0;
}
.alloc-panels {
  display: flex;
  gap: 12px;
  align-items: stretch;
}
.alloc-panels.is-reverse {
  flex-direction: row-reverse;
}
.alloc-panel {
  display: flex;
  flex: 3 1 0;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  padding: 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}
.alloc-panel--narrow {
  flex: 2 1 0;
}
.alloc-apps {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  min-height: 44px;
}
.alloc-apps--spacer {
  visibility: hidden;
}
.alloc-app {
  padding: 2px;
  cursor: pointer;
  border: 2px solid transparent;
  border-radius: 50%;
  opacity: 0.7;
}
.alloc-app.active {
  border-color: var(--el-color-primary);
  opacity: 1;
}
.alloc-toolbar {
  display: flex;
  gap: 8px;
  align-items: center;
}
.alloc-only {
  min-height: 24px;
}
.alloc-table {
  /* 跟随可视高度，窗口矮时不至于撑出整页滚动 */
  height: clamp(280px, calc(100vh - 500px), 720px);
  min-width: 0;
}
.alloc-pager {
  display: flex;
  justify-content: flex-end;
}
.alloc-action {
  display: flex;
  flex: 0 0 110px;
  flex-direction: column;
  gap: 10px;
  align-items: center;
  justify-content: center;
}
.alloc-btn {
  width: 84px;
}
.alloc-flow {
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
  text-align: center;
}
:deep(.is-locked) {
  color: var(--el-text-color-placeholder);
  background: var(--el-fill-color-light);
}
.alloc-result-title {
  font-size: 16px;
  font-weight: 600;
}
.alloc-result-title.ok {
  color: var(--el-color-success);
}
.alloc-result-title.fail {
  color: var(--el-color-danger);
}
.alloc-result-msg {
  margin: 6px 0;
  color: var(--el-color-danger);
}
.alloc-result-row {
  display: flex;
  gap: 12px;
  padding: 4px 0;
}
.alloc-result-row .k {
  width: 80px;
  color: var(--el-text-color-secondary);
}
.alloc-log-title {
  margin: 14px 0 6px;
  font-weight: 600;
}
</style>
