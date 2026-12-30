<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import {
  ArrowDown,
  ArrowRight,
  QuestionFilled,
} from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';

import { getApplicationManagementPageApi } from '#/api';
import AppIcon from '#/components/AppIcon/index.vue';
import { hasCloudDevice } from '#/components/Scrcpy/WebAdb/utils';
import { useProjectionDeviceActions } from '#/composables/useProjectionDeviceActions';
import {
  useAiboxPowerBatchStore,
  useDictStore,
  useProjectionMatrixStore,
} from '#/store';
import { formatProcessUrl } from '#/utils/asset-url';
import { isDeviceUpdateRowOk } from '#/utils/device-update-response';
import { resolveProjectionDictMenuLabel } from '#/utils/projection-dict-menu-labels';

import { btnList, sliderList } from './config.js';

const emit = defineEmits<{
  (e: 'openTask'): void;
  (e: 'resetScrcpy'): void;
  (e: 'rotateScreen'): void;
  (e: 'setScropt', params: Record<string, any>): void;
  (e: 'sliderAfterChangeFn', row: Record<string, any>): void;
  (e: 'sliderChange', row: Record<string, any>): void;
}>();

const operationUiKeys = new Set(['DEVICE_ID', 'IP']);
const customizeFormKey = new Set([
  'APK',
  'LOCATION',
  'RESOLUTION_RATIO',
  'SET_APK_MODAL',
  'SET_LOCATION_MODAL',
  'SET_RESOLUTION_RATIO_MODAL',
]);
const frontEndKey = new Set([
  'DEVICE_ID',
  'IP',
  'POWER_ON',
  'RESTART',
  'ROTATE',
]);
const scrcpyKey = new Set([
  'LONG_SCREENSHOT',
  'RESTORE_RESOLUTION',
  'ROTATE',
  'SCREENSHOT_TO_ALBUM',
  'SCREENSHOT_TO_COMPUTER',
  // 后端字典原始枚举为 SetUp（驼峰），其余为兼容写法
  'SetUp',
  'SETUP',
  'SET_UP',
  'VOLUME_DOWN',
  'VOLUME_UP',
]);
const volumeKey: Record<string, string> = {
  ClearSpeed: 'ClearSpeed',
  GetClipboard: 'GetClipboard',
  GoBack: 'GoBack',
  GoHome: 'GoHome',
  GoUrl: 'GoUrl',
  Multitask: 'Multitask',
  OpenApp: 'OpenApp',
  RESTORE_RESOLUTION: 'RESTORE_RESOLUTION',
  ROTATE: 'ROTATE',
  SCREENSHOT_TO_ALBUM: 'SCREENSHOT_TO_ALBUM',
  SCREENSHOT_TO_COMPUTER: 'SCREENSHOT_TO_COMPUTER',
  LONG_SCREENSHOT: 'LONG_SCREENSHOT',
  SetUp: 'SetUp',
  // 投屏矩阵走 WebAdb 本地键值，需保留后端字典原始枚举
  VOLUME_DOWN: 'VOLUME_DOWN',
  VOLUME_UP: 'VOLUME_UP',
};

function createRandomNumber() {
  return +`${Date.now()}${Math.floor(Math.random() * 100_000)}`;
}

function mapDictMenuChildren(children: any[] = []) {
  return children.map((child) => {
    const key = String(child?.name ?? child?.value ?? '').trim();
    const fallback = child.content ?? child.name ?? '';
    return {
      ...child,
      content: resolveProjectionDictMenuLabel(key, fallback, $t),
    };
  });
}

const projectionStore = useProjectionMatrixStore();
const powerBatchStore = useAiboxPowerBatchStore();
const dictStore = useDictStore();
const { refreshByDeviceIds, toastAfterBatchDeviceUpdate } =
  useProjectionDeviceActions();

const btnListData = ref<any[]>([]);
const sliderListData = ref<any[]>([]);
const clicked = ref<Record<string, boolean>>({
  attr1: false,
  attr2: false,
  attr3: false,
});
/** 当前点击的菜单项，用于高亮反馈 */
const activeMenuName = ref('');
const appList = ref<any[]>([]);

