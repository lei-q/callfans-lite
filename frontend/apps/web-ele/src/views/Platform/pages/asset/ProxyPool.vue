<script lang="ts" setup>
/** 代理池：代理资产的筛选、新增/导入、分组、批量编辑、解绑、删除、连通性检测。 */
import { computed, onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  addAssetProxyRemarkApi,
  batchDelAssetProxyApi,
  batchUnbindAssetProxyApi,
  downloadAssetProxyTemplateApi,
  getAssetGroupApi,
  getAssetProxyNumApi,
  getAssetProxyPageApi,
  getAssetProxyRegionTreeApi,
  importAssetProxyApi,
  testAssetNetworkApi,
} from '#/api/core/platform-asset';

import ProxyBatchEditModal from './proxy-pool/ProxyBatchEditModal.vue';
import ProxyFormModal from './proxy-pool/ProxyFormModal.vue';
import ProxyGroupModal from './proxy-pool/ProxyGroupModal.vue';

defineOptions({ name: 'PlatformProxyPool' });

const router = useRouter();
const STATUS_NAME: Record<string, string> = {
  ARREARAGE: '欠费',
  BINDING: '使用中',
  INVALID: '失效',
  LEISURE: '空闲',
};
const STATUS_COLOR: Record<string, string> = {
  ARREARAGE: '#f56c6c',
  BINDING: '#409eff',
  INVALID: '#909399',
  LEISURE: '#67c23a',
};
const SORT_OPTIONS = [
  { label: '按风险排序（低风险优先）', value: 'RISK' },
  { label: '按录入时间排序（新录入优先）', value: 'TIME' },
];

const stats = ref([
  { key: 'proxyTotalNum', title: '代理池', value: 0 },
  { key: 'proxyUsedNum', title: '运行中代理', value: 0 },
  { key: 'proxyWaitNum', title: '待使用代理', value: 0 },
  { key: 'proxyRiskNum', title: '风控代理', value: 0 },
]);
const regionOptions = ref<any[]>([]);
const groups = ref<any[]>([]);
const query = reactive<{
  areaPath: string[][];
  proxyGroup: string[];
  proxySearch: string;
  sortType: string;
}>({
  areaPath: [],
  proxyGroup: [],
  proxySearch: '',
  sortType: '',
});
const pager = reactive({ current: 1, size: 10, total: 0 });
const rows = ref<any[]>([]);
const loading = ref(false);
const tableRef = ref<any>();
/** 跨页选中：proxyId -> 行 */
const selectedMap = reactive(new Map<string, any>());
const selectedCount = computed(() => selectedMap.size);

const showForm = ref(false);
const showGroup = ref(false);
const showEdit = ref(false);
const importInput = ref<HTMLInputElement>();
const importing = ref(false);
const unbinding = ref(false);
const testing = ref(false);
const editingId = ref('');
const editingValue = ref('');
let remarkSaving = false;

const idOf = (r: any) => String(r.proxyId ?? r.id ?? '');
const selectedIds = () => [...selectedMap.keys()];
const join = (v: any) =>
  Array.isArray(v) ? v.filter(Boolean).join(', ') : (v ?? '');
const statusText = (r: any) =>
  (r.networkStatusName || STATUS_NAME[r.networkStatus] || '').trim();

async function loadStats() {
  try {
    const r: any = await getAssetProxyNumApi();
    const d = r?.data ?? {};
    for (const s of stats.value) s.value = Number(d[s.key] ?? 0) || 0;
  } catch {}
}
function toTree(list: any): any[] {
  return Array.isArray(list)
    ? list
        .filter((n) => n?.name)
        .map((n) => ({
          children: toTree(n.children),
          label: n.name,
          value: n.name,
        }))
    : [];
}
async function loadRegion() {
  try {
    const r: any = await getAssetProxyRegionTreeApi();
    regionOptions.value = toTree(r?.data);
  } catch {
    regionOptions.value = [];
  }
}
async function loadGroups() {
  try {
    const r: any = await getAssetGroupApi();
    const d = r?.data;
    groups.value = (Array.isArray(d) ? d : []).filter((g: any) => g?.id);
  } catch {
    groups.value = [];
  }
}

