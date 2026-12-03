<script lang="ts" setup>
/**
 * 分组成员抽屉：设备详情 / 账号详情 / 代理详情共用。
 * 左上筛选，表格里勾选 = 属于本分组；点「确定」按勾选结果整体更新分组成员。
 */
import { computed, nextTick, ref, watch } from 'vue';

import { ElMessage } from 'element-plus';

import {
  getPlatformGroupAccountPageApi,
  getPlatformGroupDevicePageApi,
  getPlatformGroupProxyPageApi,
  updatePlatformAccountSuiteApi,
  updatePlatformProxySuiteApi,
  updatePlatformSuiteApi,
} from '#/api/core/platform-system';
import { useDictStore } from '#/store';

export type GroupMemberKind = 'account' | 'device' | 'proxy';

const props = defineProps<{
  /** 分组详情：id、suiteName、suiteDesc、suiteOrgs（设备）、suiteAccOrgs（账号） */
  detail: null | Record<string, any>;
  kind: GroupMemberKind;
  visible: boolean;
}>();
const emit = defineEmits<{
  success: [];
  'update:visible': [value: boolean];
}>();

const dict = useDictStore();
const open = computed({
  get: () => props.visible,
  set: (v: boolean) => emit('update:visible', v),
});

interface ColumnDef {
  formatter?: (row: any) => string;
  label: string;
  minWidth?: number;
  prop?: string;
}

const loginStatusLabel = (code: string) => {
  const list = (dict.dictInfo as any)?.LOGIN_STATUS?.children;
  const hit = Array.isArray(list)
    ? list.find((x: any) => x.name === code)
    : null;
  return hit?.content || code || '';
};

const KINDS: Record<
  GroupMemberKind,
  {
    columns: ColumnDef[];
    onlyText: string;
    rowKey: (row: any) => string;
    title: string;
  }
> = {
  account: {
    columns: [
      { label: '账号ID', minWidth: 120, prop: 'id' },
      { label: '应用类型', minWidth: 100, prop: 'appName' },
      { label: '用户账号', minWidth: 140, prop: 'appAccount' },
      {
        formatter: (r) => loginStatusLabel(r.loginStatus),
        label: '账号状态',
        minWidth: 110,
      },
      { label: '设备编号', minWidth: 100, prop: 'deviceIdx' },
      { label: '设备IP', minWidth: 110, prop: 'deviceIp' },
      { label: '设备别名', minWidth: 110, prop: 'deviceAliases' },
    ],
    onlyText: '只显示勾选账号',
    rowKey: (r) => String(r?.id ?? ''),
    title: '账号详情',
  },
  device: {
    columns: [
      { label: '序号', minWidth: 100, prop: 'deviceIdx' },
      { label: '设备IP', minWidth: 120, prop: 'deviceIp' },
      { label: '设备别名', minWidth: 120, prop: 'deviceAliases' },
      { label: '状态', minWidth: 100, prop: 'deviceStatusName' },
      { label: '设备品牌/型号', minWidth: 120, prop: 'deviceCategoryName' },
    ],
    onlyText: '只显示勾选设备',
    rowKey: (r) => String(r?.deviceId ?? ''),
    title: '设备详情',
  },
  proxy: {
    columns: [
      { label: '设备IP', minWidth: 140, prop: 'ip' },
      { label: '所属地区', minWidth: 120, prop: 'area' },
      { label: '协议', minWidth: 100, prop: 'agreementName' },
      { label: '端口', minWidth: 100, prop: 'proxyLinkPort' },
      { label: '用户名', minWidth: 120, prop: 'username' },
      { label: '链接', minWidth: 180, prop: 'networkLink' },
      { label: '到期时间', minWidth: 160, prop: 'expirationTime' },
      { label: '状态', minWidth: 120, prop: 'networkStatusName' },
      { label: '备注', minWidth: 140, prop: 'remark' },
    ],
    onlyText: '只显示勾选代理',
    rowKey: (r) => String(r?.id ?? ''),
    title: '代理详情',
  },
};
const cfg = computed(() => KINDS[props.kind]);

const members = ref<Map<string, any>>(new Map());
const order = ref<string[]>([]);
const rows = ref<any[]>([]);
const total = ref(0);
const page = ref(1);
const size = ref(20);
const loading = ref(false);
const saving = ref(false);
const onlySelected = ref(false);
const table = ref<any>();

// 筛选
const mode = ref<'device' | 'status'>('device');
const accountMode = ref<'account' | 'userAccount'>('account');
const keyword = ref('');
const statusValue = ref('');
const statusOptions = computed<Array<{ label: string; value: string }>>(() => {
  const list = (dict.dictInfo as any)?.MOBILE_STATUS?.children;
  return Array.isArray(list)
    ? list.map((x: any) => ({ label: x.content, value: x.name }))
    : [];
});
const placeholder = computed(() => {
  if (props.kind === 'device') return '请输入IP/备注';
  if (props.kind === 'proxy') return '请输入代理IP/链接/用户名';
  return accountMode.value === 'account' ? '请输入账号ID' : '请输入用户账号';
});

