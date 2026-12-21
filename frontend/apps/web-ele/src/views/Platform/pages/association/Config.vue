<script lang="ts" setup>
/**
 * 关联配置（platform 关联中心）：账号看板 / 代理看板 / 设备看板，选中后自动关联或拖拽关联，
 * 正式启用时才落库；另有批量解绑、容器重置、反向查询、用户分配。
 */
import { nextTick, onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  allocateAssetUserApi,
  batchUnbindAssetApi,
  checkAssetAccountDeviceApi,
  enableAssetApi,
  getAssetEnumsApi,
  getAssetGroupApi,
  getAssetSummaryApi,
  getAssetUserPageApi,
  resetAssetContainerApi,
  reverseQueryAssetApi,
  saveAutoAssociateLogApi,
} from '#/api/core/platform-asset';

import AccountBoard from './components/AccountBoard.vue';
import AutoAssociateLogDialog from './components/AutoAssociateLogDialog.vue';
import AutoAssociateProgressDialog from './components/AutoAssociateProgressDialog.vue';
import { bizCode, bizMsg, enumOptions } from './components/common';
import DeviceBoard from './components/DeviceBoard.vue';
import ProxyBoard from './components/ProxyBoard.vue';
import StatsOverview from './components/StatsOverview.vue';
import { useAutoAssociateReporter } from './composables/useAutoAssociateReporter';

import './components/assoc.css';

defineOptions({ name: 'PlatformAssociationConfig' });

const router = useRouter();
const POOL_MENU: Record<string, number> = {
  accountPool: 3023,
  containerPool: 3025,
  proxyPool: 3024,
};
function jump(key: string) {
  const m = POOL_MENU[key];
  if (m) void router.replace({ path: '/platform', query: { m } });
}

const accountRef = ref<any>(null);
const proxyRef = ref<any>(null);
const deviceRef = ref<any>(null);
const autoAssociateReporter = useAutoAssociateReporter();
const autoAssociateLogVisible = ref(false);

const stats = ref([
  { current: 0, key: 'containerPool', total: 0 },
  { current: 0, key: 'accountPool', total: 0 },
  { current: 0, key: 'proxyPool', total: 0 },
  { current: 0, key: 'userCount', total: 0 },
]);
const groups = ref<any[]>([]);
const sortOptions = ref<Array<{ label: string; value: string }>>([]);
const counts = reactive({ account: 0, device: 0, proxy: 0 });

const num = (v: any) => (Number.isFinite(Number(v ?? 0)) ? Number(v ?? 0) : 0);
const uniq = (a: any[]) => [
  ...new Set(a.map((x) => String(x ?? '').trim()).filter(Boolean)),
];

async function loadSummary() {
  try {
    const r: any = await getAssetSummaryApi();
    const d = r?.data ?? {};
    stats.value = [
      {
        current: num(d.deviceUsedNum),
        key: 'containerPool',
        total: num(d.deviceTotalNum),
      },
      {
        current: num(d.accountUsedNum),
        key: 'accountPool',
        total: num(d.accountTotalNum),
      },
      {
        current: num(d.proxyUsedNum),
        key: 'proxyPool',
        total: num(d.proxyTotalNum),
      },
      {
        current: num(d.userUsedNum),
        key: 'userCount',
        total: num(d.userTotalNum),
      },
    ];
  } catch {
    /* 拦截器已提示 */
  }
}
async function loadGroups() {
  try {
    const r: any = await getAssetGroupApi();
    groups.value = (Array.isArray(r?.data) ? r.data : []).filter(
      (x: any) => x?.id,
    );
  } catch {
    /* ignore */
  }
}
async function loadSortOptions() {
  try {
    const r = await getAssetEnumsApi();
    sortOptions.value = enumOptions(r, 'ACCOUNT_ORDER');
  } catch {
    sortOptions.value = [];
  }
}

