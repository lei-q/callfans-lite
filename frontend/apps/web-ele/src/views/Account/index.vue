<script setup lang="ts">
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import {
  computed,
  h,
  nextTick,
  onActivated,
  onBeforeUnmount,
  onDeactivated,
  onMounted,
  provide,
  ref,
  watch,
} from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';
import { ArrowDown, User } from '#/components/AppIcon/element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import { resolveAccountAvatarSrc } from '#/utils/account-avatar';
import { formatProcessUrl } from '#/utils/asset-url';
import { applyDeviceStatusAfterPowerOp } from '#/utils/sync-device-power-status';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { readNoticeQueryIds, useNoticeDeepLinkFilter } from '#/composables/useNoticeDeepLinkFilter';

import {
  accountDeviceOpenApi,
  bindAccountApi,
  deleteAccountApi,
  getAccountManageDetailApi,
  getAccountPageApi,
  getSuitePageApi,
  reloginAccountApi,
  reloginBatchApi,
  collectionSwitchApi,
  updateAccountRemarkApi,
} from '#/api';
import { getMenuTreeApi } from '#/api/core/auth';
import { getAccountTagListApi } from '#/api/core/account';
import { useDictStore } from '#/store';
import { takeMatrixHandoff } from '#/store/modules/AccountPromotionScrcpy';
import { useRouteEmbeddedScrcpyVisible } from '#/composables/useRouteEmbeddedScrcpyVisible';
import LocationForm from '#/components/LocationForm/index.vue';
import ResolutionRatio from '#/components/ResolutionRatio/index.vue';
import LiteScreen from '#/components/LiteScreen/index.vue';
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue';
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import ModelImport from '#/components/ModelImport/index.vue';
import UploadApk from '#/components/upload/apk/index.vue';

import BindDevice from './components/BindDevice/index.vue';
import CEModal from './components/CEModal/index.vue';
import PlanManage from './components/PlanManage/index.vue';
import Promotion from './components/Promotion/index.vue';
import SetGrouping from './components/SetGrouping/index.vue';
import TagCell from './components/TagCell.vue';
import TaskLog from './components/TaskLog/index.vue';
import UserInfo from './components/UserInfo/index.vue';
// @ts-ignore js config for grid form/columns
import PlatformFilter from './components/PlatformFilter.vue';
import { getFormOptions, useColumns } from './config.js';

const accountMsgBoxOptions = {
  cancelButtonText: $t('common.no'),
  confirmButtonText: $t('common.yes'),
  closeOnClickModal: false,
  showClose: false,
  type: 'warning' as const,
};

type DictOption = { content?: string; name?: string };
type DictNode = { children?: DictOption[] };

type AccountRow = Record<string, any> & {
  accountPasswd?: string;
  appAccount?: string;
  avatar?: string;
  collectionSwitch?: any;
  deviceId?: number | string;
  imageUrl?: string;
  deviceIdx?: string;
  id: number;
  isLock?: boolean;
  loginStatus?: string;
  remark?: string;
};

type FormValues = {
  appAccount?: string;
  deviceIp?: string;
  fansMagnitude?: string;
  id?: number | string;
  loginStatus?: string;
  suiteIds?: Array<number | string>;
};

const route = useRoute();
const router = useRouter();
const noticeAccountIds = computed(() => readNoticeQueryIds(route.query.accountIds));
const noticeFilter = useNoticeDeepLinkFilter<{ accountId?: number | string }>('account');
const dictStore = useDictStore();
const { scrcpyStore, scrcpyVisible, setEmbeddedScrcpyRow } =
  useRouteEmbeddedScrcpyVisible();
const dictInfo = computed(() => dictStore.dictInfo || {});
const scheduleIncomingBusy = ref(false);
/** 矩阵跳转打开的日程：关闭抽屉后回到矩阵总览 */
const matrixReturnPath = ref('');
/** 矩阵点账号跳转：按 id 查询并勾选 */
const matrixSelectAccountId = ref<number | string | undefined>(
  scrcpyStore.pendingMatrixAccount?.accountId,
);
if (matrixSelectAccountId.value != null) {
  scrcpyStore.consumePendingMatrixAccount();
}

function parseAppIdFromAccountPath(path: string) {
  const m = path.replace(/\/+$/, '').match(/\/account\/([^/]+)$/i);
  return m?.[1];
}

function accountRowAvatarSrc(row: AccountRow) {
  return (
    resolveAccountAvatarSrc(row.imageUrl, row.appAccount) ||
    resolveAccountAvatarSrc(row.avatar, row.appAccount) ||
    undefined
  );
}

/**
 * 本实例是「哪个平台」的页面。
 * 社媒中心每个平台都是独立的缓存页签，如果直接读全局 route，
 * 切到别的平台时**所有缓存页实例**都会读到新的 appId，
 * 于是每个实例的表格都重建、各查一次列表（开几个页就查几次）。
 * 所以只认本实例创建时的路径：路径没变就不跟随，缓存页也就不会乱查。
 */
const instancePath = route.path;
const routeAppId = parseAppIdFromAccountPath(instancePath);
const currentAppId = ref(routeAppId === 'all' ? '' : routeAppId);
const platforms = ref<Record<string, any>[]>([]);
/** 空数组代表全部平台；有值代表多选平台 */
const selectedAppIds = ref<string[]>([]);

async function loadPlatforms() {
  try {
    const menuTree: any[] = await getMenuTreeApi();
    const accountMenu = menuTree.find((menu) => {
      if (menu?.path === '/Account') return true;
      return (menu?.children || []).some((child: any) =>
        `${child?.path || ''}`.startsWith('/Account/'),
      );
    });
    const children: any[] = accountMenu?.children || [];
    platforms.value = children
      .filter((menu) => `${menu?.path || ''}`.startsWith('/Account/'))
      .filter((menu) => menu.status !== '1')
      .sort(
        (a, b) =>
          Number(a.orderNum ?? 0) - Number(b.orderNum ?? 0) ||
          Number(a.menuId ?? 0) - Number(b.menuId ?? 0),
      )
      .map((menu) => ({
        id: `${menu.path}`.split('/').pop(),
        applicationName: menu.menuName,
        logoPath: menu.logoPath || '',
        orderNum: menu.orderNum,
      }));
  } catch {
    platforms.value = [];
  }
}
watch(
  () => route.path,
  (path) => {
    if (path === instancePath) {
      const appId = parseAppIdFromAccountPath(path);
      currentAppId.value = appId === 'all' ? '' : appId;
    }
  },
);

