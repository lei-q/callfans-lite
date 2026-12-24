<script lang="ts" setup>
import type {
  AutoAssociateReporter,
  AutoAssociateStepDefine,
} from '../composables/useAutoAssociateReporter';

import { computed, onMounted, reactive, ref } from 'vue';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  getAssetContainerPageApi,
  getAssetEnumsApi,
  removeTopAssetDeviceApi,
  topAssetDeviceApi,
  unbindAssetAccountApi,
  unbindAssetProxyApi,
} from '#/api/core/platform-asset';

import { deviceIpDisplay } from '#/utils/device-ip-display';

import { colorClass, enumOptions, logoUrl, useCardPager } from './common';

const props = defineProps<{
  checkDropDeviceEnables?: (
    items: any[],
  ) => Promise<{ message?: string; ok: boolean }>;
  groupOptions: any[];
  reporter?: AutoAssociateReporter;
}>();
const emit = defineEmits<{
  jump: [];
  refreshProxyList: [];
  refreshSummary: [];
  selectionChange: [n: number];
}>();

const filter = reactive({
  associationStatus: '',
  screening: '',
  search: '',
  suiteIds: [] as string[],
});
const statusOptions = ref<Array<{ label: string; value: string }>>([]);
const viewMode = ref<'grid' | 'table'>('grid');
const selected = ref<string[]>([]);
const lastKey = ref('');
const matrixIds = ref<string[]>([]);

function query(current: number, size: number) {
  const p: Record<string, any> = {
    current,
    relationStatus: filter.associationStatus,
    screening: filter.screening,
    search: filter.search,
    size,
  };
  if (filter.suiteIds.length > 0) p.suiteIds = filter.suiteIds;
  if (matrixIds.value.length > 0) p.deviceIds = matrixIds.value;
  return p;
}
function decorate(d: any) {
  if (d.riskColor) d.color = d.riskColor;
  for (const a of d.accountInfos || []) {
    a.fromServer = true;
    if (d.riskColor && !a.color) a.color = d.riskColor;
  }
  return d;
}
const pager = useCardPager<any>(async (current, size) => {
  const r = await getAssetContainerPageApi(query(current, size));
  return { records: r.records.map((x: any) => decorate(x)), total: r.total };
});
const { list, loading, finished, el, total } = pager;

// 表格视图独立分页
const tableRows = ref<any[]>([]);
const tablePager = reactive({ current: 1, size: 20, total: 0 });
async function loadTable(page = 1) {
  tablePager.current = page;
  const r = await getAssetContainerPageApi(query(page, tablePager.size));
  tableRows.value = r.records.map((x: any) => decorate(x));
  tablePager.total = r.total;
}

const key = (d: any) => String(d.deviceId ?? '');
const isLocked = (d: any) => d.isLock === true;
const allRows = () =>
  viewMode.value === 'grid' ? list.value : tableRows.value;
const changed = () => emit('selectionChange', selected.value.length);

// ───── 账号 / 代理辅助 ─────
const appIdsOf = (d: any): string[] => {
  const out: string[] = [];
  for (const a of [...(d.boundAccounts || []), ...(d.accountInfos || [])])
    if (a.appId && !out.includes(a.appId)) out.push(a.appId);
  return out;
};
const accountIdsOf = (d: any): string[] => {
  const out: string[] = [];
  for (const a of [...(d.boundAccounts || []), ...(d.accountInfos || [])])
    if (a.accountId && !out.includes(a.accountId)) out.push(a.accountId);
  return out;
};
function boundAccountsOf(d: any) {
  const m = new Map<string, any>();
  for (const o of d.accountInfos || []) {
    if (o.accountId)
      m.set(o.accountId, {
        accountId: o.accountId,
        account: o.accountNickname,
        appId: o.appId,
        fromServer: o.fromServer === true,
        logoPath: o.appLogo,
        userAccount: o.userAccount,
      });
  }
  for (const o of d.boundAccounts || [])
    if (o.accountId) m.set(o.accountId, { ...o });
  return [...m.values()];
}
function syncAccountInfos(d: any) {
  d.accountInfos = (d.boundAccounts || []).map((n: any) => ({
    ...n,
    accountId: n.accountId,
    accountNickname: n.account && n.account !== n.userAccount ? n.account : '',
    appId: n.appId,
    appLogo: n.logoPath,
    color: d.color,
    fromServer: n.fromServer === true,
    userAccount: n.userAccount,
  }));
}
const proxyIdOf = (p: any) => p?.proxyId;
const proxyIdOfDevice = (d: any) =>
  (d.boundProxies?.length ? proxyIdOf(d.boundProxies[0]) : '') || d.proxyId;
