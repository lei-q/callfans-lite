import type {Dayjs} from 'dayjs';

// @ts-nocheck
import {
  computed,
  markRaw,
  nextTick,
  onActivated,
  onBeforeUnmount,
  onDeactivated,
  onMounted,
  reactive,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';

import dayjs from 'dayjs';
import { ElMessage, ElMessageBox } from 'element-plus';

import {
  accountExportApi,
  activityAccountListApi,
  activityAccountTotalApi,
  activityColumnConfigApi,
  activityCommunityListApi,
  activityCoolPageListApi,
  activityHotPostListApi,
  activityOtherListApi,
  addAppApi,
  addRemarkApi,
  analysisExportApi,
  analysisReportDownloadApi,
  communityAnalysisApi,
  coolExportApi,
  dataCenterLockApi,
  dataCenterUnlockApi,
  getAccountGroupInfoApi,
  getAnalysisMessageApi,
  getAnalysisSettingListApi,
  getCurrentAppApi,
  hotPostExportApi,
  otherExportApi,
  updateAnalysisAgentApi,
  getApplicationManagementUserMenuApi,
} from '#/api';
import { useDictStore } from '#/store';
import { useRouteEmbeddedScrcpyVisible } from '#/composables/useRouteEmbeddedScrcpyVisible';
import { downloadMd } from '#/utils/download-md';
import { applyDeviceStatusAfterPowerOp } from '#/utils/sync-device-power-status';

import { transformBackendConfig } from '../config/columnConfig';
import { isRowKeySelected } from './useElTableSelectionSync';

type TabItem = {
  isDynamic?: boolean;
  key: string;
  label: string;
  recordData?: Record<string, any>;
  tabType?: 'community' | 'normal';
};

type FilterState = {
  accountId: string;
  collectionTime: Dayjs | null;
  deviceIp: string;
  deviceNum: string;
  endTime: Dayjs | null;
  groupName?: string;
  highlight: string;
  rankCondition: null | number;
  startTime: Dayjs | null;
  suiteName: Array<number | string>;
  tag?: number | string;
};

const COOL_APP_ID = '1992837837820760066';

export function useActivityPage() {
  const dictStore = useDictStore();
  const { scrcpyStore, scrcpyVisible, setEmbeddedScrcpyRow } =
    useRouteEmbeddedScrcpyVisible();

  const loading = ref(false);
  const platforms = ref<any[]>([]);
  const currentPlatform = ref('');
  const currentTab = ref('account');
  const dynamicTabs = ref<TabItem[]>([]);
  const customizeConfig = ref<any[]>([]);
  const dynamicColumns = ref<any[]>([]);
  const deletedIds = ref<Array<number | string>>([]);
  const tableData = ref<any[]>([]);
  const selectedRowKeys = ref<Array<number | string>>([]);
  const sortFields = ref<Record<string, 'asc' | 'desc'>>({});
  /** 矩阵带入的设备；点「选中」后账号/热帖等 tab 请求带 deviceIds（热榜不参与） */
  const matrixDevices = ref<Array<{ deviceId: string; deviceIp?: string }>>([]);
  const matrixFilterActive = ref(false);

  const filters = reactive<FilterState>({
    accountId: '',
    collectionTime: null,
    deviceIp: '',
    deviceNum: '',
    endTime: null,
    groupName: undefined,
    highlight: '',
    rankCondition: null,
    startTime: null,
    suiteName: [],
    tag: undefined,
  });

  const pagination = reactive({
    current: 1,
    pageSize: 50,
    total: 0,
  });

  const totalStats = ref<Record<string, any>>({});
  const highlightConditions = ref<any[]>([]);
  const groupList = ref<any[]>([]);
  const groupListLoading = ref(false);
  const groupPopoverAccountId = ref<null | number | string>(null);

  const selectedFileContent = ref<any>(null);
  const selectedFileName = ref<null | string>(null);
  const markdownTitle = ref('');
  const markdownContent = ref('');
  const markdownLoading = ref(false);
  const currentMarkdownProcessId = ref<null | number | string>(null);
  const currentMarkdownReport = ref<null | number>(null);
  const currentMessageAnalysisId = ref<null | number | string>(null);
  const currentMessageGroupName = ref('');
  const messageContent = ref('');
  const messageLoading = ref(false);
  const contentType = ref<'message' | 'report'>('report');

  const refreshTimer = ref<null | number>(null);
  const filterSectionRef = ref<any>(null);
  const scrcpyRef = ref<any>(null);

  /** Tab/平台切换时丢弃晚到的列表与列配置响应，避免表格显示错 Tab 的数据 */
  const activityListRequestEpoch = ref(0);
  function bumpActivityListRequestEpoch() {
    activityListRequestEpoch.value += 1;
    return activityListRequestEpoch.value;
  }

  const agentSelectVisible = ref(false);
  const agentList = ref<any[]>([]);
  const selectedAgentId = ref<null | number | string>(null);
  const agentLoading = ref(false);
  const pendingAnalysisIds = ref<Array<number | string> | null>(null);
  const pendingIsMerge = ref(false);
  const pendingMergeData = ref<null | {
    agentId: number | string;
    analysisIds: Array<number | string>;
  }>(null);

  const mainTabs = computed<TabItem[]>(() => [
    { key: 'account', label: $t('activity.tabs.account') },
    { key: 'hotPost', label: $t('activity.tabs.hotPost') },
    { key: 'ANALYSIS', label: $t('activity.tabs.community') },
  ]);

  const allTabs = computed(() => {
    if (currentPlatform.value === COOL_APP_ID) {
      // 酷安：热榜 + 账号 + 热帖（均走通用链路），无社群、无动态下钻 Tab
      return [
        { key: 'account', label: $t('activity.tabs.account') },
        { key: 'hotPost', label: $t('activity.tabs.hotPost') },
        { key: 'hotRank', label: $t('activity.tabs.hotRank') },
      ];
    }
    return [...mainTabs.value, ...dynamicTabs.value];
  });

  const isDynamicTab = computed(() =>
    dynamicTabs.value.some((tab) => tab.key === currentTab.value),
  );
  const currentDynamicTab = computed(() =>
    dynamicTabs.value.find((tab) => tab.key === currentTab.value),
  );
  const isCommunityTab = computed(() => {
    if (currentTab.value === 'ANALYSIS') return true;
    return currentDynamicTab.value?.tabType === 'community';
  });
  const isCommunityDynamicTab = computed(
    () =>
      currentTab.value !== 'ANALYSIS' &&
      currentDynamicTab.value?.tabType === 'community',
  );
  const dictInfo = computed(() => dictStore.dictInfo || {});
  const mobileStatusDict = computed(
    () => dictInfo.value.MOBILE_STATUS?.children || [],
  );
  const mobileStatusLabelToCode = computed(() => {
    const map: Record<string, string> = {};
    (mobileStatusDict.value || []).forEach((item: any) => {
      if (!item) return;
      const code =
        typeof item.name === 'string' ? item.name.trim().toUpperCase() : '';
      const label = item.content || item.name || code;
      if (label) {
        map[label] = code || label;
      }
    });
    return map;
  });

  function buildFallbackColumns() {
  if (currentTab.value !== 'account') return [];
  return [
    {
      categoryKey: 'accountInfo',
      category: $t('activity.categories.accountInfo'),
      fields: [
        { key: 'accountId', label: $t('activity.account'), checked: true, width: 150 },
        { key: 'nickName', label: $t('activity.community.nickname'), checked: true, width: 130 },
        { key: 'deviceIp', label: $t('activity.community.device'), checked: true, width: 120 },
        { key: 'totalPosts', label: $t('activity.highlight.fields.totalPosts'), checked: true, width: 100 },
        { key: 'fans', label: $t('activity.highlight.fields.fans'), checked: true, width: 100 },
        { key: 'exposures', label: $t('activity.highlight.fields.exposures'), checked: true, width: 100 },
        { key: 'views', label: $t('activity.highlight.fields.views'), checked: true, width: 100 },
        { key: 'likes', label: $t('activity.highlight.fields.likes'), checked: true, width: 90 },
        { key: 'comments', label: $t('activity.highlight.fields.comments'), checked: true, width: 90 },
        { key: 'collects', label: $t('activity.highlight.fields.collects'), checked: true, width: 90 },
        { key: 'shares', label: $t('activity.highlight.fields.shares'), checked: true, width: 90 },
        { key: 'fansIncrements', label: $t('activity.highlight.fields.fansIncrements'), checked: true, width: 100 },
      ],
    },
  ];
}

const columns = computed(() =>
  generateColumns(
    dynamicColumns.value.length > 0
      ? dynamicColumns.value
      : buildFallbackColumns(),
  ),
);

  function resetReaderState() {
    selectedFileContent.value = null;
    selectedFileName.value = null;
    markdownTitle.value = '';
    markdownContent.value = '';
    markdownLoading.value = false;
    currentMarkdownProcessId.value = null;
    currentMarkdownReport.value = null;
    currentMessageAnalysisId.value = null;
    currentMessageGroupName.value = '';
    messageContent.value = '';
    messageLoading.value = false;
    contentType.value = 'report';
  }

  function resetFilters() {
    pagination.current = 1;
    filters.suiteName = [];
    filters.accountId = '';
    filters.deviceNum = '';
    filters.deviceIp = '';
    filters.startTime = null;
    filters.endTime = null;
    filters.highlight = '';
    filters.tag = undefined;
    filters.groupName = undefined;
    filters.collectionTime = null;
    filters.rankCondition = null;
    highlightConditions.value = [];
    filterSectionRef.value?.resetAllFilters?.();
  }

  function restoreTimeRangeFromTab(tab: TabItem | undefined) {
    const timeRangeData = tab?.recordData?.timeRangeData;
    if (!timeRangeData) return;
    const { startTime, endTime, timeRange: preset } = timeRangeData;
    if (startTime) filters.startTime = dayjs(startTime);
    if (endTime) filters.endTime = dayjs(endTime);
    if (preset != null && filterSectionRef.value) {
      filterSectionRef.value.timeRange = preset;
    }
  }

  function getCustomType() {
    // 酷安仅热榜使用专用 HOTLIST 配置；酷安热帖与其他平台一致走 HOTPOST
    if (currentPlatform.value === COOL_APP_ID && currentTab.value === 'hotRank')
      return 'HOTLIST';
    if (isDynamicTab.value && !isCommunityTab.value) return 'OTHER';
    if (isCommunityTab.value) return 'ANALYSIS';
    if (currentTab.value === 'account') return 'ACCOUNT';
    if (currentTab.value === 'hotPost') return 'HOTPOST';
    return 'OTHER';
  }

  function getApiMethod() {
    if (currentTab.value === 'account') return activityAccountListApi;
    if (currentTab.value === 'hotPost') return activityHotPostListApi;
    if (isCommunityTab.value) return activityCommunityListApi;
    return activityOtherListApi;
  }

  function getAccountId() {
    if (isDynamicTab.value && currentDynamicTab.value?.recordData?.accountId) {
      return currentDynamicTab.value.recordData.accountId;
    }
    return filters.accountId;
  }

  function getKeyField() {
    return currentTab.value === 'account' ? 'accountId' : 'id';
  }

  /** 只取当前页中选中且符合锁定状态的行，避免跨 Tab 残留勾选导致提交错 id */
  function resolveSelectedRowIds(expectedLocked: boolean) {
    const keyField = getKeyField();
    const selected = selectedRowKeys.value;
    return tableData.value
      .filter((item: any) => {
        const id = item[keyField];
        if (!isRowKeySelected(selected, id)) return false;
        return expectedLocked ? item.locked === true : !item.locked;
      })
      .map((item: any) => item[keyField]);
  }

  function buildLockUnlockParams(ids: Array<number | string>) {
    const params: Record<string, unknown> = {
      custom: getCustomType(),
      ids,
    };
    if (isDynamicTab.value && !isCommunityTab.value) {
      const accountId = getAccountId();
      if (!accountId) {
        throw new Error('MISSING_ACCOUNT_ID');
      }
      params.accountId = accountId;
    }
    return params;
  }

  function addDeletedIds(ids: Array<number | string>) {
    ids.forEach((id) => {
      if (id === undefined || id === null) return;
      if (!deletedIds.value.includes(id)) deletedIds.value.push(id);
    });
  }

  function buildRequestParams(
    passedDeletedIds: Array<number | string> | null = null,
  ) {
    const normalizeDate = (value: unknown, format = 'YYYY-MM-DD') => {
      if (!value) return undefined;
      if (dayjs.isDayjs(value)) return value.format(format);
      if (typeof value === 'string') {
        const trimmed = value.trim();
        if (!trimmed) return undefined;
        const parsed = dayjs(trimmed);
        return parsed.isValid() ? parsed.format(format) : trimmed;
      }
      const parsed = dayjs(value as any);
      return parsed.isValid() ? parsed.format(format) : undefined;
    };

    const idsToUse =
      passedDeletedIds === null
        ? deletedIds.value.length > 0
          ? deletedIds.value
          : null
        : passedDeletedIds;
    if (
      currentPlatform.value === COOL_APP_ID &&
      currentTab.value === 'hotRank'
    ) {
      const params: any = {
        appId: currentPlatform.value,
        author: filters.accountId || undefined,
        collectionTime: normalizeDate(filters.collectionTime, 'YYYY-MM-DD'),
        content: filters.highlight || undefined,
        current: pagination.current,
        hotRank: filters.rankCondition ?? undefined,
        size: pagination.pageSize,
        sortFields: sortFields.value,
      };
      if (idsToUse) params.deleteIds = idsToUse;
      attachMatrixDeviceIds(params);
      return params;
    }

    if (isCommunityTab.value) {
      const params: any = {
        accountName: getAccountId() || undefined,
        appId: currentPlatform.value,
        current: pagination.current,
        deviceInfo: filters.deviceIp || filters.deviceNum || undefined,
        endTime: normalizeDate(filters.endTime, 'YYYY-MM-DD HH:mm:ss'),
        groupName: filters.groupName || undefined,
        size: pagination.pageSize,
        sortFields: sortFields.value,
        startTime: normalizeDate(filters.startTime, 'YYYY-MM-DD HH:mm:ss'),
        suiteIds: filters.suiteName?.length ? filters.suiteName : undefined,
        tag: filters.tag || undefined,
      };
      if (idsToUse) params.deleteIds = idsToUse;
      attachMatrixDeviceIds(params);
      return params;
    }

    const params: any = {
      accountId: getAccountId() || undefined,
      appId: currentPlatform.value,
      current: pagination.current,
      deviceNum: filters.deviceNum || undefined,
      endTime: normalizeDate(filters.endTime, 'YYYY-MM-DD HH:mm:ss'),
      size: pagination.pageSize,
      sortFields: sortFields.value,
      startTime: normalizeDate(filters.startTime, 'YYYY-MM-DD HH:mm:ss'),
      suiteName: filters.suiteName?.join(',') || undefined,
    };
    if (idsToUse) params.deleteIds = idsToUse;
    attachMatrixDeviceIds(params);
    return params;
  }

  function attachMatrixDeviceIds(params: Record<string, unknown>) {
    // 热榜不按矩阵带入设备筛选
    if (currentTab.value === 'hotRank') return;
    if (!matrixFilterActive.value || !matrixDevices.value.length) return;
    params.deviceIds = matrixDevices.value
      .map((d) => d.deviceId)
      .filter(Boolean);
  }

  function getSortOrder(order: 'ascending' | 'descending' | null) {
    if (order === 'ascending') return 'asc';
    if (order === 'descending') return 'desc';
    return undefined;
  }

  function hasMobileStatusCode(code: string) {
    if (!code) return false;
    const target = (mobileStatusDict.value || []).find(
      (item: any) =>
        (typeof item?.name === 'string'
          ? item.name.trim().toUpperCase()
          : '') === code,
    );
    return !!target;
  }

  function getMobileStatusLabel(code: string) {
    if (!code) return '';
    const target = (mobileStatusDict.value || []).find(
      (item: any) =>
        (typeof item?.name === 'string'
          ? item.name.trim().toUpperCase()
          : '') === code,
    );
    if (target) {
      return target.content || target.name || '';
    }
    return '';
  }

  function normalizeDeviceStatusCode(status: unknown) {
    if (status === undefined || status === null) return '';
    const str = String(status).trim();
    if (!str) return '';
    const upper = str.toUpperCase();
    if (hasMobileStatusCode(upper)) return upper;
    if (mobileStatusLabelToCode.value[str])
      return mobileStatusLabelToCode.value[str];
    return upper;
  }

  function processTableData(records: any[]) {
    const keyField = getKeyField();
    const filteredRecords = records.filter((item: any) => {
      const itemKey = item[keyField];
      return !deletedIds.value.includes(itemKey);
    });

    return filteredRecords.map((item: any) => {
      const statusSource = item.deviceStatus;
      const statusCode = normalizeDeviceStatusCode(statusSource);
      const statusLabel =
        getMobileStatusLabel(statusCode) ||
        (typeof statusSource === 'string' ? statusSource : '');
      return {
        ...item,
        _deviceStatusRaw: statusSource,
        _deviceStatusCode: statusCode || '',
        deviceStatus: statusLabel || item.deviceStatus,
        status: statusLabel || item.status,
      };
    });
  }

  function clearRefreshTimer() {
    if (refreshTimer.value) {
      window.clearInterval(refreshTimer.value);
      refreshTimer.value = null;
    }
  }

  function checkAndStartRefreshTimer() {
    if (!isCommunityTab.value) {
      clearRefreshTimer();
      return;
    }
    const hasInProgress = tableData.value.some(
      (item) => item.analysisStatus === 'IN_PROGRESS',
    );
    if (!hasInProgress) {
      clearRefreshTimer();
      return;
    }
    if (!refreshTimer.value) {
      refreshTimer.value = window.setInterval(() => {
        if (!loading.value) loadData();
      }, 20_000);
    }
  }

  async function loadPlatforms() {
    try {
      const res: any = await getApplicationManagementUserMenuApi({
        applicationStatus: 0,
        current: 1,
        size: 1000,
      });
      platforms.value = res?.data?.records || [];
    } catch {
      platforms.value = [];
    }
  }

  async function loadCustomizeConfig(epoch?: number) {
    try {
      const res: any = await activityColumnConfigApi({
        appId: currentPlatform.value,
        custom: getCustomType(),
      });
      if (epoch !== undefined && epoch !== activityListRequestEpoch.value) {
        return;
      }
      const transformed = transformBackendConfig(res?.data || {});
      customizeConfig.value = transformed;
      dynamicColumns.value = transformed;
    } catch {
      if (epoch !== undefined && epoch !== activityListRequestEpoch.value) {
        return;
      }
      customizeConfig.value = [];
      dynamicColumns.value = [];
    }
  }

  async function loadData(epoch?: number) {
    if (!currentPlatform.value) return;
    const token = epoch === undefined ? bumpActivityListRequestEpoch() : epoch;
    loading.value = true;
    try {
      const params = buildRequestParams();
      const api =
        currentPlatform.value === COOL_APP_ID && currentTab.value === 'hotRank'
          ? activityCoolPageListApi
          : getApiMethod();
      const res: any = await api(params);
      if (token !== activityListRequestEpoch.value) {
        return;
      }
      const records = res?.data?.records || [];
      tableData.value = isCommunityTab.value
        ? records
        : processTableData(records);
      pagination.total = res?.data?.total ?? 0;
    } catch {
      if (token !== activityListRequestEpoch.value) {
        return;
      }
      tableData.value = [];
      pagination.total = 0;
    } finally {
      if (token === activityListRequestEpoch.value) {
        loading.value = false;
        checkAndStartRefreshTimer();
      }
    }
  }

  async function loadTotalStats() {
    if (isCommunityTab.value || selectedRowKeys.value.length === 0) {
      totalStats.value = {};
      return;
    }
    try {
      const custom = isDynamicTab.value
        ? 'OTHER'
        : currentTab.value === 'account'
          ? 'ACCOUNT'
          : 'HOTPOST';
      const res: any = await activityAccountTotalApi({
        accountIds: selectedRowKeys.value,
        appId: currentPlatform.value,
        custom,
        endTime: filters.endTime?.format('YYYY-MM-DD HH:mm:ss'),
        startTime: filters.startTime?.format('YYYY-MM-DD HH:mm:ss'),
      });
      const data = res?.data || {};
      if (isDynamicTab.value) {
        totalStats.value = {
          totalNotes: data.totalNotes || 0,
          viewCount: data.totalViews || 0,
          likeCount: data.totalLikes || 0,
          commentCount: data.totalComments || 0,
          collectCount: data.totalCollects || 0,
          shareCount: data.totalShares || 0,
          followerGrowth: data.totalFansIncrement || 0,
          totalInteraction: data.totalInteractions || 0,
          exposureCount: data.totalExposures || 0,
        };
      } else if (currentTab.value === 'account') {
        totalStats.value = {
          totalNotes: data.totalAccounts || 0,
          totalPosts: data.totalPosts || 0,
          followCount: data.totalFollowers || 0,
          fanCount: data.totalFans || 0,
          fanIncrement: data.totalFansIncrement || 0,
          likesAndCollections: data.totalLikesAndCollect || 0,
          totalInteractions: data.totalInteractions || 0,
          activeDuration: data.totalActives || 0,
          accumulatedPosts: data.totalPostsIncrement || 0,
          accumulatedComments: data.totalCommentsIncrement || 0,
          accumulatedFollows: data.totalFollowersIncrement || 0,
          totalPlatformPosts: data.totalPlatformPosts || 0,
        };
      } else {
        totalStats.value = {
          totalNotes: data.totalNotes || 0,
          exposureCount: data.totalExposures || 0,
          viewCount: data.totalViews || 0,
          likeCount: data.totalLikes || 0,
          commentCount: data.totalComments || 0,
          collectCount: data.totalCollects || 0,
          shareCount: data.totalShares || 0,
          followerGrowth: data.totalFansIncrement || 0,
          totalInteraction: data.totalInteractions || 0,
          totalFans: data.totalFans || 0,
        };
      }
    } catch {
      totalStats.value = {};
    }
  }

  async function findPlatformWithData() {
    for (const platform of platforms.value) {
      const appId = `${platform?.id ?? ''}`;
      if (!appId || appId === currentPlatform.value) continue;
      try {
        const isCoolApp = appId === COOL_APP_ID;
        const endTime = dayjs();
        const params: Record<string, unknown> = {
          appId,
          current: 1,
          size: 1,
        };
        if (!isCoolApp) {
          params.endTime = endTime.format('YYYY-MM-DD HH:mm:ss');
          params.startTime = endTime
            .subtract(24, 'hour')
            .format('YYYY-MM-DD HH:mm:ss');
        }
        const api = isCoolApp
          ? activityCoolPageListApi
          : activityAccountListApi;
        const res: any = await api(params);
        if ((res?.data?.records || []).length > 0) {
          return {
            appId,
            tab: isCoolApp ? 'hotRank' : 'account',
          };
        }
      } catch {
        // 探测失败直接跳过，不影响首屏
      }
    }
    return null;
  }

  async function initPage() {
    await loadPlatforms();
    try {
      const appRes: any = await getCurrentAppApi();
      currentPlatform.value = `${appRes?.data?.appId ?? platforms.value[0]?.id ?? ''}`;
    } catch {
      currentPlatform.value = `${platforms.value[0]?.id ?? ''}`;
    }
    if (!currentPlatform.value) return;
    if (currentPlatform.value === COOL_APP_ID) currentTab.value = 'hotRank';
    applyIncomingFromMatrix();
    const epoch = bumpActivityListRequestEpoch();
    await loadCustomizeConfig(epoch);
    await loadData(epoch);

    // 首屏平台没有数据时，自动切到第一个有数据的账号平台，避免只看到空表。
    if (
      currentTab.value === 'account' &&
      tableData.value.length === 0 &&
      platforms.value.length > 1
    ) {
      const platformWithData = await findPlatformWithData();
      if (platformWithData) {
        currentPlatform.value = platformWithData.appId;
        currentTab.value = platformWithData.tab;
        dynamicColumns.value = [];
        totalStats.value = {};
        pagination.current = 1;
        const nextEpoch = bumpActivityListRequestEpoch();
        await loadCustomizeConfig(nextEpoch);
        await loadData(nextEpoch);
      }
    }
  }

  function applyIncomingFromMatrix() {
    const pending = scrcpyStore.consumePendingMatrixDataCenter();
    if (!pending?.devices?.length) return;
    matrixDevices.value = pending.devices;
    matrixFilterActive.value = false;
  }

  function handleSelectMatrixDevices() {
    if (!matrixDevices.value.length) return;
    matrixFilterActive.value = !matrixFilterActive.value;
    pagination.current = 1;
    void loadData();
  }

  function clearMatrixDevices() {
    matrixDevices.value = [];
    if (matrixFilterActive.value) {
      matrixFilterActive.value = false;
      pagination.current = 1;
      void loadData();
    }
  }

  async function changePlatform(platformId: string) {
    clearRefreshTimer();
    currentPlatform.value = platformId;
    tableData.value = [];
    dynamicColumns.value = [];
    totalStats.value = {};
    deletedIds.value = [];
    await addAppApi({ appId: platformId }).catch(() => null);
    currentTab.value = platformId === COOL_APP_ID ? 'hotRank' : 'account';
    dynamicTabs.value = [];
    selectedRowKeys.value = [];
    sortFields.value = {};
    resetFilters();
    resetReaderState();
    const epoch = bumpActivityListRequestEpoch();
    await loadCustomizeConfig(epoch);
    await loadData(epoch);
  }

  async function changeTab(tabKey: string) {
    clearRefreshTimer();
    currentTab.value = tabKey;
    tableData.value = [];
    dynamicColumns.value = [];
    totalStats.value = {};
    deletedIds.value = [];
    selectedRowKeys.value = [];
    sortFields.value = {};
    resetReaderState();

    const dynamicTab = dynamicTabs.value.find((tab) => tab.key === tabKey);
    if (dynamicTab?.tabType === 'community') {
      resetFilters();
      restoreTimeRangeFromTab(dynamicTab);
      if (dynamicTab.recordData) {
        filters.deviceIp = dynamicTab.recordData.deviceIp || '';
        filters.groupName = dynamicTab.recordData.groupName || '';
      }
      pagination.current = 1;
    } else if (dynamicTab) {
      resetFilters();
      restoreTimeRangeFromTab(dynamicTab);
      pagination.current = 1;
    } else {
      resetFilters();
      if (tabKey === 'ANALYSIS') {
        filters.groupName = undefined;
        filters.tag = undefined;
      }
    }

    const epoch = bumpActivityListRequestEpoch();
    await loadCustomizeConfig(epoch);
    await loadData(epoch);
  }

  async function closeTab(tabKey: string) {
    dynamicTabs.value = dynamicTabs.value.filter((tab) => tab.key !== tabKey);
    if (currentTab.value === tabKey) {
      await changeTab(allTabs.value[0]?.key || 'account');
    }
  }

  async function handleSearch() {
    clearRefreshTimer();
    deletedIds.value = [];
    selectedRowKeys.value = [];
    totalStats.value = {};
    pagination.current = 1;
    const epoch = bumpActivityListRequestEpoch();
    await loadData(epoch);
  }

  async function handleTableChange(payload: {
    page?: number;
    pageSize?: number;
    prop?: string;
    sortOrder?: 'ascending' | 'descending' | null;
  }) {
    pagination.current = payload.page || pagination.current;
    pagination.pageSize = payload.pageSize || pagination.pageSize;
    if (payload.prop) {
      const sort = getSortOrder(payload.sortOrder || null);
      sortFields.value = sort ? { [payload.prop]: sort } : {};
    } else {
      sortFields.value = {};
    }
    const epoch = bumpActivityListRequestEpoch();
    await loadData(epoch);
    await loadTotalStats();
  }

  async function handleLock() {
    if (selectedRowKeys.value.length === 0) {
      ElMessage.warning($t('activity.messages.pleaseSelectData'));
      return;
    }
    const ids = resolveSelectedRowIds(false);
    if (ids.length === 0) {
      ElMessage.warning($t('activity.messages.pleaseSelectData'));
      return;
    }
    try {
      const res: any = await dataCenterLockApi(buildLockUnlockParams(ids));
      selectedRowKeys.value = [];
      await loadData();
      ElMessage.success(
        $t('activity.messages.lockSuccess', {
          count: ids.length,
        }),
      );
    } catch (error: any) {
      if (error?.message === 'MISSING_ACCOUNT_ID') {
        ElMessage.warning($t('activity.messages.selectAccount'));
        return;
      }
      ElMessage.error($t('activity.messages.lockFailed'));
    }
  }

  async function handleUnlock() {
    if (selectedRowKeys.value.length === 0) {
      ElMessage.warning($t('activity.messages.pleaseSelectData'));
      return;
    }
    const ids = resolveSelectedRowIds(true);
    if (ids.length === 0) {
      ElMessage.warning($t('activity.messages.pleaseSelectData'));
      return;
    }
    try {
      const res: any = await dataCenterUnlockApi(buildLockUnlockParams(ids));
      selectedRowKeys.value = [];
      await loadData();
      ElMessage.success(
        $t('activity.messages.unlockSuccess', {
          count: ids.length,
        }),
      );
    } catch (error: any) {
      if (error?.message === 'MISSING_ACCOUNT_ID') {
        ElMessage.warning($t('activity.messages.selectAccount'));
        return;
      }
      ElMessage.error($t('activity.messages.unlockFailed'));
    }
  }

  async function handleDelete() {
    if (selectedRowKeys.value.length === 0) {
      ElMessage.warning($t('activity.messages.pleaseSelectData'));
      return;
    }
    const keyField = getKeyField();
    const lockedRecords = tableData.value.filter(
      (item: any) =>
        item.locked === true && selectedRowKeys.value.includes(item[keyField]),
    );
    if (lockedRecords.length > 0) {
      ElMessage.warning($t('activity.messages.deleteLockedWarning'));
      return;
    }
    await ElMessageBox.confirm(
      $t('activity.confirm.deleteContent', {
        count: selectedRowKeys.value.length,
      }),
      $t('activity.confirm.deleteTitle'),
      { type: 'warning' },
    );
    const deleteCount = selectedRowKeys.value.length;
    const ids = [...selectedRowKeys.value];
    const allDeleted = [...deletedIds.value, ...ids];
    addDeletedIds(ids);
    pagination.current = 1;
    try {
      const params = buildRequestParams(allDeleted);
      const api =
        currentPlatform.value === COOL_APP_ID && currentTab.value === 'hotRank'
          ? activityCoolPageListApi
          : getApiMethod();
      const res: any = await api(params);
      const records = res?.data?.records || [];
      const total = res?.data?.total ?? 0;
      if (isCommunityTab.value) {
        // 本地兜底过滤，避免后端未按 deleteIds 过滤
        tableData.value = records.filter(
          (item: any) => !deletedIds.value.includes(item[keyField]),
        );
      } else {
        tableData.value = processTableData(records);
      }
      pagination.total = total;
      selectedRowKeys.value = [];
      ElMessage.success(
        $t('activity.messages.deleteSuccess', { count: deleteCount }),
      );
      await loadTotalStats();
    } catch {
      ElMessage.error($t('activity.messages.deleteFailed'));
    }
  }

  async function handleExport() {
    if (selectedRowKeys.value.length === 0) {
      ElMessage.warning($t('activity.messages.pleaseSelectData'));
      return;
    }
    await filterSectionRef.value?.closeAndSave?.();
    let api: (data: Record<string, unknown>) => Promise<unknown> =
      otherExportApi;
    const params: Record<string, unknown> = { appId: currentPlatform.value };
    let fileNameBase = $t('activity.export.otherFileName');
    if (isCommunityTab.value) {
      api = analysisExportApi;
      params.analysisIds = selectedRowKeys.value;
      fileNameBase = $t('activity.export.communityFileName');
    } else if (
      currentPlatform.value === COOL_APP_ID &&
      currentTab.value === 'hotRank'
    ) {
      api = coolExportApi;
      params.ids = selectedRowKeys.value;
      fileNameBase = $t('activity.export.coolFileName');
    } else if (currentTab.value === 'account') {
      api = accountExportApi;
      params.accountIds = selectedRowKeys.value;
      fileNameBase = $t('activity.export.accountFileName');
    } else if (currentTab.value === 'hotPost') {
      api = hotPostExportApi;
      params.ids = selectedRowKeys.value;
      fileNameBase = $t('activity.export.hotPostFileName');
    } else {
      api = otherExportApi;
      params.ids = selectedRowKeys.value;
      fileNameBase = $t('activity.export.otherFileName');
    }
    try {
      const res: any = await api(params);

      const rawData = res && (res.data === undefined ? res : res.data);
      const blobData =
        rawData instanceof Blob
          ? rawData
          : rawData instanceof ArrayBuffer
            ? new Blob([rawData])
            : ArrayBuffer.isView(rawData)
              ? new Blob([rawData.buffer as ArrayBuffer])
              : null;
      if (!blobData) {
        ElMessage.error($t('activity.messages.exportFailed'));
        return;
      }

      const timestamp = dayjs().format('YYYYMMDD_HHmmss');
      const fileExtension = isCommunityTab.value ? '.zip' : '.csv';
      const downloadFileName =
        fileNameBase && String(fileNameBase).trim()
          ? `${fileNameBase}_${timestamp}${fileExtension}`
          : `export_${timestamp}${fileExtension}`;

      const url = URL.createObjectURL(blobData);
      const link = document.createElement('a');
      link.href = url;
      link.download = downloadFileName;
      document.body.append(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(url);
      ElMessage.success($t('activity.messages.exportSuccess'));
    } catch {
      ElMessage.error($t('activity.messages.exportFailed'));
    }
  }

  async function handleViewMessage(record: Record<string, any>) {
    contentType.value = 'message';
    messageLoading.value = true;
    messageContent.value = '';
    currentMessageAnalysisId.value = record.id;
    currentMessageGroupName.value = record.groupName || '';
    markdownTitle.value = '';
    markdownContent.value = '';
    try {
      const res: any = await getAnalysisMessageApi(record.id);
      const content = `${res?.data ?? ''}`.replaceAll(/\r\n|\n|\r/g, '<br>');
      messageContent.value = content || '-';
    } catch {
      messageContent.value = '-';
    } finally {
      messageLoading.value = false;
    }
  }

  function handleShowMarkdownLoading() {
    contentType.value = 'report';
    markdownLoading.value = true;
    markdownContent.value = '';
    markdownTitle.value = '';
  }

  function handleShowMarkdown(payload: {
    content?: string;
    groupName?: string;
    processId?: number | string;
    report?: number;
    title?: string;
  }) {
    contentType.value = 'report';
    markdownLoading.value = false;
    markdownTitle.value = payload.title || '';
    markdownContent.value = payload.content || '';
    currentMarkdownProcessId.value = payload.processId ?? null;
    currentMarkdownReport.value = payload.report ?? null;
  }

  async function handleCommunityDownload() {
    const isMessage = contentType.value === 'message';
    const processId = isMessage
      ? currentMessageAnalysisId.value
      : currentMarkdownProcessId.value;
    const reportParam = isMessage ? 3 : currentMarkdownReport.value;
  if (processId == null || reportParam == null) return;

    try {
      const res: any = await analysisReportDownloadApi(processId, reportParam);
      const group = currentMessageGroupName.value;
      const suffix =
        reportParam === 1
          ? $t('activity.community.analysisReport')
          : $t('activity.community.inferenceProcess');
      const rawName = isMessage
        ? `消息${group ? `_${group}` : ''}_${dayjs().format('YYYY-MM-DD HH_mm_ss')}`
        : (markdownTitle.value
          ? `${markdownTitle.value}_${suffix}`
          : suffix);
      const ok = downloadMd(
        res?.data ?? res,
        `${rawName.replaceAll(/[/\\?%*:|"<>]/g, '_')}.md`,
      );
      ElMessage[ok ? 'success' : 'error'](
        $t(
          ok
            ? 'activity.messages.downloadSuccess'
            : 'activity.messages.downloadFailed',
        ),
      );
    } catch (error: any) {
      ElMessage.error(error?.msg || $t('activity.messages.downloadFailed'));
    }
  }

  function getRecordsWithoutAgent() {
    return selectedRowKeys.value
      .map((id) => tableData.value.find((item) => item.id === id))
      .filter((row) => row && !row.analysisAgent && !row._agentId);
  }

  async function openAgentModal() {
    agentSelectVisible.value = true;
    selectedAgentId.value = null;
    agentLoading.value = true;
    try {
      const res: any = await getAnalysisSettingListApi();
      agentList.value = res?.data ?? [];
    } catch {
      agentList.value = [];
    } finally {
      agentLoading.value = false;
    }
  }

  async function executeAnalysis() {
    loading.value = true;
    try {
      const res: any = await communityAnalysisApi({
        analysisIds: selectedRowKeys.value,
        appId: currentPlatform.value,
      });
      ElMessage.success($t('activity.messages.analysisSuccess'));
      selectedRowKeys.value = [];
      await loadData();
    } catch {
      // 业务错误由 request 拦截器 toast；网络异常同理
    } finally {
      loading.value = false;
    }
  }

  async function handleCommunityAnalysis(isMerge = false) {
    if (selectedRowKeys.value.length === 0) {
      ElMessage.warning($t('activity.messages.pleaseSelectRecords'));
      return;
    }
    if (isMerge) {
      if (pendingMergeData.value) {
        loading.value = true;
        try {
          const res: any = await communityAnalysisApi({
            agentId: pendingMergeData.value.agentId,
            analysisIds: pendingMergeData.value.analysisIds,
            appId: currentPlatform.value,
          });
          pendingMergeData.value = null;
          ElMessage.success($t('activity.messages.mergeAnalysisSuccess'));
          await loadData();
          selectedRowKeys.value = [];
        } catch {
          // 业务错误由 request 拦截器 toast
        } finally {
          loading.value = false;
        }
        return;
      }
      pendingIsMerge.value = true;
      pendingAnalysisIds.value = [...selectedRowKeys.value];
      await openAgentModal();
      return;
    }
    const noAgent = getRecordsWithoutAgent();
    if (noAgent.length > 0) {
      pendingIsMerge.value = false;
      pendingAnalysisIds.value = [...selectedRowKeys.value];
      await openAgentModal();
      return;
    }
    await executeAnalysis();
  }

  function handleAgentSelectCancel() {
    agentSelectVisible.value = false;
    selectedAgentId.value = null;
    pendingAnalysisIds.value = null;
    pendingIsMerge.value = false;
  }

  async function handleAgentSelectConfirm() {
    if (!selectedAgentId.value) {
      ElMessage.warning($t('activity.community.selectAgentFirst'));
      return;
    }
    if (!pendingAnalysisIds.value?.length) {
      handleAgentSelectCancel();
      return;
    }
    if (pendingIsMerge.value) {
      pendingMergeData.value = {
        agentId: selectedAgentId.value,
        analysisIds: [...pendingAnalysisIds.value],
      };
      handleAgentSelectCancel();
      return;
    }

    try {
      for (const id of pendingAnalysisIds.value) {
        const row = tableData.value.find((item) => item.id === id);
        if (!row) continue;
        row._agentId = selectedAgentId.value;
        row._agentUpdated = true;
        const selected = agentList.value.find(
          (item) => item.id === selectedAgentId.value,
        );
        row.analysisAgent = selected?.settingName || row.analysisAgent;
        await updateAnalysisAgentApi({
          analysisId: row.id,
          settingId: selectedAgentId.value,
        });
      }
      handleAgentSelectCancel();
      await executeAnalysis();
    } catch { /* error toasted by interceptor */ }
  }

  async function handleGroupCountClick(record: Record<string, any>) {
    groupPopoverAccountId.value = record.accountId;
    groupListLoading.value = true;
    try {
      const res: any = await getAccountGroupInfoApi(record.accountId);
      groupList.value = res?.data ?? [];
    } catch {
      groupList.value = [];
    } finally {
      groupListLoading.value = false;
    }
  }

  function handleGroupPopoverChange() {
    groupPopoverAccountId.value = null;
    groupList.value = [];
  }

  async function handleCommunityItemClick(payload: {
    deviceIp?: string;
    groupName?: string;
  }) {
    const deviceIp = payload.deviceIp;
    const groupName = payload.groupName;

    groupPopoverAccountId.value = null;
    groupList.value = [];

    const timeRangeData = {
      startTime: filters.startTime ? dayjs(filters.startTime) : null,
      endTime: filters.endTime ? dayjs(filters.endTime) : null,
      timeRange: filterSectionRef.value?.timeRange ?? null,
    };

    const existingTab = dynamicTabs.value.find(
      (tab) =>
        tab.tabType === 'community' &&
        tab.recordData &&
        tab.recordData.groupName === groupName &&
        tab.recordData.deviceIp === deviceIp,
    );

    resetFilters();

    if (existingTab) {
      if (existingTab.recordData) {
        existingTab.recordData.timeRangeData = timeRangeData;
      } else {
        existingTab.recordData = { deviceIp, groupName, timeRangeData };
      }
      currentTab.value = existingTab.key;
      restoreTimeRangeFromTab(existingTab);
    } else {
      const newTab: TabItem = {
        key: `community_${Date.now()}_${Math.random().toString(36).slice(2, 11)}`,
        label: groupName || $t('activity.tabs.untitled'),
        isDynamic: true,
        tabType: 'community',
        recordData: {
          deviceIp,
          groupName,
          timeRangeData,
        },
      };
      dynamicTabs.value.push(newTab);
      currentTab.value = newTab.key;
      restoreTimeRangeFromTab(newTab);
    }

    sortFields.value = {};
    selectedRowKeys.value = [];
    filters.deviceIp = deviceIp || '';
    filters.groupName = groupName || '';
    pagination.current = 1;
    const epoch = bumpActivityListRequestEpoch();
    await loadCustomizeConfig(epoch);
    await loadData(epoch);
  }

  async function handleUpdateRemark(payload: {
    accountId: number | string;
    remark: string;
  }) {
    try {
      const res: any = await addRemarkApi({
        accountId: payload.accountId,
        custom: getCustomType(),
        remark: payload.remark,
      });
      ElMessage.success($t('activity.messages.remarkUpdated'));
      await loadData();
    } catch { /* error toasted by interceptor */ }
  }

  function handleViewDevice(record: Record<string, any>) {
    if (!record?.deviceId || !record?.deviceIp) {
      ElMessage.warning($t('activity.messages.noDeviceInfo'));
      return;
    }

    const rawDeviceIdx =
      record.deviceIdx || record.deviceIp || record.deviceId || '';
    const deviceIdx =
      rawDeviceIdx !== undefined && rawDeviceIdx !== null
        ? String(rawDeviceIdx)
        : '';
    const deviceStatusCode = normalizeDeviceStatusCode(
      record._deviceStatusRaw ||
        record._deviceStatusCode ||
        record.deviceStatus ||
        record.status ||
        record.deviceState ||
        record.statusDesc ||
        '',
    );
    const scrcpyRow: any = {
      ...record,
      check: true,
      deviceIdx,
      deviceIp:
        record.deviceIp !== undefined && record.deviceIp !== null
          ? record.deviceIp
          : deviceIdx,
      deviceStatus: deviceStatusCode || '',
      deviceStatusLabel:
        getMobileStatusLabel(deviceStatusCode) ||
        record.deviceStatus ||
        record.status,
    };
    /**
     * 勿先 scrcpyRow = {}：computed scrcpyVisible 会瞬间为 false，整棵 Scrcpy 被 v-if 卸载，
     * 下一 tick 再写入又挂载一次；叠加 WebAdb 侧 watch(deviceId)→loadDeviceDetailAndPatch→webAdbKey++
     * 以及随后 refreshSuccess→再次 load + handleReconnect，会出现多次 WebSocket 断开、数据错乱。
     * 切换设备由 Activity 页 ScrcpyAll 的 :key="deviceId||deviceIp" 强制重建实例即可避免串位。
     */
    setEmbeddedScrcpyRow(scrcpyRow);
  }

  function closeScrcpy() {
    scrcpyStore.clearActivityScrcpyContext();
  }

  async function setScropt(params: Record<string, any>) {
    await scrcpyRef.value?.scrcpyCustomizeFn?.(params.operation, params);
  }

  function batchRefreshSuccess(_params?: Record<string, any>) {
    scrcpyRef.value?.handleHoverRefreshSuccess?.();
  }

  /** 对齐旧 Activity provide：更新表格行与投屏设备状态 */
  function updateDetailStatus(params: Record<string, any>, res: unknown) {
    const operation = params?.operation;
    if (!operation) return;
    applyDeviceStatusAfterPowerOp(tableData.value, operation, res, {
      deviceIds: params.deviceIds as Array<number | string> | undefined,
      shouldUpdate: (row) => {
        const id = row.deviceId;
        return id != null && scrcpyStore.checkDeviceID.includes(id);
      },
    });
    if (scrcpyStore.scrcpyRows.length > 0) {
      applyDeviceStatusAfterPowerOp(scrcpyStore.scrcpyRows, operation, res);
    }
    scrcpyStore.checkDeviceList.forEach((row) => {
      applyDeviceStatusAfterPowerOp([row], operation, res);
    });
  }

  function handleUpdateColumns(config: any[]) {
    dynamicColumns.value = config;
  }

  function handleHighlightConditions(conditions: any[]) {
    highlightConditions.value = conditions;
  }

  async function handleTotalPostsClick(record: Record<string, any>) {
    const accountId = record.accountId || record.id;
    if (!accountId) return;
    const nickName = record.nickName || $t('activity.tabs.untitled');
    const timeRangeData = {
      startTime: filters.startTime ? dayjs(filters.startTime) : null,
      endTime: filters.endTime ? dayjs(filters.endTime) : null,
      timeRange: filterSectionRef.value?.timeRange ?? null,
    };

    let targetTab = dynamicTabs.value.find((tab) => tab.label === nickName);
    if (!targetTab) {
      const key = `dynamic_${Date.now()}_${Math.random().toString(36).slice(2, 11)}`;
      targetTab = {
        isDynamic: true,
        key,
        label: nickName,
        recordData: { accountId, ...record, timeRangeData },
        tabType: 'normal',
      };
      dynamicTabs.value.push(targetTab);
    } else if (targetTab.recordData) {
      Object.assign(targetTab.recordData, record, { accountId, timeRangeData });
    } else {
      targetTab.recordData = { accountId, ...record, timeRangeData };
    }

    clearRefreshTimer();
    currentTab.value = targetTab.key;
    tableData.value = [];
    dynamicColumns.value = [];
    totalStats.value = {};
    selectedRowKeys.value = [];
    deletedIds.value = [];
    sortFields.value = {};
    resetFilters();
    restoreTimeRangeFromTab(targetTab);
    pagination.current = 1;

    const epoch = bumpActivityListRequestEpoch();
    await loadCustomizeConfig(epoch);
    await loadData(epoch);
  }

  function generateColumns(config: any[]) {
    const isCoolPlatform = currentPlatform.value === COOL_APP_ID;
    return (config || [])
      .map((category: any) => {
        const children = (category.fields || [])
          .filter((f: any) => f && f.checked)
          .map((field: any) => {
            const columnKey = field.key;
            let columnWidth = field.width || 100;
            if (columnKey === 'content' && isCoolPlatform) {
              columnWidth = 500;
            }
            return {
              align: 'center',
              ellipsis: field.ellipsis,
              isSort: field.isSort === true,
              key: field.key,
              label: field.label,
              width: columnWidth,
            };
          });
        return {
          key: category.categoryKey || category.category || '',
          label: category.category || '',
          children,
        };
      })
      .filter((c: any) => Array.isArray(c.children) && c.children.length > 0);
  }

  function changeStoreVisible(
    key: 'visibleAPK' | 'visibleLocationForm' | 'visibleResolutionRatio',
  ) {
    scrcpyStore.closeModal(key);
  }

  watch(selectedRowKeys, () => {
    void loadTotalStats();
  });

  onMounted(() => {
    void initPage();
  });

  onActivated(() => {
    applyIncomingFromMatrix();
  });

  watch(
    () => scrcpyStore.pendingMatrixDataCenter,
    (pending) => {
      if (!pending) return;
      void nextTick(() => {
        applyIncomingFromMatrix();
      });
    },
  );

  function disposeActivityRouteView() {
    clearRefreshTimer();
    scrcpyStore.dismissRouteEmbeddedScrcpy();
  }

  onBeforeUnmount(disposeActivityRouteView);
  onDeactivated(disposeActivityRouteView);

  return {
    COOL_APP_ID,
    agentList,
    agentLoading,
    agentSelectVisible,
    allTabs,
    changePlatform,
    changeStoreVisible,
    changeTab,
    closeScrcpy,
    closeTab,
    columns,
    contentType,
    currentPlatform,
    currentTab,
    customizeConfig,
    dynamicTabs,
    filters,
    filterSectionRef,
    groupList,
    groupListLoading,
    groupPopoverAccountId,
    handleAgentSelectCancel,
    handleAgentSelectConfirm,
    handleCommunityAnalysis,
    handleCommunityDownload,
    handleCommunityItemClick,
    handleDelete,
    handleExport,
    handleGroupCountClick,
    handleGroupPopoverChange,
    handleHighlightConditions,
    handleLock,
    handleSearch,
    handleShowMarkdown,
    handleShowMarkdownLoading,
    handleTableChange,
    handleTotalPostsClick,
    handleUnlock,
    handleUpdateColumns,
    handleUpdateRemark,
    handleViewDevice,
    handleViewMessage,
    highlightConditions,
    isCommunityDynamicTab,
    isCommunityTab,
    isDynamicTab,
    loading,
    markdownContent,
    markdownLoading,
    markdownTitle,
    matrixDevices,
    matrixFilterActive,
    messageContent,
    messageLoading,
    pagination,
    pendingIsMerge,
    platforms,
    clearMatrixDevices,
    handleSelectMatrixDevices,
    scrcpyRef,
    scrcpyStore: markRaw(scrcpyStore),
    scrcpyVisible,
    selectedAgentId,
    selectedFileContent,
    selectedFileName,
    selectedRowKeys,
    setScropt,
    batchRefreshSuccess,
    updateDetailStatus,
    tableData,
    totalStats,
  };
}