function getAccountGridStorageId(appId?: null | number | string) {
  return `Account-${appId || 'default'}`;
}

const loginStatusOptions = ref<DictOption[]>([]);
const fansMagnitudeOptions = ref<DictOption[]>([]);
const suiteOptions = ref<any[]>([]);
const tagOptions = ref<{ label: string; value: string | number }[]>([]);
const fullTagListForEdit = ref<{ tagId: string | number; tagName: string }[]>(
  [],
);

// 向子组件注入全量标签列表（避免每个 TagCell 重复请求）
provide('fullTagList', fullTagListForEdit);
const collectSwitchLoadingMap = ref<Record<string, boolean>>({});
const editingRemarkId = ref<null | number>(null);
const editingRemarkValue = ref('');
const originalRemarkValue = ref('');
const groupPopoverAccountId = ref<null | number>(null);
const visibleImport = ref(false);
const importParams = ref<Record<string, any>>({});

const ceModalRef = ref<InstanceType<typeof CEModal>>();
const bindDeviceRef = ref<InstanceType<typeof BindDevice>>();
const userInfoRef = ref<InstanceType<typeof UserInfo>>();
const planManageRef = ref<InstanceType<typeof PlanManage>>();
const setGroupingRef = ref<InstanceType<typeof SetGrouping>>();
const promotionRef = ref<InstanceType<typeof Promotion>>();
const taskLogRef = ref<InstanceType<typeof TaskLog>>();
const scrcpyRef = ref<InstanceType<typeof ScrcpyAll>>();
const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: getFormOptions([], [], [], {
    handleReset: handleAccountReset,
  }),
  showSearchForm: true,
  gridOptions: {
    id: getAccountGridStorageId('all'),
    columns: useColumns(),
    checkboxConfig: {
      reserve: true,
      checkMethod: ({ row }: { row: AccountRow }) => !row?.isLock,
    },
    rowClassName: ({ row }: { row: AccountRow }) =>
      row?.isLock ? 'account-row-locked' : '',
    rowConfig: {
      keyField: 'id',
    },
    pagerConfig: {
      enabled: true,
      pageSize: 20,
      pageSizes: [10, 20, 50, 100],
      layouts: ['PrevPage', 'JumpNumber', 'NextPage', 'Sizes', 'Total'],
    },
    proxyConfig: {
      response: {
        result: 'items',
        total: 'total',
      },
      ajax: {
        query: async ({ page }, formValues: FormValues) => {
          const deepAccountId = noticeFilter.value?.accountId;
          const accountId = deepAccountId ?? matrixSelectAccountId.value ?? formValues.id;
          const requestBody = {
            ...formValues,
            id: noticeAccountIds.value.length ? undefined : accountId,
            ...(noticeAccountIds.value.length ? { accountIds: noticeAccountIds.value } : {}),
            ...(selectedAppIds.value.length
              ? { appIds: selectedAppIds.value }
              : {}),
            current: page.currentPage,
            size: page.pageSize,
          };
          const response: any = await getAccountPageApi(requestBody);
          const payload = response?.data || response || {};
          const items = (payload.records || []) as AccountRow[];
          if (deepAccountId != null && deepAccountId === noticeFilter.value?.accountId) {
            await gridApi.formApi.setValues({ id: deepAccountId });
            noticeFilter.value = null;
          }
          if (matrixSelectAccountId.value != null) {
            const selectId = matrixSelectAccountId.value;
            matrixSelectAccountId.value = undefined;
            void nextTick(() => {
              void gridApi.formApi?.setValues?.({ id: selectId });
              selectAccountRow(selectId, items);
            });
          }
          return {
            items,
            total: payload.total || 0,
          };
        },
      },
    },
    customConfig: { storage: true },
    toolbarConfig: {
      custom: true,
      refresh: true,
      resizable: true,
      search: true,
      zoom: true,
    },
  } as VxeTableGridOptions,
});



async function handleAccountReset() {
  await gridApi.formApi.resetForm();
  const values = await gridApi.formApi.getValues();
  gridApi.formApi.setLatestSubmissionValues?.(values as any);
  const hadPlatformFilter = selectedAppIds.value.length > 0;
  selectedAppIds.value = [];
  if (!hadPlatformFilter) await reloadList();
}

function applyFormOptions() {
  gridApi.setState({
    formOptions: getFormOptions(
      loginStatusOptions.value,
      fansMagnitudeOptions.value,
      suiteOptions.value,
      { handleReset: handleAccountReset },
    ),
  });
}

async function loadSuiteOptions() {
  try {
    const response: any = await getSuitePageApi({ current: 1, size: 10000 });
    const records = response?.data?.records ?? [];
    suiteOptions.value = Array.isArray(records) ? records : [];
  } catch {
    /* error toasted by interceptor */
  }
  applyFormOptions();
}

function syncDictOptions() {
  const dict = dictInfo.value as Record<string, DictNode>;
  loginStatusOptions.value = dict.LOGIN_STATUS?.children || [];
  fansMagnitudeOptions.value = dict.FANS_MAGNITUDE?.children || [];
  applyFormOptions();
}

async function loadTagOptions() {
  try {
    const res = await getAccountTagListApi({});
    const payload = res?.data || res || {};
    const rawList = payload.records || payload || [];
    fullTagListForEdit.value = rawList.map((item: any) => ({
      tagId: item.tagId || item.id,
      tagName: item.tagName || item.name,
    }));
    applyFormOptions();
  } catch {
    /* error toasted by interceptor */
  }
}

/** 账号字段空值兜底：null / 空串 / '-' / 数字 0 都视为未填写 */
function hasAccountValue(value: any) {
  const text = String(value ?? '').trim();
  return text !== '' && text !== '-' && text !== '0';
}

function hasAccountDevice(row: AccountRow) {
  return !!row.deviceIdx && row.deviceIdx !== '-';
}

function canAccountLogin(row: AccountRow) {
  return row.loginStatus !== 'LOGINED' && hasAccountDevice(row);
}

function formatterLoginStatus(row: AccountRow) {
  return (
    loginStatusOptions.value.find((item) => item.name === row.loginStatus)
      ?.content ||
    row.loginStatus ||
    ''
  );
}

