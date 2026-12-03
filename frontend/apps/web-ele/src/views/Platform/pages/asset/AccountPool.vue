<script lang="ts" setup>
import type { Opt } from './account-pool/util';

/** 账号池：账号资产的查询、录入、导入、分组、锁定、批量编辑（对应 platform 的账号池页面）。 */
import { computed, nextTick, onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  addAssetAccountRemarkApi,
  batchDelAssetAccountApi,
  batchUnbindAssetAccountApi,
  downloadAssetAccountTemplateApi,
  getAssetAccountNumApi,
  getAssetAccountPageApi,
  getAssetAppListApi,
  getAssetEnumsApi,
  getAssetGroupApi,
  importAssetAccountApi,
  lockAssetAccountApi,
} from '#/api';

import AccountFormDialog from './account-pool/AccountFormDialog.vue';
import BatchEditDialog from './account-pool/BatchEditDialog.vue';
import GroupDialog from './account-pool/GroupDialog.vue';
import {
  copyText,
  enumOptions,
  LOGIN_STATUS_FALLBACK,
  RISK_LEVEL_FALLBACK,
  riskColor,
  riskText,
  SORT_FALLBACK,
  usageText,
} from './account-pool/util';

defineOptions({ name: 'PlatformAccountPool' });

const router = useRouter();

const filter = reactive({
  accountGroup: [] as string[],
  accountSearch: '',
  platform: [] as string[],
  sortType: '',
});
const pager = reactive({ current: 1, size: 10, total: 0 });
const rows = ref<any[]>([]);
const loading = ref(false);
const tableRef = ref();
const selected = ref<any[]>([]);

const stats = reactive({ pending: 0, risk: 0, running: 0, total: 0 });
const groups = ref<any[]>([]);
const platforms = ref<Array<{ applicationName: string; id: string }>>([]);
const sortOptions = ref<Opt[]>(SORT_FALLBACK);
const riskOptions = ref<Opt[]>(RISK_LEVEL_FALLBACK);
const loginOptions = ref<Opt[]>(LOGIN_STATUS_FALLBACK);

const importPlatform = ref('');
const importing = ref(false);
const locking = ref(false);
const unbinding = ref(false);
const fileInput = ref<HTMLInputElement>();

const formDialog = ref();
const groupDialog = ref();
const batchDialog = ref();

const editingId = ref<null | string>(null);
const editingValue = ref('');
const savingRemark = ref(false);

const rowId = (r: any) => String(r.accountId ?? r.id ?? '');
const num = (v: any) => (Number.isFinite(Number(v)) ? Number(v) : 0);
const selectedIds = computed(() => [
  ...new Set(selected.value.map((r) => rowId(r)).filter(Boolean)),
]);

async function load() {
  loading.value = true;
  try {
    const p: Record<string, any> = { current: pager.current, size: pager.size };
    if (filter.accountSearch) p.accountName = filter.accountSearch;
    if (filter.accountGroup.length > 0) p.suiteIds = filter.accountGroup;
    if (filter.platform.length > 0) p.appIds = filter.platform;
    if (filter.sortType) p.sortType = filter.sortType;
    const r = await getAssetAccountPageApi(p);
    rows.value = r.records;
    pager.total = r.total;
    // 导入平台默认跟随单选的平台筛选
    if (filter.platform.length === 1)
      importPlatform.value = filter.platform[0] as string;
  } finally {
    loading.value = false;
  }
}
const search = () => {
  pager.current = 1;
  void load();
};
function reset() {
  Object.assign(filter, {
    accountGroup: [],
    accountSearch: '',
    platform: [],
    sortType: '',
  });
  search();
}