function impactSummary() {
  const t: string[] = [];
  if (counts.account > 0) t.push(`${counts.account} 个账号`);
  if (counts.proxy > 0) t.push(`${counts.proxy} 个代理`);
  if (counts.device > 0) t.push(`${counts.device} 台设备`);
  return t.length > 0 ? t.join('、') : '未选择任何数据';
}
const scopeText: Record<string, string> = {
  accountBoard: '账号看板全部数据',
  all: '账号、代理、设备看板的全部数据',
  deviceBoard: '设备看板全部数据',
  proxyBoard: '代理看板全部数据',
};
async function confirmImpact(title: string, summary?: string) {
  if (!summary && counts.account + counts.proxy + counts.device === 0) {
    ElMessage.warning('未选择任何数据');
    return false;
  }
  try {
    await ElMessageBox.confirm(
      `将影响：${summary ?? impactSummary()}，确认操作吗？`,
      title,
      {
        cancelButtonText: '取消',
        closeOnClickModal: false,
        confirmButtonText: '确认执行',
        type: 'warning',
      },
    );
    return true;
  } catch {
    return false;
  }
}

async function refreshAll() {
  await Promise.all([
    deviceRef.value?.refreshDeviceList?.(),
    proxyRef.value?.refreshProxyList?.(),
    accountRef.value?.refreshAccountList?.(),
    loadSummary(),
  ]);
}

/** 弹窗确认：有风险/冲突提示时让用户确认继续（code=500511） */
async function confirmAccountDeviceCheckWarning(msg?: string) {
  try {
    const contentText = (
      msg || '当前绑定存在风险或冲突提示，是否仍要继续关联？'
    ).replaceAll('\n', '<br/>');
    await ElMessageBox.confirm(contentText, '关联校验提示', {
      cancelButtonText: '取消',
      center: true,
      confirmButtonText: '确定',
      dangerouslyUseHTMLString: true,
      type: 'warning',
    });
    return true;
  } catch {
    return false;
  }
}

/** 拖拽账号/代理到设备前、自动关联落地前、正式启用前：校验账号-设备/代理-设备约束 */
async function checkDrop(items: any[]): Promise<{ message?: string; ok: boolean }> {
  try {
    await checkAssetAccountDeviceApi(items);
    return { ok: true };
  } catch (error: any) {
    const code = bizCode(error);
    const msg = bizMsg(error) || '绑定前校验失败';
    if (code !== 500_511) return { message: msg, ok: false };
    return {
      message: msg,
      ok: await confirmAccountDeviceCheckWarning(msg),
    };
  }
}

/** 记录提交失败只留痕，不打断用户操作 */
async function persistAutoAssociateRecord() {
  const record = autoAssociateReporter.toRecord();
  if (!record) return;
  try {
    await saveAutoAssociateLogApi(record);
  } catch (error) {
    console.error('[association] 自动关联执行记录提交失败:', error);
  }
}

async function autoAssociate() {
  const accounts = accountRef.value?.getSelectedAccounts?.() || [];
  const proxies = proxyRef.value?.getSelectedProxies?.() || [];
  const ids = deviceRef.value?.getSelectedDeviceIds?.() || [];
  if (ids.length === 0 || (accounts.length === 0 && proxies.length === 0)) {
    ElMessage.warning('请先在账号看板、代理看板、设备看板中分别选择数据');
    return;
  }
  if (await confirmImpact('自动关联')) {
    await deviceRef.value?.autoAssociateWithSelections?.(accounts, proxies);
    await persistAutoAssociateRecord();
  }
}