function proxyText(d: any) {
  const p = d.boundProxies?.[0];
  const area = p ? (p.proxyArea ?? p.area) : d.area;
  const ip = p ? (p.proxyIp ?? p.ip) : d.proxyIp;
  return area && ip ? `${area} ${ip}` : area || ip || '';
}
function proxyFromServer(d: any) {
  const p = d.boundProxies?.[0];
  if (p) return p.fromServer === false ? false : !!(p.proxyIp || p.ip);
  return !!d.proxyIp;
}
/** 账号展示名：与 accountIds 一一对应，便于后台任务进度/结果展示 */
function accountNamesOf(d: any, accountIds: string[]) {
  const map = new Map<string, string>();
  for (const a of [...(d.boundAccounts || []), ...(d.accountInfos || [])]) {
    const id = String(a?.accountId ?? '');
    const name = String(a?.account ?? a?.userAccount ?? a?.accountNickname ?? '');
    if (id && name && !map.has(id)) map.set(id, name);
  }
  const names = accountIds.map((id) => map.get(id) ?? '');
  return names.some(Boolean) ? names : undefined;
}
// 表格视图里账号展示复用 accountInfos
const accountRows = (d: any) =>
  (d.accountInfos || []).map((i: any) => ({
    accountId: i.accountId,
    accountNickname: i.accountNickname,
    color: i.color,
    fromServer: i.fromServer === true,
    logoPath: i.appLogo,
    userAccount: i.userAccount,
  }));

function enableItem(
  d: any,
  mode: 'accountBind' | 'full' | 'proxyBind',
  o: { accountIds?: string[]; proxyId?: string } = {},
) {
  const id = key(d);
  if (!id) return null;
  const item: any = { deviceId: id, deviceIp: d.deviceIp ?? '' };
  if (mode === 'accountBind') {
    item.accountIds = o.accountIds ?? accountIdsOf(d);
    return item;
  }
  if (mode === 'proxyBind') {
    if (!o.proxyId) return null;
    item.proxyId = o.proxyId;
    return item;
  }
  item.accountIds = o.accountIds ?? accountIdsOf(d);
  item.proxyId = o.proxyId ?? (proxyIdOfDevice(d) || '');
  return item;
}

// ───── 选择 ─────
function onCardClick(d: any, ev: MouseEvent) {
  if (isLocked(d)) return;
  const k = key(d);
  if (ev.shiftKey && lastKey.value) {
    const rows = allRows();
    const a = rows.findIndex((x) => key(x) === lastKey.value);
    const b = rows.findIndex((x) => key(x) === k);
    if (a !== -1 && b !== -1) {
      const set = new Set(selected.value);
      for (let i = Math.min(a, b); i <= Math.max(a, b); i++)
        if (!isLocked(rows[i])) set.add(key(rows[i]));
      selected.value = [...set];
      lastKey.value = k;
      changed();
      return;
    }
  }
  const idx = selected.value.indexOf(k);
  if (idx === -1) {
    selected.value.push(k);
  } else {
    selected.value.splice(idx, 1);
  }
  lastKey.value = k;
  changed();
}

// ───── 置顶 ─────
async function pinOrUnpin(pin: boolean) {
  if (selected.value.length === 0) {
    ElMessage.warning('请先选择设备后再置顶');
    return;
  }
  const ids = [...new Set(selected.value)];
  const r: any = await (pin
    ? topAssetDeviceApi(ids)
    : removeTopAssetDeviceApi(ids));
  if (r?.msg) ElMessage.success(r.msg);
  selected.value = [];
  changed();
  await refreshDeviceList();
}

// ───── 解绑 ─────
async function unbindProxy(d: any) {
  try {
    const r: any = await unbindAssetProxyApi({
      assId: d.assId,
      proxyId: d.proxyId,
    });
    if (r?.msg) ElMessage.success(r.msg);
    await softReload();
    emit('refreshSummary');
    emit('refreshProxyList');
  } catch {
    /* 拦截器已提示 */
  }
}
async function unbindAccount(d: any, accountId: string) {
  const info = (d.accountInfos || []).find(
    (a: any) => a.accountId === accountId,
  );
  if (!info?.fromServer) {
    ElMessage.warning('拖拽关联的账号需正式启用后才可解绑');
    return;
  }
  if (!key(d)) {
    ElMessage.warning('设备缺少 deviceId，无法解绑');
    return;
  }
  try {
    const r: any = await unbindAssetAccountApi({
      accountIds: [accountId],
      deviceId: key(d),
    });
    if (r?.msg) ElMessage.success(r.msg);
    await softReload();
    emit('refreshSummary');
  } catch {
    /* 拦截器已提示 */
  }
}
/** 重新取第一页（保留筛选），用于解绑后刷新 */
async function softReload() {
  await (viewMode.value === 'table'
    ? loadTable(tablePager.current)
    : pager.reset());
}