const switchCheckInfo = computed({
  get: () => projectionStore.switchCheckInfo,
  set: (val) => projectionStore.setSwitchCheckInfo(val),
});
const checkDeviceID = computed({
  get: () => projectionStore.checkDeviceID,
  set: (val) => {
    projectionStore.checkDeviceID = val || [];
  },
});
const checkDeviceList = computed({
  get: () => projectionStore.checkDeviceList,
  set: (val) => {
    projectionStore.checkDeviceList = val || [];
  },
});
const downImg = computed({
  get: () => projectionStore.downImg,
  set: (val) => {
    projectionStore.downImg = val || {};
  },
});
const isSmallControl = computed({
  get: () => projectionStore.isSmallControl,
  set: (val) => {
    projectionStore.isSmallControl = !!val;
  },
});
const realTimeScrcpy = computed({
  get: () => projectionStore.realTimeScrcpy,
  set: (val) => {
    projectionStore.realTimeScrcpy = !!val;
  },
});
const toggleMode = computed(() => projectionStore.toggleMode);
const suiteList = computed({
  get: () => projectionStore.treeDeviceList,
  set: (val) => {
    projectionStore.treeDeviceList = val || [];
  },
});
const dictInfo = computed(() => dictStore.dictInfo || {});
const checkedIds = computed(() =>
  checkDeviceList.value
    .filter(
      (el: any) =>
        el.check ||
        (el.deviceId != null &&
          projectionStore.largeDeviceIds.has(el.deviceId)),
    )
    .map((el: any) => el.deviceId),
);
const checkNum = computed(
  () =>
    checkDeviceList.value.filter(
      (el: any) =>
        el.check ||
        (el.deviceId != null &&
          projectionStore.largeDeviceIds.has(el.deviceId)),
    ).length,
);

onMounted(async () => {
  initBtnList();
  initSliderList();
  getAppList();
});

function initBtnList() {
  btnListData.value = btnList((...args: any[]) => $t(...args));
  if (btnListData.value[0]) {
    btnListData.value[0].children = mapDictMenuChildren(
      dictInfo.value.MOBILE_FUNCTION?.children || [],
    );
  }
  if (btnListData.value[1]) {
    btnListData.value[1].children = mapDictMenuChildren(
      dictInfo.value.MOBILE_ADB_FUNCTION?.children || [],
    );
  }
}

function initSliderList() {
  sliderListData.value = sliderList((...args: any[]) => $t(...args));
}

async function getAppList() {
  const res: any = await getApplicationManagementPageApi({
    applicationStatus: 0,
    current: 1,
    size: 10_000,
  });
  appList.value = res?.data?.records || [];
}

function sliderChangeFn(e: number, item: any) {
  emit('sliderChange', {
    ...item,
    val: e,
  });
}

function selectedContainsShared() {
  return checkDeviceList.value.some(
    (el: any) =>
      (el.check ||
        (el.deviceId != null &&
          projectionStore.largeDeviceIds.has(el.deviceId))) &&
      el.shared === true,
  );
}

function blockSharedOp() {
  if (!selectedContainsShared()) return false;
  ElMessage.warning($t('matrixView.message.sharedDeviceOpNotAllowed'));
  return true;
}

function rotateScreenFn() {
  if (blockSharedOp()) return;
  emit('rotateScreen');
}

function openApp(row: any) {
  if (!(checkedIds.value && checkedIds.value.length > 0)) {
    ElMessage.warning($t('projectionMatrix.btnOptions.pleaseSelectDevice'));
    return;
  }
  if (blockSharedOp()) return;
  const isExecute = checkDeviceList.value
    .filter(
      (item: any) =>
        item.check ||
        (item.deviceId != null &&
          projectionStore.largeDeviceIds.has(item.deviceId)),
    )
    .every((el: any) => el.deviceStatus == 'ONLINE');
  if (!isExecute) {
    ElMessage.warning($t('projectionMatrix.btnOptions.deviceOfflineWarning'));
    return;
  }
  ElMessage.success($t('projectionMatrix.btnOptions.operationSuccess'));
  const batchId = createRandomNumber();
  scrcpyCustomizeFn('OpenApp', {
    activityName: row.activityName,
    batchId,
    packageName: row.packageName,
  });
}