async function load() {
  loading.value = true;
  try {
    const p: Record<string, any> = { current: pager.current, size: pager.size };
    if (query.areaPath.length > 0)
      p.area = query.areaPath.map((x) => x[x.length - 1]);
    if (query.proxySearch.trim()) p.proxy = query.proxySearch.trim();
    if (query.proxyGroup.length > 0) p.suiteIds = query.proxyGroup;
    if (query.sortType) p.sortType = query.sortType;
    const r = await getAssetProxyPageApi(p);
    rows.value = r.records;
    pager.total = r.total;
    await Promise.resolve();
    syncSelection();
  } finally {
    loading.value = false;
  }
}
function syncSelection() {
  const t = tableRef.value;
  if (!t) return;
  t.clearSelection();
  for (const r of rows.value)
    if (selectedMap.has(idOf(r))) t.toggleRowSelection(r, true);
}
function onSelect(selection: any[]) {
  // 仅更新当前页的选中状态，保留其他页
  const cur = new Set(rows.value.map((x) => idOf(x)));
  for (const id of selectedMap.keys()) if (cur.has(id)) selectedMap.delete(id);
  for (const r of selection) selectedMap.set(idOf(r), r);
}
function search() {
  pager.current = 1;
  void load();
}
function reset() {
  query.areaPath = [];
  query.proxyGroup = [];
  query.proxySearch = '';
  query.sortType = '';
  search();
}
function refreshAll() {
  void load();
  void loadStats();
  void loadRegion();
}

async function copy(text: string) {
  if (!text) return;
  try {
    await navigator.clipboard.writeText(text);
  } catch {
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.style.cssText = 'position:fixed;opacity:0';
    document.body.append(ta);
    ta.select();
    document.execCommand('copy');
    ta.remove();
  }
  ElMessage.success('复制成功');
}

function startEdit(row: any) {
  const id = idOf(row);
  if (!id) return ElMessage.warning('代理ID缺失');
  editingId.value = id;
  editingValue.value = row.remark ?? '';
}
async function confirmEdit() {
  if (!editingId.value || remarkSaving) return;
  remarkSaving = true;
  const id = editingId.value;
  try {
    await addAssetProxyRemarkApi({
      proxyId: id,
      remark: editingValue.value.trim(),
    });
    ElMessage.success('备注更新成功');
    await load();
  } finally {
    remarkSaving = false;
    editingId.value = '';
    editingValue.value = '';
  }
}

async function confirmBox(msg: string, title: string) {
  try {
    await ElMessageBox.confirm(msg, title, { type: 'warning' });
    return true;
  } catch {
    return false;
  }
}
async function batchDelete() {
  const ids = selectedIds();
  if (ids.length === 0) return ElMessage.warning('请先选择要删除的代理');
  if (
    !(await confirmBox(
      `确定要删除选中的 ${ids.length} 条代理吗？`,
      '批量删除确认',
    ))
  )
    return;
  await batchDelAssetProxyApi(ids);
  ElMessage.success('批量删除成功');
  selectedMap.clear();
  refreshAll();
}
async function batchUnbind() {
  if (unbinding.value) return;
  const ids = selectedIds();
  if (ids.length === 0) return ElMessage.warning('请先选择要解绑的代理');
  if (
    !(await confirmBox(
      `确定要对选中的 ${ids.length} 条代理执行批量解绑吗？`,
      '批量解绑确认',
    ))
  )
    return;
  unbinding.value = true;
  try {
    await batchUnbindAssetProxyApi(ids);
    ElMessage.success(`成功解绑 ${ids.length} 条代理`);
    refreshAll();
  } finally {
    unbinding.value = false;
  }
}
function openGroup() {
  if (selectedIds().length === 0)
    return ElMessage.warning('请先选择要分组的代理');
  showGroup.value = true;
}
function openEdit() {
  if (selectedIds().length === 0)
    return ElMessage.warning('请先选择要编辑的代理');
  showEdit.value = true;
}
async function networkTest() {
  if (testing.value) return;
  const ids = selectedIds();
  if (ids.length === 0) return ElMessage.warning('请先选择要直接检测的代理');
  if (
    !(await confirmBox(
      `确定要对选中的 ${ids.length} 条代理执行直接检测吗？`,
      '直接检测确认',
    ))
  )
    return;
  testing.value = true;
  try {
    const res = await testAssetNetworkApi(ids);
    ElMessage.success(
      res?.msg && res.msg !== 'success' ? res.msg : '直接检测成功',
    );
    await load();
  } finally {
    testing.value = false;
  }
}