const keyOf = (row: any) => cfg.value.rowKey(row);
const isLocked = (row: any) => row?.isLock === true;

function addMember(row: any) {
  const k = keyOf(row);
  if (!k) return;
  members.value.set(k, row);
  if (!order.value.includes(k)) order.value.push(k);
}
function removeMember(row: any) {
  const k = keyOf(row);
  members.value.delete(k);
  order.value = order.value.filter((x) => x !== k);
}

function filterMembersLocally() {
  const kw = keyword.value.trim();
  const list = order.value.map((k) => members.value.get(k)).filter(Boolean);
  if (props.kind === 'device' && mode.value === 'status' && statusValue.value) {
    return list.filter((r) => r.deviceStatus === statusValue.value);
  }
  if (!kw) return list;
  const hit = (...vals: any[]) =>
    vals.some((v) => String(v ?? '').includes(kw));
  if (props.kind === 'device')
    return list.filter((r) =>
      hit(r.deviceIdx, r.deviceIp, r.deviceAliases, r.remark),
    );
  if (props.kind === 'proxy')
    return list.filter((r) => hit(r.ip, r.networkLink, r.username, r.id));
  return list.filter((r) =>
    accountMode.value === 'account' ? hit(r.id) : hit(r.appAccount),
  );
}

async function syncChecks() {
  await nextTick();
  const t = table.value;
  if (!t) return;
  t.clearSelection();
  for (const row of rows.value) {
    if (members.value.has(keyOf(row))) t.toggleRowSelection(row, true, true);
  }
}