async function handleMenuClick(name: string) {
  if (!name || operationUiKeys.has(name)) return;
  if (!(checkedIds.value && checkedIds.value.length > 0)) {
    ElMessage.warning($t('projectionMatrix.btnOptions.pleaseSelectDevice'));
    return;
  }
  if (blockSharedOp()) return;
  if (name === 'POWER_ON' && powerBatchStore.isLocked) {
    ElMessage.warning($t('powerBatch.operationInProgress'));
    return;
  }
  if (!frontEndKey.has(name)) {
    const isExecute = checkDeviceList.value
      .filter(
        (item: any) =>
          item.check ||
          (item.deviceId != null &&
            projectionStore.largeDeviceIds.has(item.deviceId)),
      )
      .every((el: any) => el.deviceStatus == 'ONLINE');
    if (!isExecute) {
      ElMessage.warning($t('projectionMatrix.btnOptions.deviceOfflineWarning'));
      return;
    }
  }
  activeMenuName.value = name;
  if (scrcpyKey.has(name)) {
    if (
      ![
        'ROTATE',
        'SetUp',
        'SETUP',
        'SET_UP',
        'VOLUME_DOWN',
        'VOLUME_UP',
      ].includes(name)
    ) {
      clicked.value = {
        attr1: false,
        attr2: false,
        attr3: false,
      };
      activeMenuName.value = '';
    }
    // 只有截图类需要按批次收集回传图片
    const isScreenshot =
      name === 'SCREENSHOT_TO_ALBUM' || name === 'SCREENSHOT_TO_COMPUTER';
    const batchId = isScreenshot ? createRandomNumber() : undefined;
    if (batchId !== undefined) {
      downImg.value[batchId] = {
        imgList: [],
        num: checkedIds.value.length,
      };
    }
    scrcpyCustomizeFn(name, batchId === undefined ? {} : { batchId });
    return;
  }
  if (customizeFormKey.has(name)) {
    customizeForm(name);
    activeMenuName.value = '';
    return;
  }
  const params = { operation: name };
  let res: any;
  const operatingIds = new Set(checkedIds.value);
  const isPowerOn = name === 'POWER_ON';
  const targetRows: Record<string, unknown>[] = projectionStore
    .resolveCheckedRows('default')
    .map((el) => ({ ...el }));
  // 开机/重启：接口同步处理、耗时较长，直接展示「开机中/重启中」过渡态（与卡片悬浮头一致）；
  // 关机及其它操作仍使用卡片「操作中」遮罩。
  const isPowerCycle = name === 'POWER_ON' || name === 'RESTART';
  const setDevicesActionLoading = (loading: boolean) => {
    checkDeviceList.value.forEach((el: any) => {
      const touched =
        el.check ||
        (el.deviceId != null &&
          projectionStore.largeDeviceIds.has(el.deviceId));
      if (touched && operatingIds.has(el.deviceId)) {
        el.actionLoading = loading;
      }
    });
  };
  const setDevicesPowerTransition = (
    transition: '' | 'POWER_ON' | 'RESTART',
  ) => {
    checkDeviceList.value.forEach((el: any) => {
      const touched =
        el.check ||
        (el.deviceId != null &&
          projectionStore.largeDeviceIds.has(el.deviceId));
      if (touched && operatingIds.has(el.deviceId)) {
        el.powerTransition = transition;
      }
    });
  };
  if (isPowerCycle) {
    setDevicesPowerTransition(name as 'POWER_ON' | 'RESTART');
  } else {
    setDevicesActionLoading(true);
  }
  try {
    res = await projectionStore.getDeviceUpdate(
      {
        data: params,
        pageType: 'default',
      },
      isPowerOn ? { acceptWarn: true } : undefined,
    );
  } catch {
    // request 拦截器已做错误提示，这里不要重复弹窗
    setDevicesActionLoading(false);
    setDevicesPowerTransition('');
    activeMenuName.value = '';
    clicked.value = { attr1: false, attr2: false, attr3: false };
    return;
  }
  setDevicesActionLoading(false);
  // AIBOX 离线设备走异步批次：data.batchId 存在即启动进度弹窗 + 轮询
  const batch = res?.data;
  if (isPowerOn && batch?.batchId) {
    if (res?.code !== 200 && res?.msg) {
      ElMessage.warning(res.msg);
    }
    powerBatchStore.startBatch(
      {
        batchId: String(batch.batchId),
        total: Number(batch.total) || targetRows.length,
        deviceIds: Array.isArray(batch.deviceIds)
          ? batch.deviceIds.map(String)
          : targetRows.map((row) => String(row.deviceId)),
      },
      { rows: targetRows },
    );
    setDevicesPowerTransition('');
    activeMenuName.value = '';
    clicked.value = { attr1: false, attr2: false, attr3: false };
    return;
  }
  // 601（WARN）且无 batchId：老路径部分失败，按原有失败处理，不轮询
  if (res?.code === 601) {
    ElMessage.error(res?.msg || $t('common.operationFailed'));
    setDevicesPowerTransition('');
    activeMenuName.value = '';
    clicked.value = { attr1: false, attr2: false, attr3: false };
    return;
  }
  if (!toastAfterBatchDeviceUpdate(res)) {
    setDevicesPowerTransition('');
    activeMenuName.value = '';
    clicked.value = { attr1: false, attr2: false, attr3: false };
    return;
  }
  if (['RESTORE_RESOLUTION'].includes(params.operation)) {
    await nextTick();
    emit('resetScrcpy');
  }
  if (['POWER_ON', 'RESTART', 'SHUTDOWN'].includes(params.operation)) {
    await updateDeviceStatuses(res, params);
  }
  setDevicesPowerTransition('');
  activeMenuName.value = '';
  clicked.value = { attr1: false, attr2: false, attr3: false };
}