function saveBlob(res: any, name: string) {
  const blob: Blob =
    res?.data instanceof Blob ? res.data : new Blob([res?.data ?? res]);
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  document.body.append(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}
async function downloadTemplate() {
  try {
    saveBlob(await downloadAssetProxyTemplateApi(), 'proxy_template.csv');
  } catch {
    ElMessage.error('下载失败');
  }
}
async function onImport(e: Event) {
  const input = e.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = '';
  if (!file) return;
  importing.value = true;
  try {
    await importAssetProxyApi({ file });
    ElMessage.success('导入代理成功');
    refreshAll();
  } finally {
    importing.value = false;
  }
}
function gotoAssociation() {
  void router.push({ path: '/platform', query: { m: 3022 } });
}
function riskStyle(r: any) {
  return r.color ? { color: r.color } : {};
}
function expireStyle(r: any) {
  const t = new Date(String(r.expireTime).replaceAll('-', '/')).getTime();
  const danger =
    r.isNearExpire === true || (Number.isFinite(t) && t < Date.now());
  return danger ? { color: 'var(--el-color-danger)', fontWeight: 500 } : {};
}

onMounted(() => {
  void load();
  void loadStats();
  void loadRegion();
  void loadGroups();
});
</script>

<template>
  <div class="pp">
    <el-row :gutter="16" class="pp-stats">
      <el-col v-for="s in stats" :key="s.key" :md="6" :sm="12" :xs="24">
        <el-card shadow="hover">
          <div class="pp-stat-title">{{ s.title }}</div>
          <div class="pp-stat-value">{{ s.value }}</div>
        </el-card>
      </el-col>
    </el-row>

    <el-form :model="query" class="pp-filter" inline @submit.prevent="search">
      <el-form-item label="地区筛选">
        <el-cascader
          v-model="query.areaPath"
          clearable
          collapse-tags
          collapse-tags-tooltip
          filterable
          :options="regionOptions"
          placeholder="请选择地区"
          :props="{ multiple: true, emitPath: true }"
          :show-all-levels="false"
          style="width: 220px"
        />
      </el-form-item>
      <el-form-item label="代理搜索">
        <el-input
          v-model="query.proxySearch"
          clearable
          placeholder="请输入代理关键词"
          style="width: 200px"
        />
      </el-form-item>
      <el-form-item label="代理分组">
        <el-select
          v-model="query.proxyGroup"
          clearable
          collapse-tags
          collapse-tags-tooltip
          filterable
          multiple
          placeholder="请选择代理分组"
          style="width: 220px"
        >
          <el-option
            v-for="g in groups"
            :key="g.id"
            :label="`${g.suiteName}（${g.proxyAmount ?? 0}）`"
            :value="String(g.id)"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="排序条件">
        <el-select
          v-model="query.sortType"
          clearable
          placeholder="请选择排序"
          style="width: 220px"
        >
          <el-option
            v-for="o in SORT_OPTIONS"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </el-form-item>
    </el-form>

    <div class="pp-actions">
      <el-button type="primary" @click="showForm = true">新增</el-button>
      <el-button
        :loading="importing"
        type="primary"
        @click="importInput?.click()"
      >
        导入
      </el-button>
      <input
        ref="importInput"
        accept=".csv"
        style="display: none"
        type="file"
        @change="onImport"
      />
      <el-button type="primary" @click="downloadTemplate">下载模板</el-button>
      <el-button type="danger" @click="batchDelete">批量删除</el-button>
      <el-button :loading="unbinding" type="danger" @click="batchUnbind">
        批量解绑
      </el-button>
      <el-button type="primary" @click="openGroup">代理分组</el-button>
      <el-button type="primary" @click="openEdit">批量编辑</el-button>
      <el-button :loading="testing" type="primary" @click="networkTest">
        直接检测
      </el-button>
      <el-button type="primary" @click="gotoAssociation">关联配置</el-button>
    </div>

    <el-table
      ref="tableRef"
      v-loading="loading"
      border
      :data="rows"
      row-key="proxyId"
      @select="onSelect"
      @select-all="onSelect"
    >
      <el-table-column align="center" type="selection" width="50" />
      <el-table-column label="所属地区" min-width="120" prop="area" />
      <el-table-column label="网络状态" min-width="100">
        <template #default="{ row }">
          <span
            v-if="row.available === true"
            style="color: #67c23a; font-weight: 500"
            >可用</span
          >
          <span
            v-else-if="row.available === false"
            style="color: #f56c6c; font-weight: 500"
            >不可用</span
          >
          <span v-else class="pp-dim">—</span>
        </template>
      </el-table-column>
      <el-table-column label="录入时间" min-width="160" prop="inputTime" />
      <el-table-column label="协议" min-width="90" prop="protocol" />
      <el-table-column label="IP" min-width="140" prop="ip" />
      <el-table-column label="端口号" min-width="90" prop="proxyLinkPort" />
      <el-table-column label="用户名" min-width="110" prop="username" />
      <el-table-column label="密码" min-width="110" prop="password" />
      <el-table-column label="链接" min-width="180">
        <template #default="{ row }">
          <span
            class="pp-link"
            :title="row.link || ''"
            @click.stop="copy(row.link || '')"
            >{{ row.link }}</span
          >
        </template>
      </el-table-column>
      <el-table-column label="到期时间" min-width="170">
        <template #default="{ row }">
          <span
            v-if="row.expireTime"
            :style="expireStyle(row)"
            style="white-space: nowrap"
            >{{ row.expireTime }}</span
          >
          <span v-else class="pp-dim">—</span>
        </template>
      </el-table-column>
      <el-table-column label="剩余天数" min-width="90">
        <template #default="{ row }">
          <span
            v-if="row.surplusDays != null && row.surplusDays !== ''"
            :style="{ color: row.surplusDaysColor || undefined }"
            >{{ row.surplusDays }}</span
          >
        </template>
      </el-table-column>
      <el-table-column label="代理分组" min-width="120">
        <template #default="{ row }">{{ join(row.suiteName) }}</template>
      </el-table-column>
      <el-table-column label="备注（双击编辑）" min-width="140">
        <template #default="{ row }">
          <el-input
            v-if="editingId === idOf(row)"
            v-model="editingValue"
            autofocus
            :maxlength="50"
            placeholder="请输入备注"
            size="small"
            @blur="confirmEdit"
            @keydown.enter="confirmEdit"
          />
          <span
            v-else
            class="pp-remark"
            :title="row.remark"
            @dblclick.stop.prevent="startEdit(row)"
            >{{ row.remark || ' ' }}</span
          >
        </template>
      </el-table-column>
      <el-table-column label="关联设备" min-width="170" show-overflow-tooltip>
        <template #default="{ row }">{{ join(row.deviceIp) }}</template>
      </el-table-column>
      <el-table-column label="关联账号" min-width="170" show-overflow-tooltip>
        <template #default="{ row }">{{ join(row.appAccounts) }}</template>
      </el-table-column>
      <el-table-column label="风险提示" min-width="130">
        <template #default="{ row }">
          <span :style="riskStyle(row)">{{ row.riskTips }}</span>
        </template>
      </el-table-column>
      <el-table-column fixed="right" label="状态" min-width="110">
        <template #default="{ row }">
          <span
            v-if="statusText(row)"
            :style="{
              color: STATUS_COLOR[row.networkStatus] || undefined,
              fontWeight: 500,
              whiteSpace: 'nowrap',
            }"
            >{{ statusText(row)
            }}{{ row.isNearExpire ? '（待续费）' : '' }}</span
          >
          <span v-else class="pp-dim">—</span>
        </template>
      </el-table-column>
    </el-table>

    <div class="pp-pager">
      <span class="pp-dim">已选 {{ selectedCount }} 条</span>
      <el-pagination
        v-model:current-page="pager.current"
        v-model:page-size="pager.size"
        layout="prev, pager, next, sizes, total"
        :page-sizes="[10, 20, 50, 100]"
        :total="pager.total"
        @current-change="load"
        @size-change="search"
      />
    </div>

    <ProxyFormModal v-model="showForm" @success="refreshAll" />
    <ProxyGroupModal
      v-model="showGroup"
      :groups="groups"
      :proxy-ids="selectedIds()"
      @success="
        () => {
          load();
          loadGroups();
        }
      "
    />
    <ProxyBatchEditModal
      v-model="showEdit"
      :proxy-ids="selectedIds()"
      @success="
        () => {
          selectedMap.clear();
          refreshAll();
        }
      "
    />
  </div>
</template>

<style scoped>
.pp-stats {
  margin-bottom: 12px;
}
.pp-stat-title {
  color: var(--el-text-color-secondary);
  font-size: 14px;
}
.pp-stat-value {
  font-size: 26px;
  font-weight: 600;
  margin-top: 6px;
}
.pp-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}
.pp-actions .el-button {
  margin-left: 0;
}
.pp-pager {
  align-items: center;
  display: flex;
  justify-content: space-between;
  margin-top: 12px;
}
.pp-dim {
  color: var(--el-text-color-placeholder);
}
.pp-link {
  color: var(--el-color-primary);
  cursor: pointer;
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pp-remark {
  display: block;
  min-height: 22px;
  overflow: hidden;
  padding: 2px 6px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