async function loadStats() {
  try {
    const res: any = await getAssetAccountNumApi();
    const d = res?.data ?? {};
    Object.assign(stats, {
      pending: num(d.accountWaitNum),
      risk: num(d.accountRiskNum),
      running: num(d.accountUsedNum),
      total: num(d.accountTotalNum),
    });
  } catch {
    /* 统计失败不影响列表 */
  }
}
async function loadGroups() {
  try {
    const res: any = await getAssetGroupApi();
    groups.value = (Array.isArray(res?.data) ? res.data : []).filter(
      (g: any) => g?.id,
    );
  } catch {
    groups.value = [];
  }
}
async function loadPlatforms() {
  try {
    const r = await getAssetAppListApi({
      applicationStatus: 0,
      current: 1,
      size: 200,
    });
    platforms.value = r.records.filter((a: any) => a.id);
  } catch {
    /* ignore */
  }
}
async function loadEnums() {
  try {
    const res: any = await getAssetEnumsApi();
    const d = res?.data ?? {};
    sortOptions.value = enumOptions(d, 'ACCOUNT_ORDER', SORT_FALLBACK);
    riskOptions.value = enumOptions(
      d,
      'ACCOUNT_RISK_LEVEL',
      RISK_LEVEL_FALLBACK,
    );
    loginOptions.value = enumOptions(d, 'LOGIN_STATUS', LOGIN_STATUS_FALLBACK);
  } catch {
    /* 用兜底 */
  }
}

function refreshAll() {
  void load();
  void loadStats();
}
function afterGroupChange() {
  void load();
  void loadGroups();
}
function clearSelection() {
  tableRef.value?.clearSelection();
  selected.value = [];
}

function need(msg: string) {
  if (selectedIds.value.length === 0) {
    ElMessage.warning(msg);
    return null;
  }
  return selectedIds.value;
}
async function confirm(text: string, title: string) {
  try {
    await ElMessageBox.confirm(text, title, { type: 'warning' });
    return true;
  } catch {
    return false;
  }
}

function add() {
  formDialog.value?.open({
    defaultAppId:
      filter.platform.length === 1 ? filter.platform[0] : importPlatform.value,
    groups: groups.value,
    loginOptions: loginOptions.value,
    mode: 'create',
    platforms: platforms.value,
    riskOptions: riskOptions.value,
  });
}
function edit(row: any) {
  if (row.isLock) {
    ElMessage.warning('账号已锁定，无法编辑');
    return;
  }
  const id = rowId(row);
  if (!id) {
    ElMessage.warning('缺少账号ID，无法编辑');
    return;
  }
  formDialog.value?.open({
    accountId: id,
    groups: groups.value,
    loginOptions: loginOptions.value,
    mode: 'edit',
    platforms: platforms.value,
    riskOptions: riskOptions.value,
  });
}