async function updateDeviceStatuses(res: any, params: any) {
  checkDeviceList.value.forEach((el: any) => {
    const touched =
      el.check ||
      (el.deviceId != null && projectionStore.largeDeviceIds.has(el.deviceId));
    if (!touched || !isDeviceUpdateRowOk(res, el.deviceId)) {
      return;
    }
    el.deviceStatus = params.operation === 'SHUTDOWN' ? 'OFFLINE' : 'ONLINE';
    if (toggleMode.value) {
      updateInfo(el, params);
    }
  });
  if (!toggleMode.value) {
    await projectionStore.getMatrixChipList({ silent: true });
  }
  await nextTick();
  emit('resetScrcpy');
}

function updateInfo(ele: any, params: any) {
  let row = null;
  suiteList.value.some((suite: any) => {
    if (ele.suiteName?.includes?.(suite.suiteName)) {
      row = suite.deviceList.find((d: any) => d.deviceId === ele.deviceId);
      return !!row;
    }
    return false;
  });
  if (row) {
    row.deviceStatus = params.operation === 'SHUTDOWN' ? 'OFFLINE' : 'ONLINE';
  }
}

function switchChangeFn() {
  projectionStore.setSwitchCheckInfo({ ...switchCheckInfo.value });
}

function setPopoverOpen(itemName: string, open: boolean) {
  clicked.value[itemName] = open;
}