// ───── 拖拽关联（只在前端暂存，正式启用才落库） ─────
function onDragOver(ev: DragEvent, d: any) {
  if (isLocked(d)) return;
  const t = new Set(ev.dataTransfer?.types || []);
  if (t.has('application/x-account-items') || t.has('application/x-proxy-item'))
    ev.preventDefault();
}
async function onDrop(ev: DragEvent, row: any) {
  const dt = ev.dataTransfer;
  if (!dt) return;
  ev.preventDefault();
  const accRaw = dt.getData('application/x-account-items');
  const proxyRaw = dt.getData('application/x-proxy-item');
  const d = allRows().find((x) => key(x) === key(row)) || row;
  if (isLocked(d)) {
    ElMessage.warning('设备已锁定，不可操作');
    return;
  }
  if (accRaw) {
    let items: any[] = [];
    try {
      items = JSON.parse(accRaw);
    } catch {
      ElMessage.error('拖拽账号数据解析失败');
      return;
    }
    const exist = boundAccountsOf(d);
    const apps = [...appIdsOf(d)];
    for (const it of items) {
      if (it.appId && apps.includes(it.appId)) {
        ElMessage.error('同一设备内，每个社媒平台只能绑定一个账号');
        return;
      }
      if (it.appId) apps.push(it.appId);
    }
    const ids = [...accountIdsOf(d)];
    for (const it of items)
      if (it.accountId && !ids.includes(it.accountId)) ids.push(it.accountId);
    const en = enableItem(d, 'accountBind', { accountIds: ids });
    if (!en) {
      ElMessage.warning('设备缺少标识，无法完成校验');
      return;
    }
    if (props.checkDropDeviceEnables) {
      const check = await props.checkDropDeviceEnables([en]);
      if (!check.ok) return;
    }
    d.boundAccounts = [
      ...exist,
      ...items.map((x) => ({ ...x, fromServer: false })),
    ];
    syncAccountInfos(d);
    return;
  }
  if (proxyRaw) {
    let it: any;
    try {
      it = JSON.parse(proxyRaw);
    } catch {
      ElMessage.error('拖拽代理数据解析失败');
      return;
    }
    const pid = proxyIdOf(it) || '';
    const en = enableItem(d, 'proxyBind', { proxyId: pid });
    if (!en) {
      ElMessage.warning('设备缺少标识，无法完成校验');
      return;
    }
    if (props.checkDropDeviceEnables) {
      const check = await props.checkDropDeviceEnables([en]);
      if (!check.ok) return;
    }
    d.boundProxies = [
      { ...it, fromServer: false, proxy: it.proxy, proxyArea: it.area },
    ];
    d.proxy = it.proxy;
    d.proxyArea = it.area;
    ElMessage.success('代理已绑定到设备');
  }
}
function onTableDrop(ev: DragEvent) {
  const row = (ev.target as HTMLElement)?.closest('.el-table__row');
  if (!row) return;
  const idx = [
    ...row.parentElement!.querySelectorAll('.el-table__row'),
  ].indexOf(row);
  const d = tableRows.value[idx];
  if (d) void onDrop(ev, d);
}
function onTableDragOver(ev: DragEvent) {
  const t = new Set(ev.dataTransfer?.types || []);
  if (t.has('application/x-account-items') || t.has('application/x-proxy-item'))
    ev.preventDefault();
}