function pickFile() {
  if (importing.value) return;
  if (!importPlatform.value) {
    ElMessage.warning('请先在导入平台下拉中选择平台');
    return;
  }
  fileInput.value?.click();
}
async function onFile(e: Event) {
  const input = e.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = '';
  if (!file) return;
  importing.value = true;
  try {
    await importAssetAccountApi({ appId: importPlatform.value, file });
    ElMessage.success('导入账号成功');
    refreshAll();
  } finally {
    importing.value = false;
  }
}
async function downloadTemplate() {
  try {
    const res: any = await downloadAssetAccountTemplateApi();
    const blob: Blob = res?.data instanceof Blob ? res.data : res;
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'account_template.xlsx';
    document.body.append(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  } catch {
    ElMessage.error('下载失败');
  }
}

async function batchDelete() {
  const ids = need('请先选择要删除的账号');
  if (
    !ids ||
    !(await confirm(
      `确定要删除选中的 ${ids.length} 个账号吗？`,
      '批量删除确认',
    ))
  )
    return;
  await batchDelAssetAccountApi(ids);
  ElMessage.success(`成功删除 ${ids.length} 个账号`);
  clearSelection();
  refreshAll();
}
async function batchUnbind() {
  if (unbinding.value) return;
  const ids = need('请先选择要解绑的账号');
  if (
    !ids ||
    !(await confirm(
      `确定要对选中的 ${ids.length} 个账号执行批量解绑吗？`,
      '批量解绑确认',
    ))
  )
    return;
  unbinding.value = true;
  try {
    await batchUnbindAssetAccountApi(ids);
    ElMessage.success(`成功解绑 ${ids.length} 个账号`);
    clearSelection();
    refreshAll();
  } finally {
    unbinding.value = false;
  }
}
async function lock(flag: boolean) {
  if (locking.value) return;
  const ids = need('请先选择要操作的账号');
  if (!ids) return;
  const word = flag ? '锁定' : '解锁';
  if (
    !(await confirm(
      `确定要${word}选中的 ${ids.length} 个账号吗？`,
      `批量${word}确认`,
    ))
  )
    return;
  locking.value = true;
  try {
    await lockAssetAccountApi({ accountIds: ids, lock: flag });
    ElMessage.success(`成功${word} ${ids.length} 个账号`);
    void load();
  } finally {
    locking.value = false;
  }
}
function openGroup() {
  const ids = need('请先选择要分组的账号');
  if (ids) groupDialog.value?.open(ids, groups.value);
}
function openBatchEdit() {
  const ids = need('请先选择要编辑的账号');
  if (ids) batchDialog.value?.open(ids, riskOptions.value, loginOptions.value);
}
function gotoAssociation() {
  void router.push({ path: '/platform', query: { m: 3022 } });
}

// 备注行内编辑（双击）
async function startEdit(row: any) {
  const id = rowId(row);
  if (!id) {
    ElMessage.warning('缺少账号ID，无法编辑');
    return;
  }
  editingId.value = id;
  editingValue.value = row.remark || '';
  await nextTick();
  (
    document.querySelector('.ap-remark-input input') as HTMLInputElement | null
  )?.focus();
}
async function confirmEdit() {
  if (!editingId.value || savingRemark.value) return;
  savingRemark.value = true;
  const id = editingId.value;
  try {
    await addAssetAccountRemarkApi({
      accountId: id,
      remark: editingValue.value,
    });
    ElMessage.success('备注更新成功');
    void load();
  } catch {
    ElMessage.error('备注更新失败');
  } finally {
    savingRemark.value = false;
    editingId.value = null;
    editingValue.value = '';
  }
}
function cancelEdit() {
  editingId.value = null;
  editingValue.value = '';
}

const mask = '••••';
onMounted(() => {
  void load();
  void loadStats();
  void loadGroups();
  void loadPlatforms();
  void loadEnums();
});
</script>

<template>
  <div class="ap">
    <el-row :gutter="16" class="ap-stats">
      <el-col
        v-for="s in [
          { label: '账号池', v: stats.total },
          { label: '已使用账号', v: stats.running },
          { label: '待使用账号', v: stats.pending },
          { label: '风控账号', v: stats.risk },
        ]"
        :key="s.label"
        :xs="24"
        :sm="12"
        :md="6"
      >
        <el-card shadow="hover" class="ap-stat">
          <div class="ap-stat-title">{{ s.label }}</div>
          <div class="ap-stat-value">{{ s.v }}</div>
        </el-card>
      </el-col>
    </el-row>

    <el-form :model="filter" inline class="ap-filter" @submit.prevent="search">
      <el-form-item label="平台筛选">
        <el-select
          v-model="filter.platform"
          multiple
          collapse-tags
          collapse-tags-tooltip
          clearable
          filterable
          placeholder="请选择平台"
          style="width: 200px"
        >
          <el-option
            v-for="p in platforms"
            :key="p.id"
            :label="p.applicationName || p.id"
            :value="p.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="账号搜索">
        <el-input
          v-model="filter.accountSearch"
          clearable
          placeholder="请输入账号关键词"
          style="width: 200px"
          @keyup.enter="search"
        />
      </el-form-item>
      <el-form-item label="账号分组">
        <el-select
          v-model="filter.accountGroup"
          multiple
          collapse-tags
          collapse-tags-tooltip
          clearable
          filterable
          placeholder="请选择账号分组"
          style="width: 220px"
        >
          <el-option
            v-for="g in groups"
            :key="g.id"
            :label="g.suiteName"
            :value="g.id"
          >
            <span>{{ g.suiteName }}</span>
            <span class="ap-opt-sub">账号 {{ g.accAmount ?? 0 }}</span>
          </el-option>
        </el-select>
      </el-form-item>
      <el-form-item label="排序条件">
        <el-select
          v-model="filter.sortType"
          clearable
          placeholder="请选择排序"
          style="width: 180px"
        >
          <el-option
            v-for="o in sortOptions"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="search">搜索</el-button>
        <el-button @click="reset">重置</el-button>
      </el-form-item>
    </el-form>

    <div class="ap-actions">
      <el-button type="primary" @click="add">新增</el-button>
      <el-select
        v-model="importPlatform"
        class="ap-import-select"
        placeholder="请选择导入平台"
        clearable
        filterable
      >
        <el-option
          v-for="p in platforms"
          :key="p.id"
          :label="p.applicationName || p.id"
          :value="p.id"
        />
      </el-select>
      <el-button type="primary" :loading="importing" @click="pickFile">
        导入
      </el-button>
      <input
        ref="fileInput"
        type="file"
        accept=".xlsx,.xls,.csv"
        style="display: none"
        @change="onFile"
      />
      <el-button type="primary" @click="downloadTemplate">下载模板</el-button>
      <el-button type="danger" @click="batchDelete">批量删除</el-button>
      <el-button type="danger" :loading="unbinding" @click="batchUnbind">
        批量解绑
      </el-button>
      <el-button type="warning" :loading="locking" @click="lock(true)">
        锁定
      </el-button>
      <el-button type="success" :loading="locking" @click="lock(false)">
        解锁
      </el-button>
      <el-button type="primary" @click="openGroup">账号分组</el-button>
      <el-button type="primary" @click="openBatchEdit">批量编辑</el-button>
      <el-button type="primary" @click="gotoAssociation">关联配置</el-button>
    </div>

    <el-table
      ref="tableRef"
      v-loading="loading"
      :data="rows"
      row-key="accountId"
      border
      stripe
      :row-class-name="({ row }: any) => (row.isLock ? 'ap-row-locked' : '')"
      @selection-change="(v: any[]) => (selected = v)"
    >
      <el-table-column
        type="selection"
        width="50"
        align="center"
        reserve-selection
      />
      <el-table-column
        label="所属平台"
        prop="platform"
        min-width="110"
        show-overflow-tooltip
      />
      <el-table-column label="录入时间" prop="inputTime" min-width="160" />
      <el-table-column label="风险提示" min-width="100">
        <template #default="{ row }">
          <span
            v-if="riskText(row)"
            :style="{ color: riskColor(row) }"
            :title="riskText(row)"
            >{{ riskText(row) }}</span
          >
          <span v-else class="ap-muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="使用状态" min-width="100">
        <template #default="{ row }">
          <span v-if="usageText(row)">{{ usageText(row) }}</span>
          <span v-else class="ap-muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="登录状态" min-width="110">
        <template #default="{ row }">
          {{ row.loginStatusName ?? row.loginStatus ?? '' }}
        </template>
      </el-table-column>
      <el-table-column label="用户账号" min-width="130" show-overflow-tooltip>
        <template #default="{ row }">{{ row.account || '—' }}</template>
      </el-table-column>
      <el-table-column label="账号ID" min-width="170">
        <template #default="{ row }">
          <span v-if="rowId(row) && rowId(row) !== '0'" class="ap-id">
            <span class="ap-ellipsis" :title="rowId(row)">{{
              rowId(row)
            }}</span>
            <span
              class="ap-copy"
              title="复制账号ID"
              @click.stop="copyText(rowId(row))"
              >⧉</span
            >
          </span>
          <span v-else class="ap-muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="用户昵称" min-width="120" show-overflow-tooltip>
        <template #default="{ row }">{{ row.nickName || '—' }}</template>
      </el-table-column>
      <el-table-column label="账号密码" min-width="110">
        <template #default="{ row }">
          <el-tooltip
            v-if="row.accountPassword"
            content="单击复制"
            placement="top"
          >
            <span class="ap-dots" @click.stop="copyText(row.accountPassword)">{{
              mask
            }}</span>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column label="验证邮箱" min-width="150" show-overflow-tooltip>
        <template #default="{ row }">{{ row.email || '—' }}</template>
      </el-table-column>
      <el-table-column label="邮箱密码" min-width="100">
        <template #default="{ row }">
          <el-tooltip
            v-if="row.emailPassword"
            content="单击复制"
            placement="top"
          >
            <span class="ap-dots" @click.stop="copyText(row.emailPassword)">{{
              mask
            }}</span>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column label="二次验证" min-width="110">
        <template #default="{ row }">
          <el-tooltip v-if="row.twiceCheck" content="单击复制" placement="top">
            <span class="ap-dots" @click.stop="copyText(row.twiceCheck)">{{
              mask
            }}</span>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column label="备注（双击编辑）" min-width="150">
        <template #default="{ row }">
          <el-input
            v-if="editingId && editingId === rowId(row)"
            v-model="editingValue"
            class="ap-remark-input"
            size="small"
            maxlength="50"
            placeholder="请输入备注"
            @blur="confirmEdit"
            @keydown.enter="confirmEdit"
            @keydown.esc="cancelEdit"
          />
          <span
            v-else
            class="ap-remark"
            :title="row.remark"
            @dblclick.stop.prevent="startEdit(row)"
            >{{ row.remark || ' ' }}</span
          >
        </template>
      </el-table-column>
      <el-table-column label="账号分组" min-width="120" show-overflow-tooltip>
        <template #default="{ row }">
          {{
            Array.isArray(row.suiteName)
              ? row.suiteName.join('、')
              : row.suiteName
          }}
        </template>
      </el-table-column>
      <el-table-column
        label="关联设备"
        prop="deviceIp"
        min-width="140"
        show-overflow-tooltip
      />
      <el-table-column
        label="关联代理"
        prop="proxy"
        min-width="120"
        show-overflow-tooltip
      />
      <el-table-column label="操作" width="90" fixed="right" align="center">
        <template #default="{ row }">
          <span
            v-if="row.isLock"
            class="ap-disabled"
            title="账号已锁定，无法编辑"
            >编辑</span
          >
          <el-link
            v-else
            type="primary"
            underline="never"
            @click.stop="edit(row)"
          >
            编辑
          </el-link>
        </template>
      </el-table-column>
    </el-table>

    <div class="ap-pager">
      <span class="ap-selected">已选 {{ selectedIds.length }} 项</span>
      <el-pagination
        v-model:current-page="pager.current"
        v-model:page-size="pager.size"
        :total="pager.total"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        background
        @current-change="load"
        @size-change="search"
      />
    </div>

    <AccountFormDialog ref="formDialog" @success="refreshAll" />
    <GroupDialog ref="groupDialog" @success="afterGroupChange" />
    <BatchEditDialog
      ref="batchDialog"
      @success="
        () => {
          clearSelection();
          refreshAll();
        }
      "
    />
  </div>