function handleClickChange(visible: boolean, item: any) {
  const name = item?.name as string;

  // 收起弹层时不做校验，并同步关闭，避免与子组件内部状态脱节
  if (!visible) {
    setPopoverOpen(name, false);
    activeMenuName.value = '';
    return;
  }

  if (!(checkedIds.value && checkedIds.value.length > 0)) {
    ElMessage.warning($t('projectionMatrix.btnOptions.pleaseSelectDevice'));
    setPopoverOpen(name, false);
    return;
  }

  if (name === 'attr3') {
    const isExecute = checkDeviceList.value
      .filter(
        (row: any) =>
          row.check ||
          row.check ||
          (row.deviceId != null &&
            projectionStore.largeDeviceIds.has(row.deviceId)),
      )
      .every((el: any) => el.deviceStatus == 'ONLINE');
    if (!isExecute) {
      ElMessage.warning($t('projectionMatrix.btnOptions.deviceOfflineWarning'));
      setPopoverOpen(name, false);
      return;
    }
    emit('openTask');
    setPopoverOpen(name, false);
    return;
  }

  const { MOBILE_ADB_FUNCTION, MOBILE_FUNCTION } = dictInfo.value;
  if (name === 'attr1' && btnListData.value[0]?.children) {
    if (!MOBILE_FUNCTION?.children) {
      ElMessage.warning(
        $t('projectionMatrix.btnOptions.moreFunctionsEnumFailed'),
      );
      setPopoverOpen(name, false);
      return;
    }
    btnListData.value[0].children = mapDictMenuChildren(
      MOBILE_FUNCTION.children,
    );
  } else if (name === 'attr2') {
    if (!MOBILE_ADB_FUNCTION?.children) {
      ElMessage.warning($t('projectionMatrix.btnOptions.adbCommandEnumFailed'));
      setPopoverOpen(name, false);
      return;
    }
    btnListData.value[1].children = mapDictMenuChildren(
      MOBILE_ADB_FUNCTION.children,
    );
  }
  setPopoverOpen(name, true);
}

function customizeForm(name: string) {
  const specialKey: Record<
    string,
    'visibleAPK' | 'visibleLocationForm' | 'visibleResolutionRatio'
  > = {
    APK: 'visibleAPK',
    LOCATION: 'visibleLocationForm',
    RESOLUTION_RATIO: 'visibleResolutionRatio',
    SET_APK_MODAL: 'visibleAPK',
    SET_LOCATION_MODAL: 'visibleLocationForm',
    SET_RESOLUTION_RATIO_MODAL: 'visibleResolutionRatio',
  };
  (projectionStore as any)[specialKey[name]] = true;
  clicked.value = { attr1: false, attr2: false, attr3: false };
}

function scrcpyCustomizeFn(name: string, params: Record<string, any> = {}) {
  if (blockSharedOp()) return;
  emit('setScropt', {
    ...params,
    operation: volumeKey[name] || name,
  });
}

/** 当前投屏设备列表中是否含云机（供开关前置校验与动态复核复用） */
const hasCloudInProjection = computed(() =>
  hasCloudDevice(projectionStore.checkDeviceList),
);

/** 拦截并回滚小屏群控：开关是 v-model 双向绑定，必须先写回 false 才算真正阻止初始化 */
function blockSmallControl() {
  isSmallControl.value = false;
  ElMessage.warning($t('projectionMatrix.btnOptions.smallControlCloudTip'));
}

function SmallControlSwitchChange(val: boolean) {
  // 开启前全量校验：列表里只要有云机就直接拦截，不进入后续初始化流程
  if (val && hasCloudInProjection.value) {
    blockSmallControl();
    return;
  }
  projectionStore.scrcpyRows = [];
  if (val) {
    realTimeScrcpy.value = true;
  }
}

// 设备列表动态变化（新增 / 移除 / 切换分组）复核：已开启小屏群控时出现云机立即关闭
watch(
  () => isSmallControl.value && hasCloudInProjection.value,
  (blocked) => {
    if (!blocked) return;
    projectionStore.scrcpyRows = [];
    blockSmallControl();
  },
);

function checkAll() {
  const check = checkDeviceList.value.every((el: any) => el.check);
  checkDeviceList.value.forEach((el: any) => {
    el.check = !check;
  });
}

function checkInvert() {
  checkDeviceList.value.forEach((el: any) => {
    el.check = !el.check;
  });
}

function delFn() {
  if (checkNum.value) {
    checkDeviceList.value = checkDeviceList.value.filter(
      (el: any) => !el.check,
    );
    checkDeviceID.value = checkDeviceList.value.map((el: any) => el.deviceId);
  } else {
    checkDeviceList.value = [];
    checkDeviceID.value = [];
  }
  projectionStore.pruneLargeScreenIfNotSelected();
}