// ───── 代理复用分配 ─────
async function assignProxies(
  proxies: any[],
  need: number,
): Promise<any[] | null> {
  if (proxies.length === 0 || need <= 0) return [];
  const st = proxies.map((p, i) => ({
    current: Number(p?.bandingCount ?? 0),
    index: i,
    proxy: p,
    reused: 0,
  }));
  const over = need > proxies.length;
  if (over) {
    try {
      await ElMessageBox.confirm(
        '设备数量大于代理数量，是否复用代理继续关联？',
        '复用代理确认',
        {
          cancelButtonText: '取消',
          confirmButtonText: '确定',
          type: 'warning',
        },
      );
    } catch {
      ElMessage.info('已取消复用代理');
      return null;
    }
  }
  const pick = (arr: typeof st) => {
    const minCur = Math.min(...arr.map((x) => x.current));
    const a = arr.filter((x) => x.current === minCur);
    const minRe = Math.min(...a.map((x) => x.reused));
    const b = a.filter((x) => x.reused === minRe);
    return b[Math.floor(Math.random() * b.length)];
  };
  if (!over) {
    const pool = [...st];
    const out: any[] = [];
    for (let i = 0; i < need && pool.length > 0; i++) {
      const x = pick(pool);
      if (!x) break;
      out.push(x.proxy);
      pool.splice(
        pool.findIndex((y) => y.index === x.index),
        1,
      );
    }
    return out;
  }
  const out = [...proxies];
  for (const x of st) {
    x.current += 1;
    x.reused += 1;
  }
  for (let i = 0; i < need - proxies.length; i++) {
    const x = pick(st);
    if (!x) break;
    out.push(x.proxy);
    x.current += 1;
    x.reused += 1;
  }
  return out;
}

function stageProxy(d: any, p: any) {
  d.boundProxies = [
    { ...p, fromServer: false, proxy: p.proxy, proxyArea: p.area },
  ];
  d.proxy = p.proxy;
  d.proxyArea = p.area;
}