function formatRiskLevel(level?: string): string {
  if (!level) return '';
  const children = (dictInfo.value as any)?.ACCOUNT_RISK_LEVEL?.children as
    | DictOption[]
    | undefined;
  const found = children?.find((i) => i.name === level);
  return found?.content ?? level;
}

function getRiskLevelColor(code?: string): string {
  if (!code) return '';
  const upper = code.toUpperCase();
  if (upper === 'HIGH') return 'var(--el-color-danger)';
  if (upper === 'MEDIUM' || upper === 'LOW') return 'var(--el-color-warning)';
  return '';
}

function parseBooleanLike(value: any) {
  if (typeof value === 'boolean') return value;
  if (typeof value === 'number') return value === 1;
  if (typeof value === 'string') {
    const normalized = value.trim().toLowerCase();
    return ['1', 'true', 'open', 'on', 'enable', 'enabled', 'normal'].includes(
      normalized,
    );
  }
  return false;
}

function getCollectSwitchValue(record: AccountRow) {
  return record?.collectionSwitch != null
    ? parseBooleanLike(record.collectionSwitch)
    : false;
}

function getSelectedRows() {
  const grid = (gridApi as any).grid;
  const current = (grid?.getCheckboxRecords?.() || []) as AccountRow[];
  const reserve = (grid?.getCheckboxReserveRecords?.() || []) as AccountRow[];
  const rows = [...reserve, ...current];
  const rowMap = new Map<number, AccountRow>();
  rows.forEach((row) => {
    if (row?.id) rowMap.set(row.id, row);
  });
  return [...rowMap.values()];
}

async function reloadList() {
  collectSwitchLoadingMap.value = {};
  await (gridApi.reload?.() || gridApi.query?.());
}

function selectAccountRow(accountId: number | string, rows?: AccountRow[]) {
  const grid = (gridApi as any).grid;
  if (!grid) return;
  const list =
    rows || (grid.getTableData?.()?.fullData as AccountRow[] | undefined) || [];
  const row = list.find(
    (item) => item.id == accountId || item.accountId == accountId,
  );
  if (!row || row.isLock) return;
  grid.clearCheckboxRow?.();
  grid.setCheckboxRow?.(row, true);
}

/** 矩阵点账号跳转：带账号 id 查询并勾选 */
function applyIncomingAccountFromMatrix() {
  const pending = scrcpyStore.consumePendingMatrixAccount();
  if (!pending?.accountId) return;
  matrixSelectAccountId.value = pending.accountId;
  void reloadList();
}

function importFn() {
  if (selectedAppIds.value.length !== 1) {
    ElMessage.warning($t('account.platform.selectOneForImport'));
    return;
  }
  importParams.value = {
    appId: selectedAppIds.value[0],
    appName:
      platforms.value.find((item) => `${item.id}` === selectedAppIds.value[0])
        ?.applicationName || route.meta?.title,
  };
  visibleImport.value = true;
}

async function viewUserInfo(row: AccountRow) {
  userInfoRef.value?.open(row);
}

async function edit(row?: AccountRow) {
  let params: Record<string, any> = {};
  if (row?.id) {
    const response: any = await getAccountManageDetailApi(row.id);
    params = response?.data || {};
  } else {
    if (selectedAppIds.value.length !== 1) {
      ElMessage.warning($t('account.platform.selectOneForAdd'));
      return;
    }
    params = {
      appId: selectedAppIds.value[0],
      appName:
        platforms.value.find((item) => `${item.id}` === selectedAppIds.value[0])
          ?.applicationName || route.meta?.title,
      loginStatus: 'NOT_LOGIN',
    };
  }
  ceModalRef.value?.open(params);
}

function planManageFn(row: AccountRow) {
  planManageRef.value?.open({ accountId: row.id });
}

function bindFn(row: AccountRow) {
  bindDeviceRef.value?.open({
    accountIds: [row.id],
    appAccount: row.appAccount,
    appId: row.appId || currentAppId.value,
  });
}