async function refreshFn(e: any) {
  const key = typeof e === 'string' ? e : e?.key;
  const isRestart = key == 'forceRefresh';
  if (!(checkedIds.value && checkedIds.value.length > 0)) {
    ElMessage.warning($t('projectionMatrix.btnOptions.pleaseSelectDevice'));
    return;
  }
  if (blockSharedOp()) return;
  const isExecute = checkDeviceList.value
    .filter(
      (item: any) =>
        item.check ||
        (item.deviceId != null &&
          projectionStore.largeDeviceIds.has(item.deviceId)),
    )
    .every((el: any) => el.deviceStatus == 'ONLINE');
  if (!isExecute) {
    ElMessage.warning($t('projectionMatrix.btnOptions.deviceOfflineWarning'));
    return;
  }
  await refreshByDeviceIds(checkedIds.value, { isRestart });
  ElMessage.success($t('projectionMatrix.btnOptions.operationSuccess'));
  emit('resetScrcpy');
  if (!toggleMode.value) {
    await projectionStore.getMatrixChipList({ silent: true });
  }
}
</script>

<template>
  <div class="border_dashed">
    <div class="btn_list">
      <el-popover
        v-for="item in btnListData"
        :key="item.name"
        placement="bottom-start"
        trigger="click"
        popper-class="projection-matrix-btn-menu-popover"
        :visible="clicked[item.name]"
        @update:visible="(v) => handleClickChange(v, item)"
      >
        <template #reference>
          <div class="btn_item" :title="item.content">
            <AppIcon class="icon iconfont" :name="item.icon" />
          </div>
        </template>
        <ul class="btn_list_menu">
          <template v-for="child in item.children" :key="child.name">
            <!-- ROTATE：hover 悬浮子菜单（画面旋转 / 设备旋转） -->
            <li v-if="child.name === 'ROTATE'" class="btn_list_menu_item">
              <el-dropdown
                placement="right-start"
                trigger="hover"
                class="w-full"
                :hide-on-click="false"
                :teleported="false"
                popper-class="projection-rotate-sub-dropdown"
              >
                <div class="btn_list_menu_label rotate-trigger">
                  <span>{{ child.content }}</span>
                  <el-icon class="submenu-arrow"><ArrowRight /></el-icon>
                </div>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item @click.stop="rotateScreenFn">
                      <span>{{
                        $t('projectionMatrix.btnOptions.deviceRotation')
                      }}</span>
                      <el-tooltip
                        :content="
                          $t(
                            'projectionMatrix.btnOptions.deviceRotationTooltip',
                          )
                        "
                        placement="right"
                      >
                        <el-icon class="ml-1">
                          <QuestionFilled />
                        </el-icon>
                      </el-tooltip>
                    </el-dropdown-item>
                    <el-dropdown-item @click.stop="handleMenuClick('ROTATE')">
                      <span>{{
                        $t('projectionMatrix.btnOptions.screenRotation')
                      }}</span>
                      <el-tooltip
                        :content="
                          $t(
                            'projectionMatrix.btnOptions.screenRotationTooltip',
                          )
                        "
                        placement="right"
                      >
                        <el-icon class="ml-1">
                          <QuestionFilled />
                        </el-icon>
                      </el-tooltip>
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </li>
            <!-- 普通菜单项 -->
            <li
              v-else
              class="btn_list_menu_item"
              :class="{ active: activeMenuName === child.name }"
              @click="handleMenuClick(child.name)"
            >
              <span class="btn_list_menu_label">{{ child.content }}</span>
              <span
                v-if="operationUiKeys.has(child.name)"
                class="btn_list_menu_switch"
                @click.stop
                @mousedown.stop
              >
                <el-switch
                  v-model="switchCheckInfo[child.name]"
                  inline-prompt
                  :active-text="$t('projectionMatrix.btnOptions.on')"
                  :inactive-text="$t('projectionMatrix.btnOptions.off')"
                  size="small"
                  @change="switchChangeFn"
                />
              </span>
            </li>
          </template>
        </ul>
      </el-popover>

      <div class="slider_list">
        <div v-for="item in sliderListData" :key="item.key">
          <div class="label">{{ item.label }}</div>
          <el-slider
            v-model="item.defaultValue"
            :max="item.max"
            :min="item.min"
            @change="(val) => sliderChangeFn(val, item)"
          />
        </div>
      </div>
    </div>

    <div class="option_box">
      <div class="left">
        <div class="small_control">
          <el-switch
            v-model="isSmallControl"
            size="small"
            @change="SmallControlSwitchChange"
          />
          {{ $t('projectionMatrix.btnOptions.smallScreenOperation') }}
          <el-tooltip placement="top">
            <template #content>
              {{ $t('projectionMatrix.btnOptions.smallScreenSettingsTooltip') }}
            </template>

            <el-icon><QuestionFilled /></el-icon>
          </el-tooltip>
        </div>
        <div class="small_control">
          <el-switch v-model="realTimeScrcpy" size="small" />
          {{ $t('projectionMatrix.btnOptions.realTimeProjection') }}
          <el-tooltip placement="top">
            <template #content>
              {{ $t('projectionMatrix.btnOptions.realTimeProjectionTooltip') }}
            </template>

            <el-icon><QuestionFilled /></el-icon>
          </el-tooltip>
        </div>

        <div class="btn_check_all" @click="checkAll">
          <AppIcon name="icon-xuanze" class="iconfont icon" />
          {{ $t('projectionMatrix.btnOptions.selectAll') }}
        </div>
        <div class="btn_check_invert" @click="checkInvert">
          <AppIcon name="icon-fanxuan" class="iconfont icon" />
          {{ $t('projectionMatrix.btnOptions.invertSelection') }}
        </div>
        <div>
          {{
            $t('projectionMatrix.btnOptions.currentOperation', {
              current: checkNum,
              total: checkDeviceList.length,
            })
          }}
        </div>

        <el-tooltip placement="top">
          <template #content>
            {{ $t('projectionMatrix.btnOptions.removeAllDevices') }}
          </template>
          <div class="btn_del" @click="delFn">
            <AppIcon name="icon-clear-speed" class="iconfont icon" />
          </div>
        </el-tooltip>

        <el-tooltip placement="top">
          <template #content>
            {{ $t('projectionMatrix.btnOptions.refreshScreenContainer') }}
          </template>
          <span class="btn_del-dropdown-wrap">
            <el-dropdown trigger="hover" @command="refreshFn">
              <span
                class="btn_del"
                tabindex="0"
                @click.stop="refreshFn('refresh')"
              >
                <AppIcon name="icon-reset" class="iconfont icon" />
              </span>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="refresh">
                    {{ $t('projectionMatrix.btnOptions.refresh') }}
                  </el-dropdown-item>
                  <el-dropdown-item command="forceRefresh">
                    {{ $t('projectionMatrix.btnOptions.forceRefresh') }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </span>
        </el-tooltip>
      </div>

      <ul class="app_list">
        <el-tooltip v-for="item in appList" :key="item.id" placement="top">
          <template #content>{{ item.applicationName }}</template>
          <li @click="openApp(item)">
            <img :src="formatProcessUrl(item.logoPath)" />
          </li>
        </el-tooltip>
      </ul>
    </div>
  </div>
</template>

<style lang="less" scoped>
.border_dashed {
  padding: 0;
  color: var(--el-text-color-primary);
  background: var(--el-bg-color-page);
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.btn_list {
  padding: 0 10px 4px;
  display: flex;
  align-items: center;
  font-weight: 400;
  font-size: 14px;

  .btn_item {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    margin-right: 10px;
    cursor: pointer;
    color: var(--el-color-primary);
    line-height: 1;

    .icon {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      line-height: 1;
      font-size: 20px;
    }
  }
}

.btn_list_menu {
  list-style: none;
  padding: 0;
  margin: 0;
  width: max-content;
  min-width: 100%;
}

.btn_list_menu_item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 5px 12px;
  cursor: pointer;
  min-height: 32px;
  white-space: nowrap;

  &:hover {
    background-color: var(--el-fill-color-light);
  }

  &.active {
    color: var(--el-color-primary);
    background-color: var(--el-color-primary-light-9);
  }
}

.btn_list_menu_label {
  flex: 0 1 auto;
  line-height: 1.35;
}

.btn_list_menu_switch {
  flex-shrink: 0;
  margin-left: auto;
  display: inline-flex;
  align-items: center;
}

/* 给「开/关」内嵌文案留宽度，避免挤压左侧标签 */
.btn_list_menu_switch :deep(.el-switch--small .el-switch__core) {
  min-width: 44px;
  height: 20px;
}

/* ROTATE 悬浮子菜单触发区域 */
.rotate-trigger {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
}

.submenu-arrow {
  margin-left: 8px;
  font-size: 12px;
  flex-shrink: 0;
}

.slider_list {
  display: flex;
  align-items: center;
  flex: 1 1 0;
  font-size: 14px;
  & > div {
    display: flex;
    align-items: center;
    margin-left: 20px;
    flex: 1;
    max-width: 330px;
  }
  .label {
    flex-shrink: 0;
    margin-right: 15px;
    font-weight: 400;
    color: var(--el-text-color-regular);
  }

  :deep(.el-slider__runway) {
    background-color: var(--el-fill-color-darker);
    font-weight: 400;
  }

  :deep(.el-slider__bar) {
    background-color: var(--el-color-primary);
  }

  :deep(.el-slider__button) {
    border-color: var(--el-color-primary);
  }

  :deep(.el-slider__button-wrapper) {
    font-weight: 400;
  }
}

.option_box {
  display: flex;
  flex-wrap: wrap; /* 窗口窄时换行，而不是把文字挤成竖排 */
  gap: 6px 12px;
  align-items: center;
  justify-content: space-between;
  padding: 0 10px 10px;
  width: 100%;
  font-weight: 400;
  font-size: 14px;
  color: var(--el-text-color-regular);

  .small_control {
    gap: 6px;
    white-space: nowrap;
    :deep(.el-switch) {
      vertical-align: middle;
      height: auto;
    }
  }

  .left {
    display: flex;
    flex: 1;
    flex-wrap: wrap;
    gap: 6px 0;
    align-items: center;
    min-width: 0;
    row-gap: 6px;
    line-height: 1;
    white-space: nowrap;

    & > div {
      display: inline-flex;
      flex: none;
      align-items: center;
      margin-right: 10px;
      line-height: 1;
      white-space: nowrap;
    }

    .iconfont {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      flex-shrink: 0;
      line-height: 1;
      font-size: 14px;
      margin-right: 4px;
    }

    .btn_check_all,
    .btn_check_invert {
      gap: 4px;
      cursor: pointer;

      .iconfont {
        margin-right: 0;
      }

      &:hover {
        color: var(--el-color-primary);
      }
    }

    .btn_del {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-width: 20px;
      min-height: 20px;
      cursor: pointer;
      line-height: 1;

      .iconfont {
        margin-right: 0;
      }

      &:hover {
        color: var(--el-color-primary);
      }
    }

    .btn_del-dropdown-wrap {
      display: inline-flex;
      align-items: center;
      margin-right: 0;
    }

    :deep(.el-tooltip__trigger) {
      display: inline-flex;
      align-items: center;
      line-height: 1;
    }
  }

  .app_list {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    li {
      display: flex;
      align-items: center;
      justify-content: center;
      width: 25px;
      height: 25px;
      cursor: pointer;
      margin-left: 8px;
      img {
        max-width: 100%;
        max-height: 100%;
      }
    }
  }
}
</style>

<style lang="less">
/* Teleport 到 body：菜单宽度随文案撑开，不截断省略号 */
.projection-matrix-btn-menu-popover.el-popover.el-popper {
  width: max-content !important;
  max-width: none !important;
  min-width: auto !important;
}

/* ROTATE 悬浮子菜单 */
.projection-rotate-sub-dropdown.el-popper {
  min-width: 100px !important;
}
</style>