</template>

<style scoped>
.ap-stats {
  margin-bottom: 12px;
}
.ap-stat-title {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.ap-stat-value {
  font-size: 26px;
  font-weight: 600;
  margin-top: 4px;
}
.ap-opt-sub {
  float: right;
  color: var(--el-text-color-placeholder);
  font-size: 12px;
  margin-left: 16px;
}
.ap-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
  align-items: center;
}
.ap-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
.ap-import-select {
  width: 180px;
}
.ap-pager {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: 16px;
  margin-top: 12px;
}
.ap-selected {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.ap-muted {
  color: var(--el-text-color-placeholder);
}
.ap-dots {
  cursor: pointer;
  user-select: none;
  letter-spacing: 2px;
  color: var(--el-color-primary);
}
.ap-id {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}
.ap-ellipsis {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ap-copy {
  color: var(--el-color-primary);
  cursor: pointer;
  font-size: 12px;
  flex-shrink: 0;
}
.ap-remark {
  display: block;
  min-height: 22px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
  border-radius: 4px;
  padding: 2px 4px;
}
.ap-remark:hover {
  background: var(--el-fill-color-light);
}
.ap-disabled {
  color: var(--el-text-color-disabled);
  cursor: not-allowed;
  user-select: none;
}
:deep(.ap-row-locked) {
  color: var(--el-text-color-disabled);
}
</style>