async function autoAssociateWithSelections(accounts: any[], proxies: any[]) {
  const reporter = props.reporter;
  const startedAt = Date.now();
  const steps: AutoAssociateStepDefine[] = [
    { key: 'prepare', title: '读取选中数据' },
    { key: 'validate', title: '校验关联规则' },
    { key: 'allocate', title: '分配代理' },
    { key: 'check', title: '服务端校验' },
    { key: 'apply', title: '写入设备看板' },
    { key: 'summary', title: '汇总结果' },
  ];
  reporter?.start(steps);
  const abort = (stepKey: string, reason: string) => {
    reporter?.log('error', `已中止：${reason}`);
    reporter?.endStep(stepKey, 'error', reason);
    reporter?.fail(reason);
  };

  reporter?.beginStep('prepare');
  const sel = new Set(selected.value);
  const chosen = allRows().filter((x) => sel.has(key(x)));
  const devs = chosen.filter((x) => !isLocked(x));
  const hasA = accounts.length > 0;
  const hasP = proxies.length > 0;
  reporter?.setCounts({
    accountCount: accounts.length,
    deviceCount: chosen.length,
    proxyCount: proxies.length,
  });
  reporter?.log(
    'info',
    `收到选择：账号 ${accounts.length} 个、代理 ${proxies.length} 个、设备 ${chosen.length} 台`,
  );
  if (chosen.length > devs.length) {
    reporter?.log(
      'warning',
      `${chosen.length - devs.length} 台已锁定设备被跳过`,
    );
  }
  if (chosen.length > 0 && devs.length === 0) {
    const reason = '所选设备均已锁定，无法操作';
    ElMessage.warning(reason);
    abort('prepare', reason);
    return;
  }
  if (devs.length === 0 || (!hasA && !hasP)) {
    const reason = '请先在账号看板、代理看板、设备看板中分别选择数据';
    ElMessage.warning(reason);
    reporter?.endStep('prepare', 'skipped', reason);
    reporter?.cancel(reason);
    return;
  }
  reporter?.endStep('prepare', 'success');

  reporter?.beginStep('validate');
  const apps = hasA
    ? [...new Set(accounts.map((a) => a.appId).filter(Boolean))]
    : [];
  if (hasA && !hasP && devs.length > 1 && apps.length > 1) {
    const reason = '用户只能选择单台设备进行配置';
    ElMessage.error(reason);
    abort('validate', reason);
    return;
  }
  if (
    hasA &&
    devs.length > 1 &&
    apps.length === 1 &&
    accounts.length !== devs.length
  ) {
    const reason = '同一社媒平台只能关联一台设备，账号与设备数量需相等';
    ElMessage.error(reason);
    abort('validate', reason);
    return;
  }
  if (hasA && devs.length === 1 && accounts.length > 1) {
    const a = accounts.map((x) => x.appId).filter(Boolean);
    if (a.length !== new Set(a).size) {
      const reason = '关联到单台设备时，所选账号不能包含同一应用的多个账号';
      ElMessage.error(reason);
      abort('validate', reason);
      return;
    }
  }
  if (hasA && devs.length > 1 && accounts.length !== devs.length) {
    const reason = '选择多台设备时，账号数量需与设备数量一致（1v1）';
    ElMessage.error(reason);
    abort('validate', reason);
    return;
  }
  reporter?.endStep('validate', 'success');

  const n = devs.length;
  const single = hasA && n === 1 && accounts.length > 1;
  const droppedProxyCount = Math.max(0, proxies.length - n);
  const reusedProxyCount = Math.max(0, n - proxies.length);
  let assigned: any[] = [];
  if (hasP) {
    reporter?.beginStep('allocate');
    const r = await assignProxies(proxies, n);
    if (!r) {
      const reason = '已取消复用代理';
      reporter?.log('warning', `已中止：${reason}`);
      reporter?.endStep('allocate', 'skipped', reason);
      reporter?.cancel(reason);
      return;
    }
    assigned = r;
    if (droppedProxyCount > 0) {
      reporter?.log(
        'warning',
        `代理多于设备，${droppedProxyCount} 个多余代理未使用`,
      );
    } else if (reusedProxyCount > 0) {
      reporter?.log(
        'warning',
        `设备多于代理，${reusedProxyCount} 次复用代理`,
      );
    } else {
      reporter?.log('info', `代理数量充足，按关联数最少优先分配 ${n} 个`);
    }
    reporter?.endStep(
      'allocate',
      droppedProxyCount > 0 || reusedProxyCount > 0 ? 'warning' : 'success',
    );
  } else {
    reporter?.endStep('allocate', 'skipped', '未选择代理，跳过分配');
  }

  const items: any[] = [];
  if (single) {
    const d = devs[0]!;
    const ids = [...accountIdsOf(d)];
    for (const a of accounts)
      if (a.accountId && !ids.includes(a.accountId)) ids.push(a.accountId);
    const pid =
      (hasP && assigned[0] ? proxyIdOf(assigned[0]) : '') ||
      proxyIdOfDevice(d) ||
      '';
    items.push({
      accountIds: ids,
      deviceId: key(d),
      deviceIp: d.deviceIp ?? '',
      proxyId: pid,
    });
  } else {
    for (let i = 0; i < n; i++) {
      const d = devs[i]!;
      const ids = [...accountIdsOf(d)];
      if (hasA) {
        const id = accounts[i]?.accountId;
        if (id && !ids.includes(id)) ids.push(id);
      }
      const pid =
        (hasP && assigned[i] ? proxyIdOf(assigned[i]) : '') ||
        proxyIdOfDevice(d) ||
        '';
      items.push({
        accountIds: ids,
        deviceId: key(d),
        deviceIp: d.deviceIp ?? '',
        proxyId: pid,
      });
    }
  }

  reporter?.beginStep(
    'check',
    `正在校验 ${items.length} 台设备的账号/代理约束`,
  );
  if (props.checkDropDeviceEnables && items.length > 0) {
    const check = await props.checkDropDeviceEnables(items);
    if (!check.ok) {
      abort('check', check.message || '绑定前校验失败');
      return;
    }
  }
  reporter?.log('success', '服务端校验通过');
  reporter?.endStep('check', 'success');

  reporter?.beginStep('apply');
  if (single) {
    const d = devs[0]!;
    const exist = boundAccountsOf(d);
    const set = new Set(appIdsOf(d));
    for (const a of accounts) {
      if (a.appId && set.has(a.appId)) {
        const reason = `设备 ${d.deviceIp} 已绑定该 appId 账号，无法重复绑定`;
        ElMessage.error(reason);
        abort('apply', reason);
        return;
      }
      if (a.appId) set.add(a.appId);
    }
    d.boundAccounts = [
      ...exist,
      ...accounts.map((a) => ({ ...a, fromServer: false })),
    ];
    syncAccountInfos(d);
    reporter?.log(
      'success',
      `设备 ${d.deviceIp} 关联 ${accounts.length} 个账号`,
    );
    if (hasP && assigned[0]) {
      stageProxy(d, assigned[0]);
      reporter?.log(
        'info',
        `设备 ${d.deviceIp} 关联代理 ${[assigned[0].area, assigned[0].ip]
          .filter(Boolean)
          .join(' ')}`,
      );
    }
    const boundProxy = hasP ? assigned[0] : undefined;
    reporter?.recordBind({
      accountIds: accounts
        .map((a) => a.accountId ?? a.id ?? '')
        .filter(Boolean),
      accountNames: accounts.map(
        (a) => a.account || a.userAccount || '',
      ),
      deviceId: key(d) || '',
      deviceIp: d.deviceIp ?? '',
      proxyId: boundProxy ? proxyIdOf(boundProxy) || undefined : undefined,
      proxyText: boundProxy
        ? [boundProxy.area, boundProxy.ip].filter(Boolean).join(' ')
        : undefined,
      status: 'SUCCESS',
    });
  } else {
    for (let i = 0; i < n; i++) {
      const d = devs[i]!;
      if (hasA) {
        const a = accounts[i];
        if (!a) continue;
        const exist = boundAccountsOf(d);
        if (a.appId && appIdsOf(d).includes(a.appId)) {
          const reason = `设备 ${d.deviceIp} 已绑定该 appId 账号，无法重复绑定`;
          ElMessage.error(reason);
          abort('apply', reason);
          return;
        }
        d.boundAccounts = [...exist, { ...a, fromServer: false }];
        syncAccountInfos(d);
        reporter?.log(
          'success',
          `设备 ${d.deviceIp} 关联账号 ${a.account || a.userAccount || ''}（${a.platform || ''}）`,
        );
      }
      if (hasP && assigned[i]) {
        stageProxy(d, assigned[i]);
        reporter?.log(
          'info',
          `设备 ${d.deviceIp} 关联代理 ${[assigned[i].area, assigned[i].ip]
            .filter(Boolean)
            .join(' ')}`,
        );
      }
      const boundProxy = hasP ? assigned[i] : undefined;
      const acc = hasA ? accounts[i] : undefined;
      reporter?.recordBind({
        accountIds: acc
          ? [acc.accountId ?? acc.id ?? ''].filter(Boolean)
          : [],
        accountNames: acc ? [acc.account || acc.userAccount || ''] : [],
        deviceId: key(d) || '',
        deviceIp: d.deviceIp ?? '',
        proxyId: boundProxy ? proxyIdOf(boundProxy) || undefined : undefined,
        proxyText: boundProxy
          ? [boundProxy.area, boundProxy.ip].filter(Boolean).join(' ')
          : undefined,
        status: 'SUCCESS',
      });
    }
  }
  reporter?.endStep('apply', 'success');

  const elapsedMs = Date.now() - startedAt;
  const duration =
    elapsedMs < 1000 ? `${elapsedMs}ms` : `${(elapsedMs / 1000).toFixed(1)}s`;
  reporter?.beginStep('summary');
  reporter?.log('success', `自动关联完成：${n} 组数据，耗时 ${duration}`);
  reporter?.endStep('summary', 'success');
  reporter?.finish(`自动关联成功，已关联 ${n} 组数据`);

  if (hasP) {
    if (droppedProxyCount > 0)
      return void ElMessage.success(
        `自动关联成功，已关联 ${n} 组数据，已丢弃 ${droppedProxyCount} 个多余代理`,
      );
    if (reusedProxyCount > 0)
      return void ElMessage.success(
        `自动关联成功，已关联 ${n} 组数据，代理已复用 ${reusedProxyCount} 次`,
      );
  }
  if (single)
    return void ElMessage.success(
      `自动关联成功，已将 ${accounts.length} 个账号关联到所选设备`,
    );
  ElMessage.success(`自动关联成功，已关联 ${n} 组数据`);
}