function logTimeText() {
  const d = new Date();
  const pad = (value: number, width = 2) =>
    String(value).padStart(width, '0');
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(
    d.getSeconds(),
  )}.${String(d.getMilliseconds()).padStart(3, '0')}`;
}

function createRecordBatchId(prefix: string) {
  const now = new Date();
  const pad = (value: number, width = 2) =>
    String(value).padStart(width, '0');
  const stamp = `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(
    now.getDate(),
  )}${pad(now.getHours())}${pad(now.getMinutes())}${pad(
    now.getSeconds(),
  )}${pad(now.getMilliseconds(), 3)}`;
  return `${prefix}${stamp}${Math.random().toString(36).slice(2, 8).toUpperCase()}`;
}

async function persistOfficialEnableRecord(params: {
  deviceEnables: any[];
  failReason?: string;
  failStage?: string;
  logs: Array<{ level: string; text: string; time: string }>;
  startedAt: number;
  status: 'FAILED' | 'SUCCESS';
}) {
  const accountIds = new Set<string>();
  const proxyIds = new Set<string>();
  params.deviceEnables.forEach((item) => {
    (item.accountIds || []).forEach((id: string) => accountIds.add(id));
    if (item.proxyId) proxyIds.add(item.proxyId);
  });
  try {
    await saveAutoAssociateLogApi({
      accountCount: accountIds.size,
      action: 'OFFICIAL_ENABLE',
      batchId: createRecordBatchId('OE'),
      bindCount: params.status === 'SUCCESS' ? params.deviceEnables.length : 0,
      costMs: Date.now() - params.startedAt,
      details: params.deviceEnables.map((item) => ({
        accountIds: item.accountIds || [],
        accountNames: [],
        deviceId: item.deviceId,
        deviceIp: item.deviceIp,
        proxyId: item.proxyId,
        status: params.status === 'SUCCESS' ? 'SUCCESS' : 'FAILED',
      })),
      deviceCount: params.deviceEnables.length,
      failReason: params.failReason,
      failStage: params.failStage,
      logs: params.logs,
      proxyCount: proxyIds.size,
      status: params.status,
    });
  } catch (error) {
    console.error('[association] 正式启用执行记录提交失败:', error);
  }
}

/** 正式启用：先做前置校验（账号-设备、代理-设备约束），通过后才落库并记录全过程 */
async function officialEnable() {
  const items = deviceRef.value?.getSelectedDeviceEnables?.() || [];
  if (items.length === 0) {
    ElMessage.warning('请先在设备看板中选择需要正式启用的数据');
    return;
  }
  if (!(await confirmImpact('正式启用'))) return;

  const startedAt = Date.now();
  const logs: Array<{ level: string; text: string; time: string }> = [];
  const pushLog = (level: string, text: string) =>
    logs.push({ level, text, time: logTimeText() });

  pushLog('info', '正在校验账号/代理与设备的绑定约束');
  const check = await checkDrop(items);
  if (!check.ok) {
    pushLog('error', check.message || '前置校验未通过');
    await persistOfficialEnableRecord({
      deviceEnables: items,
      failReason: check.message,
      failStage: 'check',
      logs,
      startedAt,
      status: 'FAILED',
    });
    return;
  }
  pushLog('success', '前置校验通过，开始写入');

  try {
    pushLog('info', `正在写入 ${items.length} 台设备的绑定并启用代理`);
    const r: any = await enableAssetApi(items);
    pushLog('success', '正式启用成功');
    ElMessage.success(r?.msg || '正式启用成功');
    await persistOfficialEnableRecord({
      deviceEnables: items,
      logs,
      startedAt,
      status: 'SUCCESS',
    });
    await refreshAll();
    if (items.length > 0) {
      await proxyRef.value?.refreshProxyList?.();
    }
  } catch (error: any) {
    const reason = error?.message || '正式启用失败';
    pushLog('error', reason);
    await persistOfficialEnableRecord({
      deviceEnables: items,
      failReason: reason,
      failStage: 'apply',
      logs,
      startedAt,
      status: 'FAILED',
    });
  }
}

// 批量解绑
const unbindVisible = ref(false);
const unbindIds = ref<string[]>([]);
const unbindType = ref('ACCOUNT');
const unbindDel = ref(false);
const unbindBusy = ref(false);
async function openBatchUnbind() {
  const ids = uniq(deviceRef.value?.getSelectedDeviceIds?.() || []);
  if (ids.length === 0) {
    ElMessage.warning('请先在设备看板中选择设备');
    return;
  }
  if (!(await confirmImpact('批量解绑'))) return;
  unbindIds.value = ids;
  unbindType.value = 'ACCOUNT';
  unbindDel.value = false;
  unbindVisible.value = true;
}
async function doBatchUnbind() {
  if (unbindBusy.value || unbindIds.value.length === 0) return;
  unbindBusy.value = true;
  try {
    const r: any = await batchUnbindAssetApi({
      deviceIds: unbindIds.value,
      isDel: unbindDel.value,
      type: unbindType.value,
    });
    ElMessage.success(r?.msg || '批量解绑已成功');
    unbindVisible.value = false;
    deviceRef.value?.clearSelectedDevices?.();
    await refreshAll();
  } catch {
    /* 拦截器已提示 */
  } finally {
    unbindBusy.value = false;
  }
}

// 容器重置
async function containerReset() {
  const ids = uniq(deviceRef.value?.getSelectedDeviceIds?.() || []);
  if (ids.length === 0) {
    ElMessage.warning('请先在设备看板中选择需要重置的设备');
    return;
  }
  try {
    await ElMessageBox.confirm(
      `将影响：${impactSummary()}，确认操作吗？`,
      '容器重置',
      {
        beforeClose: async (action, inst, done) => {
          if (action !== 'confirm') return done();
          inst.confirmButtonLoading = true;
          try {
            await resetAssetContainerApi(ids);
            ElMessage.success('容器重置需要一段时间，请稍后再查看！');
            await refreshAll();
            done();
          } catch {
            done();
          } finally {
            inst.confirmButtonLoading = false;
          }
        },
        cancelButtonText: '取消',
        closeOnClickModal: false,
        confirmButtonText: '确定',
        type: 'warning',
      },
    );
  } catch {
    /* 取消 */
  }
}

// 反向查询
async function reverseQuery() {
  const a = uniq(
    (accountRef.value?.getSelectedAccounts?.() || []).map(
      (x: any) => x?.accountId,
    ),
  );
  const p = uniq(
    (proxyRef.value?.getSelectedProxies?.() || []).map((x: any) => x?.proxyId),
  );
  const d = uniq(deviceRef.value?.getSelectedDeviceIds?.() || []);
  const kinds = [a, p, d].filter((x) => x.length > 0).length;
  if (kinds === 0)
    return void ElMessage.warning(
      '请先选择账号、代理、设备中的一种后再执行反向查询',
    );
  if (kinds > 1)
    return void ElMessage.warning('反向查询时账号、代理、设备只能选择一种');
  if (!(await confirmImpact('反向查询'))) return;
  let which = 'device';
  if (a.length > 0) which = 'account';
  else if (p.length > 0) which = 'proxy';
  const body: Record<string, string[]> = {};
  if (which === 'account') body.accountIds = a;
  else if (which === 'proxy') body.proxyIds = p;
  else body.deviceIds = d;
  try {
    const r: any = await reverseQueryAssetApi(body);
    const data = r?.data ?? {};
    if (which !== 'account')
      accountRef.value?.applyReverseQueryAccounts?.(data.accountInfos);
    if (which !== 'proxy')
      proxyRef.value?.applyReverseQueryProxies?.(data.proxyInfos);
    if (which !== 'device')
      deviceRef.value?.applyReverseQueryDevices?.(data.deviceInfos);
    if (r?.msg) ElMessage.success(r.msg);
  } catch {
    /* 拦截器已提示 */
  }
}

// 用户分配
const allocVisible = ref(false);
const allocBusy = ref(false);
const userLoading = ref(false);
const userRows = ref<any[]>([]);
const userPager = reactive({ current: 1, size: 10, total: 0 });
const userKeyword = ref('');
const pickedUsers = ref<any[]>([]);
const userTable = ref<any>(null);
const uid = (u: any) => String(u?.userId ?? u?.id ?? '').trim();

async function loadUsers() {
  userLoading.value = true;
  try {
    const r: any = await getAssetUserPageApi({
      current: userPager.current,
      keyword: userKeyword.value,
      size: userPager.size,
    });
    const d = r?.data ?? {};
    userRows.value = Array.isArray(d.records) ? d.records : [];
    userPager.total = Number(d.total ?? 0);
    await nextTick();
    const have = new Set(pickedUsers.value.map((u) => uid(u)));
    for (const u of userRows.value)
      if (have.has(uid(u))) userTable.value?.toggleRowSelection?.(u, true);
  } catch {
    ElMessage.error('获取用户列表失败');
  } finally {
    userLoading.value = false;
  }
}
async function openAllocate() {
  const a = uniq(
    (accountRef.value?.getSelectedAccounts?.() || []).map(
      (x: any) => x?.accountId || x?.id,
    ),
  );
  const p = uniq(
    (proxyRef.value?.getSelectedProxies?.() || []).map(
      (x: any) => x?.proxyId || x?.id,
    ),
  );
  const d = uniq(deviceRef.value?.getSelectedDeviceIds?.() || []);
  if (a.length === 0 && p.length === 0 && d.length === 0)
    return void ElMessage.warning('请先选择账号、代理或设备');
  if (!(await confirmImpact('用户分配'))) return;
  pickedUsers.value = [];
  userKeyword.value = '';
  userPager.current = 1;
  userPager.total = 0;
  allocVisible.value = true;
  await loadUsers();
}
function onUserSelect(rows: any[]) {
  const cur = new Set(userRows.value.map((u) => uid(u)));
  const keep = pickedUsers.value.filter((u) => !cur.has(uid(u)));
  pickedUsers.value = [...keep, ...rows];
}
async function doAllocate() {
  const a = uniq(
    (accountRef.value?.getSelectedAccounts?.() || []).map(
      (x: any) => x?.accountId || x?.id,
    ),
  );
  const p = uniq(
    (proxyRef.value?.getSelectedProxies?.() || []).map(
      (x: any) => x?.proxyId || x?.id,
    ),
  );
  const d = uniq(deviceRef.value?.getSelectedDeviceIds?.() || []);
  const users = uniq(pickedUsers.value.map((u) => uid(u)));
  if (a.length === 0 && p.length === 0 && d.length === 0)
    return void ElMessage.warning('请先选择账号、代理或设备');
  if (users.length === 0) return void ElMessage.warning('请至少选择一个用户');
  const body: any = { userIds: users };
  if (a.length > 0) body.accountIds = a;
  if (p.length > 0) body.networkIds = p;
  if (d.length > 0) body.deviceIds = d;
  allocBusy.value = true;
  try {
    const r: any = await allocateAssetUserApi(body);
    ElMessage.success(r?.msg || '用户分配成功');
    allocVisible.value = false;
    pickedUsers.value = [];
    accountRef.value?.clearSelectedAccounts?.();
    proxyRef.value?.clearSelectedProxies?.();
    deviceRef.value?.clearSelectedDevices?.();
    await loadSummary();
  } catch {
    /* 拦截器已提示 */
  } finally {
    allocBusy.value = false;
  }
}

// 全选 / 清除
async function selectAll(scope: string) {
  if (!(await confirmImpact('全选', scopeText[scope]))) return;
  if (scope === 'accountBoard' || scope === 'all')
    accountRef.value?.selectAllAccounts?.();
  if (scope === 'proxyBoard' || scope === 'all')
    proxyRef.value?.selectAllProxies?.();
  if (scope === 'deviceBoard' || scope === 'all')
    deviceRef.value?.selectAllDevices?.();
}
async function clearSelect(scope: string) {
  if (!(await confirmImpact('清除选择'))) return;
  if (scope === 'accountBoard' || scope === 'all')
    accountRef.value?.clearSelectedAccounts?.();
  if (scope === 'proxyBoard' || scope === 'all')
    proxyRef.value?.clearSelectedProxies?.();
  if (scope === 'deviceBoard' || scope === 'all')
    deviceRef.value?.clearSelectedDevices?.();
}
const scopes = [
  { label: '账号看板', value: 'accountBoard' },
  { label: '代理看板', value: 'proxyBoard' },
  { label: '设备看板', value: 'deviceBoard' },
  { label: '全部', value: 'all' },
];

onMounted(() => {
  void loadSummary();
  void loadGroups();
  void loadSortOptions();
});
</script>

<template>
  <div class="assoc-config">
    <StatsOverview :stats="stats" @jump="jump" />

    <el-row :gutter="16">
      <el-col :md="12" :xs="24">
        <el-card>
          <template #header>
            <div style="display: flex; justify-content: space-between">
              <span>账号看板</span>
              <el-link
                type="primary"
                :underline="false"
                @click="jump('accountPool')"
              >
                跳转
              </el-link>
            </div>
          </template>
          <AccountBoard
            ref="accountRef"
            :group-options="groups"
            :sort-options="sortOptions"
            @selection-change="(n: number) => (counts.account = n)"
          />
        </el-card>
      </el-col>
      <el-col :md="12" :xs="24">
        <el-card>
          <template #header>
            <div style="display: flex; justify-content: space-between">
              <span>代理看板</span>
              <el-link
                type="primary"
                :underline="false"
                @click="jump('proxyPool')"
              >
                跳转
              </el-link>
            </div>
          </template>
          <ProxyBoard
            ref="proxyRef"
            :group-options="groups"
            :sort-options="sortOptions"
            @selection-change="(n: number) => (counts.proxy = n)"
          />
        </el-card>
      </el-col>
    </el-row>

    <div class="ac-actions">
      <div class="left">
        <el-button type="primary" @click="autoAssociate">自动关联</el-button>
        <el-button type="primary" @click="officialEnable">正式启用</el-button>
        <el-button type="danger" @click="openBatchUnbind">批量解绑</el-button>
        <el-button type="danger" @click="containerReset">容器重置</el-button>
        <el-button type="primary" @click="reverseQuery">反向查询</el-button>
        <el-button type="primary" @click="openAllocate">用户分配</el-button>
        <el-dropdown :show-arrow="false" @command="selectAll">
          <el-button type="primary">全选</el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item
                v-for="s in scopes"
                :key="s.value"
                :command="s.value"
              >
                {{ s.label }}
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-dropdown :show-arrow="false" @command="clearSelect">
          <el-button type="primary">清除选择</el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item
                v-for="s in scopes"
                :key="s.value"
                :command="s.value"
              >
                {{ s.label }}
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button type="primary" plain @click="autoAssociateLogVisible = true">
          执行记录
        </el-button>
        <span class="ac-summary" style="align-self: center">
          已选择：账号 {{ counts.account }}，代理 {{ counts.proxy }}，设备
          {{ counts.device }}，共
          {{ counts.account + counts.proxy + counts.device }}
        </span>
      </div>
      <el-button type="primary" @click="deviceRef?.toggleViewMode?.()">
        视图切换
      </el-button>
    </div>

    <el-card>
      <DeviceBoard
        ref="deviceRef"
        :check-drop-device-enables="checkDrop"
        :group-options="groups"
        :reporter="autoAssociateReporter"
        @jump="jump('containerPool')"
        @refresh-proxy-list="proxyRef?.refreshProxyList?.()"
        @refresh-summary="loadSummary"
        @selection-change="(n: number) => (counts.device = n)"
      />
    </el-card>

    <AutoAssociateProgressDialog
      v-model:visible="autoAssociateReporter.state.visible"
      :state="autoAssociateReporter.state"
    />

    <AutoAssociateLogDialog v-model:visible="autoAssociateLogVisible" />

    <el-dialog
      v-model="unbindVisible"
      destroy-on-close
      title="批量解绑"
      width="560px"
    >
      <el-alert
        :closable="false"
        show-icon
        type="error"
        :title="`已对所选 ${unbindIds.length} 台设备勾选批量解绑，请在下方选择解绑类型；如需一并删除绑定数据请勾选「并删除」，最后点击确定。`"
      />
      <div style="margin-top: 12px">
        <div style="margin-bottom: 8px">请选择解绑类型</div>
        <el-radio-group v-model="unbindType">
          <el-radio value="PROXY">解绑代理</el-radio>
          <el-radio value="ACCOUNT">解绑账号</el-radio>
          <el-radio value="ALL">全部解绑</el-radio>
        </el-radio-group>
        <div style="margin-top: 8px">
          <el-checkbox v-model="unbindDel">
            并删除（将同时移除相关绑定数据）
          </el-checkbox>
        </div>
      </div>
      <template #footer>
        <el-button @click="unbindVisible = false">取消</el-button>
        <el-button :loading="unbindBusy" type="danger" @click="doBatchUnbind">
          确定
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="allocVisible"
      destroy-on-close
      title="用户分配"
      width="760px"
    >
      <div class="ac-dlg-bar">
        <el-input
          v-model="userKeyword"
          clearable
          placeholder="请输入用户名/昵称"
          @keyup.enter="((userPager.current = 1), loadUsers())"
        />
        <el-button
          type="primary"
          @click="((userPager.current = 1), loadUsers())"
        >
          搜索
        </el-button>
      </div>
      <el-table
        ref="userTable"
        v-loading="userLoading"
        :data="userRows"
        max-height="420"
        row-key="userId"
        @selection-change="onUserSelect"
      >
        <el-table-column
          :reserve-selection="true"
          :selectable="(r: any) => r.status === undefined || r.status === '1'"
          type="selection"
          width="48"
        />
        <el-table-column label="用户名" min-width="160" prop="userName" />
        <el-table-column label="昵称" min-width="160" prop="nickName" />
      </el-table>
      <el-pagination
        v-model:current-page="userPager.current"
        background
        layout="total, prev, pager, next"
        style="margin-top: 8px"
        :page-size="userPager.size"
        :total="userPager.total"
        @current-change="loadUsers"
      />
      <template #footer>
        <el-button @click="allocVisible = false">取消</el-button>
        <el-button :loading="allocBusy" type="primary" @click="doAllocate">
          保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>