async function load() {
  if (onlySelected.value) {
    rows.value = filterMembersLocally();
    total.value = rows.value.length;
    await syncChecks();
    return;
  }
  loading.value = true;
  try {
    let r: any;
    if (props.kind === 'device') {
      const q: Record<string, any> = { current: page.value, size: size.value };
      if (mode.value === 'status') {
        if (statusValue.value) q.deviceStatuses = statusValue.value;
      } else if (keyword.value.trim()) {
        q.search = keyword.value.trim();
      }
      r = await getPlatformGroupDevicePageApi(q);
    } else if (props.kind === 'account') {
      const q: Record<string, any> = { current: page.value, size: size.value };
      const kw = keyword.value.trim();
      if (kw) q[accountMode.value === 'account' ? 'id' : 'appAccount'] = kw;
      r = await getPlatformGroupAccountPageApi(q);
    } else {
      const q: Record<string, any> = { current: page.value, size: size.value };
      if (keyword.value.trim()) q.proxy = keyword.value.trim();
      r = await getPlatformGroupProxyPageApi(q);
    }
    const data = r?.data ?? {};
    rows.value = Array.isArray(data.records) ? data.records : [];
    total.value = Number(data.total ?? 0);
    // 已是成员的行，用最新数据刷新一遍展示字段
    for (const row of rows.value) {
      const k = keyOf(row);
      if (members.value.has(k))
        members.value.set(k, { ...members.value.get(k), ...row });
    }
  } catch {
    rows.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
  await syncChecks();
}

async function init() {
  members.value = new Map();
  order.value = [];
  onlySelected.value = false;
  keyword.value = '';
  statusValue.value = '';
  mode.value = 'device';
  accountMode.value = 'account';
  page.value = 1;
  const d = props.detail || {};
  if (props.kind === 'device') {
    for (const o of d.suiteOrgs || []) addMember(o);
  } else if (props.kind === 'account') {
    for (const o of d.suiteAccOrgs || []) addMember(o);
  } else if (d.id !== undefined && d.id !== null) {
    try {
      const r: any = await getPlatformGroupProxyPageApi({
        current: 1,
        size: 10_000,
        suiteIds: [String(d.id)],
      });
      for (const o of r?.data?.records || []) addMember(o);
    } catch {
      // 请求失败已在拦截器里提示
    }
  }
  await load();
}

watch(
  () => props.visible,
  (v) => {
    if (v) void init();
  },
);

function onSelect(selection: any[], row: any) {
  if (isLocked(row)) return;
  if (selection.some((x) => keyOf(x) === keyOf(row))) addMember(row);
  else removeMember(row);
}
function onSelectAll(selection: any[]) {
  if (selection.length > 0) {
    for (const r of rows.value) if (!isLocked(r)) addMember(r);
  } else {
    for (const r of rows.value) if (!isLocked(r)) removeMember(r);
  }
}

function search() {
  page.value = 1;
  void load();
}
function toggleOnly(v: boolean | number | string) {
  onlySelected.value = !!v;
  page.value = 1;
  void load();
}
function onModeChange() {
  keyword.value = '';
  statusValue.value = '';
}

function toMobile(r: any) {
  return {
    deviceAliases: r.deviceAliases,
    deviceCategory: r.deviceCategory,
    deviceId: r.deviceId,
    deviceIdx: r.deviceIdx,
    deviceIp: r.deviceIp,
    deviceStatus: r.deviceStatus,
  };
}

async function save() {
  const d = props.detail;
  const suiteId = d?.id ?? d?.suiteId;
  if (suiteId === undefined || suiteId === null || suiteId === '') {
    ElMessage.warning('缺少分组标识，无法保存，请关闭后重试');
    return;
  }
  const ids = order.value.filter((k) => members.value.has(k));
  const base = {
    suiteDesc: d?.suiteDesc,
    suiteId: String(suiteId),
    suiteName: d?.suiteName,
  };
  saving.value = true;
  try {
    if (props.kind === 'device') {
      await updatePlatformSuiteApi({
        ...base,
        mobiles: ids.map((k) => toMobile(members.value.get(k))),
      });
    } else if (props.kind === 'account') {
      await updatePlatformAccountSuiteApi({ ...base, accountIds: ids });
    } else {
      await updatePlatformProxySuiteApi({ ...base, proxyIds: ids });
    }
    ElMessage.success('操作成功');
    open.value = false;
    emit('success');
  } catch {
    // 业务错误已由请求拦截器提示
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <el-drawer v-model="open" destroy-on-close size="70%" :title="cfg.title">
    <div class="gm">
      <el-form
        v-if="kind === 'account'"
        label-position="left"
        label-width="96px"
      >
        <el-form-item label="分组名称">
          <el-input disabled :model-value="detail?.suiteName ?? ''" />
        </el-form-item>
        <el-form-item label="分组描述">
          <el-input
            disabled
            type="textarea"
            :autosize="{ minRows: 2, maxRows: 4 }"
            :model-value="detail?.suiteDesc ?? ''"
          />
        </el-form-item>
      </el-form>

      <div class="gm-bar">
        <el-select
          v-if="kind === 'device'"
          v-model="mode"
          class="gm-mode"
          @change="onModeChange"
        >
          <el-option label="设备" value="device" />
          <el-option label="状态" value="status" />
        </el-select>
        <el-select
          v-else-if="kind === 'account'"
          v-model="accountMode"
          class="gm-mode"
          @change="onModeChange"
        >
          <el-option label="账号" value="account" />
          <el-option label="用户账号" value="userAccount" />
        </el-select>
        <el-select
          v-if="kind === 'device' && mode === 'status'"
          v-model="statusValue"
          clearable
          class="gm-input"
          placeholder="请选择状态"
        >
          <el-option
            v-for="o in statusOptions"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
        <el-input
          v-else
          v-model="keyword"
          clearable
          class="gm-input"
          :placeholder="placeholder"
          @keyup.enter="search"
        />
        <el-button type="primary" @click="search">查询</el-button>
        <el-checkbox
          :model-value="onlySelected"
          @update:model-value="toggleOnly"
        >
          {{ cfg.onlyText }}
        </el-checkbox>
      </div>

      <div class="gm-table">
        <el-table
          ref="table"
          v-loading="loading"
          border
          :data="rows"
          height="100%"
          :row-key="keyOf"
          @select="onSelect"
          @select-all="onSelectAll"
        >
          <el-table-column
            align="center"
            type="selection"
            width="48"
            :selectable="(r: any) => !isLocked(r)"
          />
          <el-table-column
            v-for="c in cfg.columns"
            :key="c.label"
            align="center"
            :label="c.label"
            :min-width="c.minWidth || 100"
            :prop="c.prop"
            show-overflow-tooltip
          >
            <template v-if="c.formatter" #default="{ row }">
              {{ c.formatter(row) }}
            </template>
          </el-table-column>
        </el-table>
      </div>
      <div v-if="!onlySelected" class="gm-pager">
        <el-pagination
          background
          layout="total, sizes, prev, pager, next"
          :current-page="page"
          :page-size="size"
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          @current-change="
            (p: number) => {
              page = p;
              load();
            }
          "
          @size-change="
            (s: number) => {
              size = s;
              page = 1;
              load();
            }
          "
        />
      </div>
    </div>
    <template #footer>
      <el-button @click="open = false">取消</el-button>
      <el-button :loading="saving" type="primary" @click="save">确定</el-button>
    </template>
  </el-drawer>
</template>

<style scoped>
.gm {
  display: flex;
  flex-direction: column;
  gap: 12px;
  height: 100%;
}
.gm-bar {
  display: flex;
  gap: 8px;
  align-items: center;
}
.gm-mode {
  width: 110px;
}
.gm-input {
  width: 280px;
}
.gm-table {
  flex: 1;
  min-height: 300px;
}
.gm-pager {
  display: flex;
  justify-content: flex-end;
}
</style>