// ───── 加载 / 筛选 ─────
async function refreshDeviceList() {
  selected.value = [];
  lastKey.value = '';
  changed();
  await (viewMode.value === 'table' ? loadTable(1) : pager.reset());
}
function resetFilter() {
  filter.associationStatus = '';
  filter.screening = '';
  filter.search = '';
  filter.suiteIds = [];
  matrixIds.value = [];
  void refreshDeviceList();
}
function toggleViewMode() {
  viewMode.value = viewMode.value === 'grid' ? 'table' : 'grid';
  if (viewMode.value === 'table') void loadTable(1);
  else void pager.reset();
}

async function loadStatusOptions() {
  try {
    const r = await getAssetEnumsApi();
    const o = enumOptions(r, 'NEW_DEVICE_STATUS');
    statusOptions.value =
      o.length > 0
        ? o
        : [
            { label: '使用中', value: 'INUSE' },
            { label: '未使用', value: 'UNUSED' },
            { label: '待刷新', value: 'TOBEREFESHED' },
          ];
  } catch {
    statusOptions.value = [];
  }
}

const selectedCount = computed(() => selected.value.length);

defineExpose({
  autoAssociateWithSelections,
  applyReverseQueryDevices(rows: any[]) {
    const arr = (Array.isArray(rows) ? rows : []).map((x) => decorate(x));
    if (viewMode.value === 'table') {
      tableRows.value = arr;
      tablePager.total = arr.length;
    } else pager.replace(arr);
    selected.value = [];
    changed();
  },
  clearSelectedDevices() {
    selected.value = [];
    lastKey.value = '';
    changed();
  },
  getDeviceBoardList: () => allRows(),
  getSelectedCount: () => selectedCount.value,
  getSelectedDeviceEnables: () =>
    allRows()
      .filter((d) => selected.value.includes(key(d)) && !isLocked(d))
      .map((d) => {
        if (!key(d)) return null;
        const accountIds = accountIdsOf(d);
        const accountNames = accountNamesOf(d, accountIds);
        const proxyId = proxyIdOfDevice(d);
        const pText = proxyText(d);
        const payload: any = {
          accountIds,
          deviceId: key(d),
          deviceIp: d.deviceIp ?? '',
          proxyId,
        };
        if (accountNames) payload.accountNames = accountNames;
        if (pText) payload.proxyText = pText;
        return payload;
      })
      .filter(Boolean),
  getSelectedDeviceIds: () => {
    const locked = new Set(
      allRows()
        .filter((d) => isLocked(d))
        .map((d) => key(d)),
    );
    return [...new Set(selected.value.filter((x) => x && !locked.has(x)))];
  },
  refreshDeviceList,
  selectAllDevices() {
    selected.value = allRows()
      .filter((d) => !isLocked(d))
      .map((d) => key(d))
      .filter(Boolean);
    changed();
  },
  toggleViewMode,
});