async function unbindFn(row: AccountRow) {
  await ElMessageBox.confirm(
    h('div', { class: 'account-msg-box-content' }, [
      h(
        'div',
        { class: 'account-msg-box-title' },
        $t('account.confirm.unbindTitle'),
      ),
      h('div', { class: 'account-msg-box-desc' }, [
        h(
          'div',
          `${$t('account.confirm.unbindDeviceIp')}${row.deviceIp ?? ''}`,
        ),
        h(
          'div',
          `${$t('account.confirm.unbindDeviceIdx')}${row.deviceIdx ?? ''}`,
        ),
        h('div', $t('account.confirm.unbindNotice')),
      ]),
    ]),
    '',
    accountMsgBoxOptions,
  );
  try {
    const response: any = await bindAccountApi({
      accountIds: [row.id],
      bind: 'UNBINDING',
      deviceId: row.deviceId,
      orgId: row.orgId,
    });
    ElMessage.success($t('common.operationSuccess'));
    await reloadList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function deleteByIds(accountIds: Array<number | string>) {
  try {
    await deleteAccountApi({ accountIds });
    ElMessage.success($t('common.operationSuccess'));
    return true;
  } catch {
    /* error toasted by interceptor */
    return false;
  }
}

/**
 * 删除二次确认：点击确认后不立即关闭弹窗，而是进入 loading 等待接口返回，
 * 成功才关闭；失败保持弹窗打开，便于重试或取消。
 * 返回值：删除成功关闭为 true，取消或删除失败为 false。
 */
function confirmDelete(
  message: ReturnType<typeof h>,
  onConfirm: () => Promise<boolean>,
) {
  let deleted = false;
  let pending = false;
  return ElMessageBox.confirm(message, '', {
    ...accountMsgBoxOptions,
    confirmButtonClass: 'el-button--danger',
    beforeClose: async (action, instance, done) => {
      // 请求进行中忽略重复确认与关闭操作
      if (pending) return;
      if (action !== 'confirm') {
        done();
        return;
      }
      pending = true;
      instance.confirmButtonLoading = true;
      instance.showCancelButton = false;
      const success = await onConfirm();
      pending = false;
      if (success) {
        // 接口成功即刻关闭弹窗，列表刷新在关闭后执行，避免刷新耗时影响关闭时机
        deleted = true;
        done();
        return;
      }
      instance.confirmButtonLoading = false;
      instance.showCancelButton = true;
    },
  })
    .then(() => deleted)
    .catch(() => false);
}

async function delFn(row: AccountRow) {
  const success = await confirmDelete(
    h('div', { class: 'account-msg-box-content' }, [
      h(
        'div',
        { class: 'account-msg-box-title' },
        $t('account.confirm.deleteTitle', { account: row.appAccount }),
      ),
      h(
        'div',
        { class: 'account-msg-box-desc' },
        $t('account.confirm.deleteNotice'),
      ),
    ]),
    () => deleteByIds([row.id]),
  );
  if (success) await reloadList();
}

async function delBatchFn() {
  const rows = getSelectedRows();
  if (!rows.length) {
    ElMessage.warning($t('account.warnings.selectAccountFirst'));
    return;
  }
  const success = await confirmDelete(
    h('div', { class: 'account-msg-box-content' }, [
      h(
        'div',
        { class: 'account-msg-box-title' },
        $t('account.confirm.batchDeleteTitle'),
      ),
      h(
        'div',
        { class: 'account-msg-box-desc' },
        $t('account.confirm.deleteNotice'),
      ),
    ]),
    () => deleteByIds(rows.map((item) => item.id)),
  );
  if (success) await reloadList();
}

async function handleMenuClick(
  record: AccountRow,
  mode: 'artificial' | 'auto',
) {
  if (!record.deviceId) return;
  const openRes: any = await accountDeviceOpenApi(record.deviceId);
  if (openRes?.code == null) return;
  if (mode === 'auto') {
    await againFn(record);
    return;
  }
  setEmbeddedScrcpyRow({ ...record, check: true });
}

async function handleMenuCopy(value: string) {
  try {
    if (navigator.clipboard) {
      await navigator.clipboard.writeText(value);
    }
    ElMessage.success($t('account.messages.copySuccess'));
  } catch {
    ElMessage.error($t('account.messages.copyError'));
  }
}

async function againFn(row: AccountRow) {
  await ElMessageBox.confirm(
    h(
      'div',
      { class: 'account-msg-box-title' },
      $t('account.confirm.loginTitle', { account: row.appAccount }),
    ),
    '',
    accountMsgBoxOptions,
  );
  try {
    const response: any = await reloginAccountApi(row.id);
    ElMessage.success($t('account.messages.loginInProgress'));
    await reloadList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function againBatchFn() {
  const rows = getSelectedRows();
  if (!rows.length) {
    ElMessage.warning($t('account.warnings.selectAccountFirst'));
    return;
  }
  if (!rows.every((item) => item.loginStatus !== 'LOGINED')) {
    ElMessage.warning($t('account.warnings.alreadyLoggedIn'));
    return;
  }
  const appAccountIds = rows.map((item) => item.id);
  await ElMessageBox.confirm(
    h(
      'div',
      { class: 'account-msg-box-title' },
      $t('account.confirm.batchLoginTitle', { count: appAccountIds.length }),
    ),
    '',
    accountMsgBoxOptions,
  );
  try {
    const response: any = await reloginBatchApi({ appAccountIds });
    ElMessage.success($t('account.messages.loginInProgress'));
    await reloadList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function handleCollectSwitchChange(checked: boolean, record: AccountRow) {
  const accountId = record?.id;
  if (!accountId) return;
  if (collectSwitchLoadingMap.value[accountId]) return;
  await ElMessageBox.confirm(
    h(
      'div',
      { class: 'account-msg-box-title' },
      checked
        ? $t('account.confirm.collectEnableTitle')
        : $t('account.confirm.collectDisableTitle'),
    ),
    '',
    accountMsgBoxOptions,
  );
  collectSwitchLoadingMap.value[accountId] = true;
  try {
    await collectionSwitchApi({ accountId, isOpen: checked });
    // 就地更新当前行，不刷新整表（刷新会丢勾选、滚动位置和筛选状态）
    if (record) record.collectionSwitch = checked;
    ElMessage.success($t('common.operationSuccess'));
  } finally {
    collectSwitchLoadingMap.value[accountId] = false;
  }
}

function setGroupingFn() {
  const rows = getSelectedRows();
  const accountIds = rows.map((item) => item.id);
  if (!accountIds.length) {
    ElMessage.warning($t('account.warnings.selectAccountFirst'));
    return;
  }
  setGroupingRef.value?.open({ accountIds, suiteOptions: suiteOptions.value });
}

async function onGroupingSuccess() {
  await reloadList();
  await loadSuiteOptions();
}

function assertSamePlatform(rows: any[]) {
  const appIds = new Set(
    rows
      .map((item) => item.appId ?? item.applicationId)
      .filter((id) => id !== null && id !== undefined && id !== '')
      .map((id) => String(id)),
  );
  if (appIds.size > 1) {
    ElMessage.warning('批量日程只能选择同一平台的账号，请先按平台筛选');
    return false;
  }
  return true;
}

function viewPromotion() {
  const selectedRows = getSelectedRows();
  if (!selectedRows.length) {
    ElMessage.warning($t('account.warnings.selectAccountFirst'));
    return;
  }
  if (!assertSamePlatform(selectedRows)) return;
  const bindRows = selectedRows.filter(
    (item) => item.deviceIdx && item.deviceIdx !== '-',
  );
  if (!bindRows.length) {
    ElMessage.warning($t('account.warnings.bindDeviceFirst'));
    return;
  }
  if (bindRows.length !== selectedRows.length) {
    ElMessageBox.confirm(
      h('div', { class: 'account-msg-box-content' }, [
        h(
          'div',
          { class: 'account-msg-box-title' },
          $t('account.confirm.unboundDeviceTitle'),
        ),
        h(
          'div',
          { class: 'account-msg-box-desc' },
          $t('account.confirm.unboundDeviceContent'),
        ),
      ]),
      '',
      {
        closeOnClickModal: false,
        showClose: false,
        type: 'warning',
        cancelButtonText: $t('common.cancel'),
        confirmButtonText: $t('common.confirm'),
      },
    )
      .then(() => {
        promotionRef.value?.open({
          accountIds: bindRows.map((item) => item.id),
          selectedRows: bindRows,
        });
      })
      .catch(() => {});
    return;
  }
  promotionRef.value?.open({
    accountIds: bindRows.map((item) => item.id),
    selectedRows: bindRows,
  });
}

/** 矩阵「下一步 → 日程看板」：打开与「日程设置」按钮相同的抽屉 */
async function applyIncomingFromMatrix() {
  if (scheduleIncomingBusy.value) return;
  /**
   * 一进来就把 pending 消费掉：
   * 原来是打开抽屉之后才清；中途提前 return（比如没查到绑定账号）时 pending 会一直留着，
   * 之后每次回到这个页面都会再查一遍接口。
   * 新标签页打开时 pinia 是空的，用 sessionStorage 交接的数据兜底。
   */
  const pending =
    scrcpyStore.consumePendingMatrixSchedule() ?? takeMatrixHandoff('schedule');
  if (!pending?.deviceIp && !pending?.accountIds?.length) return;

  scheduleIncomingBusy.value = true;
  try {
    const ips = (pending.deviceIp || '')
      .split(',')
      .map((ip) => ip.trim())
      .filter(Boolean);
    const accountIds = pending.accountIds || [];

    /**
     * 分两步拿要打开的账号行：
     * ① 矩阵已经算好的账号 id —— 一次批量查，不要一条一条查；
     * ② 这批账号没覆盖到的设备，再按 IP 补查
     *    （矩阵里设备账号可能为空/过期，所以 IP 兜底不能直接去掉）。
     */
    let records: AccountRow[] = [];
    if (accountIds.length > 0) {
      const byId: any = await getAccountPageApi({
        accountIds,
        appId: currentAppId.value,
        current: 1,
        size: Math.max(accountIds.length, 20),
      });
      records = (byId?.data?.records || []) as AccountRow[];
    }

    const coveredIps = new Set(
      records.map((row) => row.deviceIp).filter(Boolean),
    );
    const restIps = accountIds.length
      ? ips.filter((ip) => !coveredIps.has(ip))
      : ips;
    if (restIps.length > 0) {
      const byIp = await Promise.all(
        restIps.map(async (deviceIp) => {
          const response: any = await getAccountPageApi({
            appId: currentAppId.value,
            deviceIp,
            current: 1,
            size: 100,
          });
          return (response?.data?.records || []) as AccountRow[];
        }),
      );
      records = [...records, ...byIp.flat()];
    }

    const seen = new Set<string | number>();
    const bindRows = records.filter((row) => {
      if (!row.deviceIdx || row.deviceIdx === '-') return false;
      const key = row.id ?? row.accountId;
      if (key === undefined || key === null || key === '') return false;
      if (seen.has(key)) return false;
      seen.add(key);
      return true;
    });
    if (!bindRows.length) {
      ElMessage.warning($t('account.warnings.bindDeviceFirst'));
      return;
    }

    const foundIps = new Set(
      bindRows.map((row) => row.deviceIp).filter(Boolean),
    );
    const missingIps = ips.filter((ip) => !foundIps.has(ip));
    if (missingIps.length) {
      ElMessage.warning(
        `有 ${missingIps.length} 台设备未找到已绑定账号，已打开 ${bindRows.length} 台`,
      );
    }

    if (!assertSamePlatform(bindRows)) return;
    matrixReturnPath.value = pending.returnPath || '';
    await nextTick();
    promotionRef.value?.open({
      accountIds: bindRows.map((item) => item.id),
      selectedRows: bindRows,
    });
  } catch {
    ElMessage.warning($t('account.warnings.bindDeviceFirst'));
  } finally {
    scheduleIncomingBusy.value = false;
  }
}

function taskLog() {
  taskLogRef.value?.open();
}

function closeScrcpy() {
  scrcpyStore.clearActivityScrcpyContext();
}

async function setScropt(params: Record<string, any>) {
  await scrcpyRef.value?.scrcpyCustomizeFn?.(params.operation, params);
}

/** 对齐旧 Account provide：关机/开机/重启后更新投屏与勾选设备状态 */
function updateDetailStatus(params: Record<string, any>, res: unknown) {
  const operation = params?.operation;
  if (!operation) return;
  applyDeviceStatusAfterPowerOp(scrcpyStore.checkDeviceList, operation, res, {
    deviceIds: scrcpyStore.checkDeviceID,
    shouldUpdate: (el) => scrcpyStore.checkDeviceID.includes(el.deviceId),
  });
  if (scrcpyStore.scrcpyRows.length > 0) {
    applyDeviceStatusAfterPowerOp(scrcpyStore.scrcpyRows, operation, res);
  }
}

provide('updateDetailStatus', updateDetailStatus);

function parseGroups(groupData: any): string[] {
  if (Array.isArray(groupData)) return groupData;
  if (!groupData) return [];
  if (typeof groupData === 'string') {
    const regex = /([^(]+)\((\d+)\)/g;
    const groups: string[] = [];
    let match: RegExpExecArray | null;
    while ((match = regex.exec(groupData)) !== null) {
      groups.push(`${match?.[1]?.trim?.() || ''}(${match?.[2] || ''})`);
    }
    return groups;
  }
  return [];
}

function getCollectLoading(row: AccountRow) {
  return !!collectSwitchLoadingMap.value[row.id];
}

function onCollectSwitchChange(
  checked: string | number | boolean,
  row: AccountRow,
) {
  handleCollectSwitchChange(!!checked, row);
}

function handleGroupPopoverVisibleChange(record: AccountRow, visible: boolean) {
  groupPopoverAccountId.value = visible ? record.id : null;
}

function handleRemarkEdit(record: AccountRow) {
  editingRemarkId.value = record.id;
  editingRemarkValue.value = record.remark || '';
  originalRemarkValue.value = record.remark || '';
}

function handleRemarkCancel() {
  editingRemarkId.value = null;
  editingRemarkValue.value = '';
  originalRemarkValue.value = '';
}

async function handleRemarkSave(record: AccountRow) {
  if (editingRemarkValue.value !== originalRemarkValue.value) {
    try {
      const response: any = await updateAccountRemarkApi({
        accountId: record.id,
        remark: editingRemarkValue.value,
      });
      ElMessage.success($t('account.messages.remarkUpdated'));
      await reloadList();
    } catch {
      /* error toasted by interceptor */
    }
  }
  handleRemarkCancel();
}

function getLoginClass(status?: string) {
  if (status === 'LOGIN_FAILE') return 'LOGIN_FAILE';
  if (status === 'LOGINED') return 'LOGINED';
  if (status === 'BE_LOGIN') return 'BE_LOGIN';
  return '';
}

watch(
  dictInfo,
  () => {
    syncDictOptions();
  },
  { deep: true },
);

watch(
  selectedAppIds,
  async () => {
    // 先让平台选中态完成渲染并绘制一帧，再发起列表请求
    await nextTick();
    await new Promise<void>((resolve) => {
      requestAnimationFrame(() => resolve());
    });
    await reloadList();
  },
  { deep: true, flush: 'post' },
);

onMounted(async () => {
  await loadPlatforms();
  await loadTagOptions();
  syncDictOptions();
  await nextTick();
  void applyIncomingFromMatrix();
  applyIncomingAccountFromMatrix();
  await loadSuiteOptions();
});

/** KeepAlive 再次进入时打开日程设置 / 处理账号跳转 */
onActivated(() => {
  void applyIncomingFromMatrix();
  applyIncomingAccountFromMatrix();
});

watch(
  () => scrcpyStore.pendingMatrixAccount,
  (pending) => {
    if (!pending?.accountId) return;
    void nextTick(() => applyIncomingAccountFromMatrix());
  },
);

/** 矩阵入口打开的日程：点抽屉 X 后回到矩阵总览 */
watch(
  () => scrcpyStore.promotionDrawerActive,
  (active, wasActive) => {
    if (wasActive && !active && matrixReturnPath.value) {
      const path = matrixReturnPath.value;
      matrixReturnPath.value = '';
      router.replace(path);
    }
  },
);

function disposeAccountEmbeddedScrcpy() {
  scrcpyStore.dismissRouteEmbeddedScrcpy();
}

/** 离开账号页时关闭日程抽屉，避免菜单再进仍停在「详情」态 */
function resetAccountPromotionUi() {
  // 若正从矩阵带入待打开日程，不要清掉 pending
  if (scrcpyStore.pendingMatrixSchedule) return;
  // 从菜单离开账号页时不回跳矩阵
  matrixReturnPath.value = '';
  disposeAccountEmbeddedScrcpy();
  promotionRef.value?.close?.();
}

onBeforeUnmount(resetAccountPromotionUi);
onDeactivated(resetAccountPromotionUi);

watch(() => route.query.accountIds, () => {
  if (route.path === '/Account') void gridApi.query();
});

function clearNoticeAccountFilter() {
  const query = { ...route.query };
  delete query.accountIds;
  delete query.notice_id;
  void router.replace({ query });
}
</script>

<template>
  <Page auto-content-height class="account-page">
    <PlatformFilter v-model="selectedAppIds" :platforms="platforms" />
    <Grid :key="getAccountGridStorageId('all')">
      <template #toolbar-actions>
        <div class="toolbar-actions">
          <el-button v-if="noticeAccountIds.length" text @click="clearNoticeAccountFilter">
            {{ $t('notification.center.clearFilter') }}
          </el-button>
          <el-button type="primary" @click="edit()">{{
            $t('common.add')
          }}</el-button>
          <el-button type="primary" plain @click="againBatchFn">{{
            $t('common.batchLogin')
          }}</el-button>
          <el-button @click="importFn">{{ $t('common.import') }}</el-button>
          <el-button @click="setGroupingFn">{{
            $t('account.buttons.setGrouping')
          }}</el-button>
          <el-button @click="taskLog">{{
            $t('account.buttons.taskLog')
          }}</el-button>
          <el-button @click="viewPromotion">{{
            $t('account.buttons.schedule')
          }}</el-button>
          <!-- 危险操作单独成组，和常规操作之间留一道细分隔线 -->
          <span class="toolbar-sep" />
          <el-button type="danger" plain @click="delBatchFn">{{
            $t('common.batchDelete')
          }}</el-button>
        </div>
      </template>

      <template #platformName="{ row }">
        <div class="platform-cell">
          <span
            v-if="row.logoPath"
            class="platform-logo"
            :style="{
              backgroundImage: `url('${formatProcessUrl(row.logoPath)}')`,
            }"
          />
          <span class="platform-cell-name">{{ row.appName || '-' }}</span>
        </div>
      </template>

      <template #id="{ row }">
        <el-tooltip :content="row.id" placement="top">
          <span class="ellipsis-id">{{ row.id }}</span>
        </el-tooltip>
      </template>

      <template #accountPasswd="{ row }">
        <el-tooltip
          v-if="hasAccountValue(row.accountPasswd)"
          :content="$t('account.tooltips.clickToCopy')"
          placement="top"
        >
          <a
            href="javascript:;"
            class="fs-12"
            @click.prevent="handleMenuCopy(row.accountPasswd)"
          >
            ●●●●
          </a>
        </el-tooltip>
        <span v-else>-</span>
      </template>

      <template #emailPasswd="{ row }">
        <el-tooltip
          v-if="hasAccountValue(row.emailPasswd)"
          :content="$t('account.tooltips.clickToCopy')"
          placement="top"
        >
          <a
            href="javascript:;"
            class="fs-12"
            @click.prevent="handleMenuCopy(row.emailPasswd)"
          >
            ●●●●
          </a>
        </el-tooltip>
        <span v-else>-</span>
      </template>

      <template #emailAddr="{ row }">
        <el-tooltip
          v-if="hasAccountValue(row.emailAddr)"
          :content="$t('account.tooltips.clickToCopy')"
          placement="top"
        >
          <a
            href="javascript:;"
            class="email-copy-link"
            @click.prevent="handleMenuCopy(row.emailAddr)"
          >
            {{ row.emailAddr }}
          </a>
        </el-tooltip>
        <span v-else>-</span>
      </template>

      <template #safeEmailAddr="{ row }">
        <el-tooltip
          v-if="hasAccountValue(row.safeEmailAddr)"
          :content="$t('account.tooltips.clickToCopy')"
          placement="top"
        >
          <a
            href="javascript:;"
            class="email-copy-link"
            @click.prevent="handleMenuCopy(row.safeEmailAddr)"
          >
            {{ row.safeEmailAddr }}
          </a>
        </el-tooltip>
        <span v-else>-</span>
      </template>

      <template #safeEmailPasswd="{ row }">
        <el-tooltip
          v-if="hasAccountValue(row.safeEmailPasswd)"
          :content="$t('account.tooltips.clickToCopy')"
          placement="top"
        >
          <a
            href="javascript:;"
            class="fs-12"
            @click.prevent="handleMenuCopy(row.safeEmailPasswd)"
          >
            ●●●●
          </a>
        </el-tooltip>
        <span v-else>-</span>
      </template>

      <template #deviceIp="{ row }">
        <a
          v-if="row.deviceIp && row.deviceIp !== '-'"
          href="javascript:;"
          class="device-ip-link"
          @click.prevent="handleMenuClick(row, 'artificial')"
        >
          {{ row.deviceIp }}
        </a>
        <template v-else>-</template>
      </template>

      <!-- <template #suiteName="{ row }">
        <span>{{ row.suiteName || '-' }}</span>
      </template> -->

      <template #groupName="{ row }">
        <div class="group-cell-wrapper">
          <template v-if="parseGroups(row.groupName).length > 1">
            <span class="group-first">{{ parseGroups(row.groupName)[0] }}</span>
            <el-popover
              placement="right"
              trigger="click"
              :visible="groupPopoverAccountId === row.id"
              @update:visible="handleGroupPopoverVisibleChange(row, !!$event)"
            >
              <template #reference>
                <el-button link size="small">{{ $t('common.more') }}</el-button>
              </template>
              <div class="group-popover-content">
                <div class="group-list-header">
                  <span class="group-list-title">{{
                    $t('account.table.targetGroup')
                  }}</span>
                </div>
                <div class="group-list-items">
                  <div
                    v-for="(group, index) in parseGroups(row.groupName)"
                    :key="index"
                    class="group-item"
                  >
                    <span class="group-name">{{ group }}</span>
                  </div>
                </div>
              </div>
            </el-popover>
          </template>
          <template v-else-if="parseGroups(row.groupName).length === 1">
            <div class="ellipsis">{{ parseGroups(row.groupName)[0] }}</div>
          </template>
        </div>
      </template>

      <template #remark="{ row }">
        <div v-if="editingRemarkId === row.id" class="remark-edit-wrapper">
          <el-input
            v-model="editingRemarkValue"
            size="small"
            maxlength="50"
            @blur="handleRemarkSave(row)"
            @keyup.enter="handleRemarkSave(row)"
            @keyup.esc="handleRemarkCancel"
          />
        </div>
        <el-tooltip v-else :content="row.remark || ''" placement="top">
          <div class="remark-display" @dblclick="handleRemarkEdit(row)">
            {{ row.remark || '' }}
          </div>
        </el-tooltip>
      </template>

      <template #appAccount="{ row }">
        <div class="info-box">
          <div
            class="account-info align-center flex gap-1"
            @click="viewUserInfo(row)"
          >
            <div class="photo">
              <el-avatar
                :size="22"
                :src="accountRowAvatarSrc(row)"
                class="account-list-avatar"
              >
                <el-icon :size="14"><User /></el-icon>
              </el-avatar>
            </div>
            <el-tooltip :content="row.appAccount || ''" placement="top">
              <div class="account">{{ row.appAccount }}</div>
            </el-tooltip>
          </div>

          <el-tooltip
            :content="$t('account.tooltips.clickToCopy')"
            placement="top"
          >
            <el-button
              v-if="row.appAccount && row.appAccount !== '-'"
              link
              size="small"
              class="copy-btn"
              @click.stop="handleMenuCopy(row.appAccount)"
            >
              <svg
                xmlns="http://www.w3.org/2000/svg"
                width="14"
                height="14"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <rect x="9" y="9" width="13" height="13" rx="2" ry="2" />
                <path
                  d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"
                />
              </svg>
            </el-button>
          </el-tooltip>
        </div>
      </template>

      <template #loginStatus="{ row }">
        <span :class="getLoginClass(row.loginStatus)">
          <template v-if="row.loginStatus === 'LOGIN_FAILE'">
            <el-tooltip :content="row.failedReason || ''" placement="top">
              <span>{{ formatterLoginStatus(row) }}</span>
            </el-tooltip>
          </template>
          <template v-else>
            {{ formatterLoginStatus(row) }}
          </template>
        </span>
      </template>

      <template #collectionSwitch="{ row }">
        <el-switch
          :model-value="getCollectSwitchValue(row)"
          :loading="getCollectLoading(row)"
          @change="onCollectSwitchChange($event, row)"
        />
      </template>

      <template #riskLevel="{ row }">
        <span
          v-if="formatRiskLevel(row.riskLevel)"
          :style="{ color: getRiskLevelColor(row.riskLevel), fontWeight: 500 }"
        >
          {{ formatRiskLevel(row.riskLevel) }}
        </span>
        <span v-else>-</span>
      </template>

      <template #tags="{ row }">
        <TagCell
          :model-value="row.tags || []"
          :account-id="row.id"
          @update:model-value="(val: any) => (row.tags = val)"
        />
      </template>

      <template #action="{ row }">
        <div class="action-cell table-action-cell">
          <el-button link type="primary" @click="planManageFn(row)">{{
            $t('account.buttons.planManage')
          }}</el-button>
          <el-dropdown :disabled="!canAccountLogin(row)" trigger="click">
            <el-button
              link
              type="primary"
              class="account-login-dropdown-trigger"
              :disabled="!canAccountLogin(row)"
            >
              {{ $t('common.login') }}
              <el-icon class="account-login-dropdown-caret"
                ><ArrowDown
              /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item @click="handleMenuClick(row, 'auto')">{{
                  $t('common.autoLogin')
                }}</el-dropdown-item>
                <el-dropdown-item @click="handleMenuClick(row, 'artificial')">{{
                  $t('common.manualLogin')
                }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-button
            v-if="hasAccountDevice(row)"
            link
            type="warning"
            @click="unbindFn(row)"
          >
            {{ $t('common.unbind') }}
          </el-button>
          <el-button v-else link type="primary" @click="bindFn(row)">{{
            $t('common.bindDevice')
          }}</el-button>
          <el-button link type="primary" @click="edit(row)">{{
            $t('common.edit')
          }}</el-button>
          <el-button link type="danger" @click="delFn(row)">{{
            $t('common.delete')
          }}</el-button>
        </div>
      </template>
    </Grid>

    <ModelImport
      v-model="visibleImport"
      :params="importParams"
      @get-page-list="reloadList"
    />
    <CEModal ref="ceModalRef" @success="reloadList" />
    <BindDevice ref="bindDeviceRef" @success="reloadList" />
    <UserInfo ref="userInfoRef" @success="reloadList" />
    <PlanManage ref="planManageRef" @success="reloadList" />
    <SetGrouping ref="setGroupingRef" @success="onGroupingSuccess" />
    <Promotion ref="promotionRef" />
    <TaskLog ref="taskLogRef" />

    <LiteScreen
      v-if="scrcpyVisible && scrcpyStore.scrcpyRows[0] && resolveViewerKind(scrcpyStore.scrcpyRows[0] as any) !== 'vmaos'"
      :key="scrcpyStore.scrcpyRows[0]?.deviceId"
      :device="scrcpyStore.scrcpyRows[0]"
      start-large
      @large-close="scrcpyStore.clearActivityScrcpyContext()"
    />
    <div v-else-if="scrcpyVisible" id="scrcpy-overlay" class="scrcpy-overlay">
      <ScrcpyAll
        ref="scrcpyRef"
        :device="scrcpyStore.scrcpyRows[0]"
        :show-checkbox="false"
        :width-large="390"
        :show-live-manage="true"
        :show-refresh-code="!!scrcpyStore.scrcpyRows[0]?.twiceCheck"
        :show-operation-tab="true"
        :show-operating-placeholder="false"
        embedded-modal-mode
        teleport-to=".account-page"
      />
    </div>

    <UploadApk
      page-type="accountScrcpy"
      :visible="scrcpyStore.embeddedVisibleAPK"
      @close="scrcpyStore.closeEmbeddedModal('embeddedVisibleAPK')"
    />
    <ResolutionRatio
      page-type="accountScrcpy"
      :visible="scrcpyStore.embeddedVisibleResolutionRatio"
      @set-scropt="setScropt"
      @close="scrcpyStore.closeEmbeddedModal('embeddedVisibleResolutionRatio')"
    />
    <LocationForm
      page-type="accountScrcpy"
      :visible="scrcpyStore.embeddedVisibleLocationForm"
      @close="scrcpyStore.closeEmbeddedModal('embeddedVisibleLocationForm')"
    />
  </Page>
</template>

<style scoped>
.toolbar-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

/* 常规操作与「批量删除」之间的竖向分隔线 */
.toolbar-sep {
  width: 1px;
  height: 18px;
  margin: 0 4px;
  background: var(--line, var(--el-border-color-lighter));
}

.info-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--el-color-primary, #1890ff);
  cursor: pointer;
  gap: 6px;
}

.info-box:hover {
  text-decoration: underline;
}

/* 账号名过长时收缩并截断，避免把 copy-btn 挤出单元格可视区域 */
.account-info {
  min-width: 0;
}

.account {
  overflow: hidden;
  min-width: 0;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.photo {
  flex-shrink: 0;
}

.platform-cell {
  display: flex;
  gap: 6px;
  align-items: center;
  justify-content: flex-start;
}

.platform-cell-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.platform-logo {
  flex-shrink: 0;
  width: 20px;
  height: 20px;
  background-position: center;
  background-repeat: no-repeat;
  background-size: contain;
  border-radius: 4px;
}

.account-list-avatar :deep(.el-icon) {
  color: #fff;
}

.LOGIN_FAILE {
  color: #da1e28;
}

.LOGINED {
  color: #52c41a;
}

.BE_LOGIN {
  color: var(--el-color-primary, #1890ff);
}

.fs-12 {
  font-size: 12px;
}

.device-ip-link {
  color: var(--el-color-primary, #1890ff);
}

.device-ip-link:hover {
  text-decoration: underline;
}

.email-copy-link {
  color: var(--el-color-primary, #1890ff);
}

.email-copy-link:hover {
  text-decoration: underline;
}

.copy-btn {
  flex-shrink: 0;
  padding: 0 !important;
  color: #999;
}

.copy-btn:hover {
  color: var(--el-color-primary, #1890ff);
}

.ellipsis-id {
  display: inline-block;
  width: 80px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.group-cell-wrapper {
  display: flex;
  align-items: center;
  gap: 4px;
}

.group-first {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.remark-display {
  display: block;
  max-width: 200px;
  min-height: 24px;
  padding: 4px 8px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
}

.remark-display:hover {
  background-color: #f5f5f5;
}

.remark-edit-wrapper {
  width: 100%;
}

.action-cell {
  justify-content: center;
}

.account-login-dropdown-trigger {
  display: inline-flex;
  align-items: center;
  gap: 2px;
}

.account-login-dropdown-caret {
  font-size: 12px;
}

.group-popover-content .group-list-header {
  padding-bottom: 8px;
  margin-bottom: 8px;
  border-bottom: 1px solid #f0f0f0;
}

.group-popover-content .group-list-title {
  font-size: 14px;
  font-weight: 600;
}

.group-popover-content .group-item {
  padding: 6px 0;
  border-bottom: 1px solid #f5f5f5;
}

.group-popover-content .group-item:last-child {
  border-bottom: none;
}

/* 锁定行：整行置灰且不可点选（对齐旧项目 account-row-locked） */
:deep(tr.account-row-locked td.vxe-body--column) {
  background: #f5f5f5 !important;
  color: rgb(0 0 0 / 25%);
  pointer-events: none;
  cursor: not-allowed;
}

:deep(tr.account-row-locked .vxe-cell) {
  color: rgb(0 0 0 / 25%);
}

.toolbar-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.scrcpy-overlay {
  position: fixed;
  top: -999px;
  right: -999px;
  z-index: 1000;
  padding: 10px;
  /* background: var(--el-bg-color); */
  /* border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
  box-shadow: var(--el-box-shadow-light);*/
}

.scrcpy-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}
</style>

<style lang="less">
.account-msg-box-content .account-msg-box-title,
.account-msg-box-title {
  font-size: 16px;
  font-weight: 600;
  line-height: 1.5;
  color: rgb(0 0 0 / 85%);
}

.account-msg-box-content .account-msg-box-title {
  margin-bottom: 8px;
}

.account-msg-box-content .account-msg-box-desc {
  font-size: 14px;
  line-height: 1.8;
  color: rgb(0 0 0 / 65%);
  /* 文案内含 \n 换行（如删除提示按句分行） */
  white-space: pre-line;
}
</style>