onMounted(() => {
  void loadStatusOptions();
  void pager.loadMore();
});
</script>

<template>
  <div class="ac-board">
    <div class="ac-filter">
      <b style="margin-right: 8px">设备看板</b>
      <el-link type="primary" :underline="false" @click="emit('jump')">
        跳转
      </el-link>
      <div class="ac-item">
        <span class="ac-label">设备筛选</span>
        <el-input
          v-model="filter.screening"
          class="ac-input"
          clearable
          placeholder="设备筛选"
          @keyup.enter="refreshDeviceList"
        />
      </div>
      <div class="ac-item">
        <span class="ac-label">设备搜索</span>
        <el-input
          v-model="filter.search"
          class="ac-input"
          clearable
          placeholder="设备搜索"
          @keyup.enter="refreshDeviceList"
        />
      </div>
      <div class="ac-item">
        <span class="ac-label">设备分组</span>
        <el-select
          v-model="filter.suiteIds"
          class="ac-input"
          clearable
          collapse-tags
          collapse-tags-tooltip
          filterable
          multiple
          placeholder="设备分组"
          @change="refreshDeviceList"
        >
          <el-option
            v-for="g in props.groupOptions"
            :key="g.id"
            :label="g.suiteName"
            :value="g.id"
          />
        </el-select>
      </div>
      <div class="ac-item">
        <span class="ac-label">关联状态</span>
        <el-select
          v-model="filter.associationStatus"
          class="ac-input"
          clearable
          filterable
          placeholder="关联状态"
        >
          <el-option
            v-for="o in statusOptions"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
      </div>
      <span class="ac-summary">已选 {{ selectedCount }}</span>
      <el-button @click="resetFilter">重置</el-button>
      <el-button type="primary" @click="refreshDeviceList">搜索</el-button>
      <el-button @click="pinOrUnpin(true)">置顶</el-button>
      <el-button @click="pinOrUnpin(false)">取消置顶</el-button>
    </div>

    <div
      v-if="viewMode === 'grid'"
      :ref="(e) => (el = e as HTMLElement)"
      class="ac-content ac-content--device"
      @scroll="pager.onScroll"
    >
      <div v-if="list.length > 0" class="ac-cards">
        <div
          v-for="d in list"
          :key="d.deviceId"
          class="ac-device"
          :class="{ selected: selected.includes(key(d)), locked: isLocked(d) }"
          @click.stop="onCardClick(d, $event)"
          @dragover="onDragOver($event, d)"
          @drop="onDrop($event, d)"
        >
          <span
            class="ac-bar"
            :class="colorClass(d.riskColor)"
            :title="d.riskTip"
          ></span>
          <span v-if="d.isTop" class="pin">置顶</span>
          <div class="ip">{{ deviceIpDisplay(d.deviceIp, d.chip) }}</div>
          <div class="row">
            <span class="k">分组:</span
            ><span class="v">{{ (d.suiteNames || []).join(',') }}</span>
          </div>
          <div class="row">
            <span class="k">网络代理:</span>
            <span class="v" :title="proxyText(d)">{{ proxyText(d) }}</span>
            <button
              v-if="proxyFromServer(d)"
              class="ac-x"
              title="解绑代理"
              type="button"
              @click.stop="unbindProxy(d)"
            >
              ✕
            </button>
          </div>
          <div class="row">
            <span class="k">设备版本:</span
            ><span class="v">{{ d.deviceVersion }}</span>
          </div>
          <div v-for="a in accountRows(d)" :key="a.accountId" class="acc">
            <img v-if="a.logoPath" class="ac-logo" :src="logoUrl(a.logoPath)" />
            <div class="t">
              <div :title="a.userAccount">{{ a.userAccount }}</div>
              <div
                v-if="a.accountNickname"
                style="color: var(--el-text-color-secondary)"
              >
                {{ a.accountNickname }}
              </div>
            </div>
            <span
              v-if="a.fromServer"
              class="ac-bar"
              :class="colorClass(a.color)"
              style="
                width: 8px;
                height: 8px;
                border-radius: 50%;
                align-self: center;
              "
            ></span>
            <button
              v-if="a.fromServer"
              class="ac-x"
              title="解绑账号"
              type="button"
              @click.stop="unbindAccount(d, a.accountId)"
            >
              ✕
            </button>
          </div>
        </div>
      </div>
      <el-empty
        v-else-if="!loading"
        description="暂无设备数据"
        :image-size="90"
      />
      <div v-if="loading" class="ac-tip">加载更多...</div>
      <div v-else-if="finished && list.length > 0" class="ac-tip">
        没有更多了（共 {{ total }}）
      </div>
    </div>

    <div v-else @dragover="onTableDragOver" @drop="onTableDrop">
      <el-table
        :data="tableRows"
        max-height="520"
        :row-class-name="
          ({ row }: any) =>
            selected.includes(key(row))
              ? 'selected-row'
              : isLocked(row)
                ? 'locked-row'
                : ''
        "
        @row-click="(row: any, _c: any, ev: MouseEvent) => onCardClick(row, ev)"
      >
        <el-table-column align="center" label="" width="56">
          <template #default="{ row }">
            <span v-if="row.isTop" style="color: var(--el-color-warning)"
              >置顶</span
            >
          </template>
        </el-table-column>
        <el-table-column label="设备IP" min-width="120" prop="deviceIp">
          <template #default="{ row }">
            {{ deviceIpDisplay(row.deviceIp, row.chip) }}
          </template>
        </el-table-column>
        <el-table-column label="分组信息" min-width="100">
          <template #default="{ row }">
            {{ (row.suiteNames || []).join(',') }}
          </template>
        </el-table-column>
        <el-table-column label="网络代理" min-width="240">
          <template #default="{ row }">
            {{ proxyText(row) }}
            <button
              v-if="proxyFromServer(row)"
              class="ac-x"
              title="解绑代理"
              type="button"
              @click.stop="unbindProxy(row)"
            >
              ✕
            </button>
          </template>
        </el-table-column>
        <el-table-column
          label="设备版本"
          min-width="100"
          prop="deviceVersion"
        />
        <el-table-column label="关联应用" min-width="220">
          <template #default="{ row }">
            <div
              v-for="a in accountRows(row)"
              :key="a.accountId"
              class="acc"
              style="display: flex; align-items: center; gap: 6px"
            >
              <img
                v-if="a.logoPath"
                class="ac-logo"
                :src="logoUrl(a.logoPath)"
              />
              <span>{{ a.userAccount }}</span>
              <span
                v-if="a.accountNickname"
                style="color: var(--el-text-color-secondary)"
                >{{ a.accountNickname }}</span
              >
              <button
                v-if="a.fromServer"
                class="ac-x"
                title="解绑账号"
                type="button"
                @click.stop="unbindAccount(row, a.accountId)"
              >
                ✕
              </button>
            </div>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="tablePager.current"
        background
        layout="total, prev, pager, next"
        style="margin-top: 8px"
        :page-size="tablePager.size"
        :total="tablePager.total"
        @current-change="loadTable"
      />
    </div>
  </div>
</template>

<style>
.el-table .selected-row {
  --el-table-tr-bg-color: var(--el-color-primary-light-9);
}
.el-table .locked-row {
  opacity: 0.5;
}
</style>
