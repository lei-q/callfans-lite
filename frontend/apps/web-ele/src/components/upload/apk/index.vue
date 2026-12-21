<script lang="ts" setup>
import { computed, ref, watch } from 'vue';

import { Search } from '#/components/AppIcon/element-plus';

import { $t } from '@vben/locales';
import { preferences } from '@vben/preferences';
import enLocale from 'element-plus/es/locale/lang/en';
import thLocale from 'element-plus/es/locale/lang/th';
import viLocale from 'element-plus/es/locale/lang/vi';
import zhCn from 'element-plus/es/locale/lang/zh-cn';
import zhTw from 'element-plus/es/locale/lang/zh-tw';

import {
  useAccountPromotionScrcpyStore,
  useMatrixScrcpyFloatStore,
  useProjectionMatrixStore,
} from '#/store';

import ModuleCommon from './module/common.vue';
import ModuleInstalled from './module/installed.vue';
import ModuleTeamShared from './module/team-shared.vue';
import ModuleUpload from './module/upload.vue';

const props = withDefaults(
  defineProps<{
    visible?: boolean;
    pageType?: string;
    title?: string;
    width?: number | string;
  }>(),
  {
    visible: false,
    pageType: 'accountScrcpy',
    width: 1000,
  },
);

const emit = defineEmits<{
  (e: 'app-list-changed'): void;
  (e: 'close'): void;
  (e: 'install-success'): void;
}>();

const promotionStore = useAccountPromotionScrcpyStore();
const projectionStore = useProjectionMatrixStore();
const matrixFloatStore = useMatrixScrcpyFloatStore();

const isProjectionMatrix = computed(
  () => props.pageType === 'ProjectionMatrix',
);
/** 矩阵总览浮窗：状态取独立的 matrixScrcpyFloatStore，与投屏矩阵隔离 */
const isMatrixFloat = computed(() => props.pageType === 'matrixFloat');
const usesMatrixStore = computed(
  () => isProjectionMatrix.value || isMatrixFloat.value,
);
const matrixSourceStore = computed(() =>
  isMatrixFloat.value ? matrixFloatStore : projectionStore,
);

const filter = ref({
  ip: '',
  appName: '',
  deviceId: '' as number | string,
});
const commonAppIds = ref<Array<number | string>>([]);
const activeAppTab = ref<'official' | 'team'>('official');
const scriptAdaptedTotal = ref(0);
const teamSharedTotal = ref(0);

/** 与 ModuleCommon 刷新联动：上传列表展示的「可作为常用」过滤 */
const refreshUploadTick = ref(0);

const checkDeviceList = computed(() =>
  usesMatrixStore.value
    ? matrixSourceStore.value.checkDeviceList
    : promotionStore.checkDeviceList,
);
const firstScrcpyRow = computed(
  () =>
    (usesMatrixStore.value
      ? matrixSourceStore.value.scrcpyRows
      : promotionStore.scrcpyRows)[0],
);

const devicesForApkDialog = computed(() => {
  if (!usesMatrixStore.value) return checkDeviceList.value;
  return checkDeviceList.value.filter(
    (el: any) =>
      el.check ||
      (el.deviceId != null &&
        matrixSourceStore.value.largeDeviceIds.has(el.deviceId)),
  );
});

const checkedIds = computed(() =>
  devicesForApkDialog.value
    .map((el) => el.deviceId)
    .filter((id): id is number | string => id !== undefined && id !== null),
);

const showDeviceList = computed(() => {
  if (props.pageType === 'accountScrcpy') return false;
  // 矩阵多选安装：有选中设备就展示侧栏
  if (props.pageType === 'matrixView') {
    return devicesForApkDialog.value.length > 0;
  }
  return devicesForApkDialog.value.length > 1;
});

const filteredDevices = computed(() => {
  const q = filter.value.ip?.trim();
  if (!q) return devicesForApkDialog.value;
  return devicesForApkDialog.value.filter((ele) => {
    const ipPort = `${ele.deviceIp || ''}:${ele.devicePort ?? ''}`;
    return ipPort.includes(q);
  });
});

watch(
  () => props.visible,
  (v) => {
    if (!v) return;
    activeAppTab.value = 'official';
    if (props.pageType === 'accountScrcpy') {
      filter.value.deviceId =
        firstScrcpyRow.value?.deviceId ??
        checkDeviceList.value[0]?.deviceId ??
        '';
    } else {
      const list = devicesForApkDialog.value;
      const srId = firstScrcpyRow.value?.deviceId;
      const first = list[0]?.deviceId ?? '';
      filter.value.deviceId = !list.length
        ? ''
        : srId != null && list.some((d) => d.deviceId == srId)
          ? srId
          : first;
    }
    // 不在此处 bumpChildren：子模块在 onMounted 拉首屏，避免 tick 未变化导致列表永不请求
  },
);

function bumpChildren() {
  refreshUploadTick.value += 1;
}

function deviceChange(row: Record<string, any>) {
  const id = row.deviceId;
  filter.value.deviceId = filter.value.deviceId === id ? '' : id;
  bumpChildren();
}

function onCommonIds(ids: Array<number | string>) {
  commonAppIds.value = ids || [];
}

function onScriptAdaptedTotal(total: number) {
  scriptAdaptedTotal.value = total;
}

function onTeamSharedTotal(total: number) {
  teamSharedTotal.value = total;
}

function handleClose() {
  emit('close');
}

function handleInstallSuccess() {
  emit('install-success');
}

function handleAppListChanged() {
  emit('app-list-changed');
}

function onUploadDialogVisible(v: boolean) {
  if (!v) handleClose();
}

/** 弹窗 append-to-body 在应用根外时，需显式注入 Element Plus 语言，分页等才跟随界面语言 */
const elLocale = computed(() => {
  switch (preferences.app.locale) {
    case 'zh-TW':
      return zhTw;
    case 'en-US':
      return enLocale;
    case 'th-TH':
      return thLocale;
    case 'vi-VN':
      return viLocale;
    case 'zh-CN':
    default:
      return zhCn;
  }
});

function statusMeta(deviceStatus?: string) {
  const list = [
    { label: $t('upload.statusOffline'), value: 'OFFLINE', color: '#ccc' },
    { label: $t('upload.statusOnline'), value: 'ONLINE', color: '#4EA266' },
    { label: $t('upload.statusIdle'), value: 'IDLE', color: '#4EA266' },
    { label: $t('upload.statusBusy'), value: 'BUSY', color: '#FF4D4F' },
  ];
  const hit = list.find((e) => e.value === deviceStatus);
  return hit || null;
}
</script>

<template>
  <el-dialog
    :close-on-click-modal="false"
    :close-on-press-escape="true"
    :model-value="visible"
    :title="title || $t('upload.uploadApp')"
    :width="width"
    append-to-body
    destroy-on-close
    class="promotion-upload-apk-dialog"
    @update:model-value="onUploadDialogVisible"
  >
    <el-config-provider :locale="elLocale">
      <div class="upload-apk-body">
        <div class="body-inner">
          <ModuleUpload
            :common-app-ids="commonAppIds"
            :device-ids="checkedIds"
            :filter="filter"
            :refresh-tick="refreshUploadTick"
            @bump-installed="bumpChildren"
            @app-list-changed="handleAppListChanged"
            @install-success="handleInstallSuccess"
          />

          <div class="flex-row">
            <div v-if="showDeviceList" class="device-col">
              <el-input
                v-model="filter.ip"
                clearable
                class="mb-2"
                :placeholder="$t('upload.deviceIpPlaceholder')"
                size="small"
              />
              <div class="device-scroll">
                <div
                  v-for="(item, index) in filteredDevices"
                  :key="index"
                  class="device-item"
                  :class="{ active: filter.deviceId === item.deviceId }"
                  @click="deviceChange(item)"
                >
                  <div class="ip-line">
                    {{ item.deviceIp
                    }}<span v-if="item.devicePort">:{{ item.devicePort }}</span>
                  </div>
                  <div
                    v-if="item.deviceStatus && statusMeta(item.deviceStatus)"
                    class="status-dot"
                    :style="{
                      backgroundColor: statusMeta(item.deviceStatus)?.color,
                    }"
                  >
                    {{ statusMeta(item.deviceStatus)?.label }}
                  </div>
                </div>
              </div>
            </div>

            <div
              class="detail-col"
              :class="{ 'with-device-divider': showDeviceList }"
            >
              <el-tabs v-model="activeAppTab" class="app-source-tabs">
                <el-tab-pane name="official">
                  <template #label>
                    {{ $t('upload.tabScriptAdapted') }} ·
                    {{ scriptAdaptedTotal }}
                  </template>
                </el-tab-pane>
                <el-tab-pane name="team">
                  <template #label>
                    {{ $t('upload.tabTeamShared') }} · {{ teamSharedTotal }}
                  </template>
                </el-tab-pane>
              </el-tabs>

              <el-input
                v-model="filter.appName"
                clearable
                class="app-name-search mb-2"
                :placeholder="$t('upload.appNamePlaceholder')"
                size="small"
                @clear="bumpChildren"
                @keyup.enter="bumpChildren"
              >
                <template #suffix>
                  <el-icon class="search-suffix" @click="bumpChildren"
                    ><Search
                  /></el-icon>
                </template>
              </el-input>

              <ModuleCommon
                v-show="activeAppTab === 'official'"
                :device-ids="checkedIds"
                :filter="filter"
                :refresh-tick="refreshUploadTick"
                @common-ids="onCommonIds"
                @refresh-installed="bumpChildren"
                @total-change="onScriptAdaptedTotal"
              />
              <ModuleTeamShared
                v-show="activeAppTab === 'team'"
                :device-ids="checkedIds"
                :filter="filter"
                :refresh-tick="refreshUploadTick"
                @refresh-installed="bumpChildren"
                @total-change="onTeamSharedTotal"
              />
              <ModuleInstalled
                :common-app-ids="commonAppIds"
                :device-ids="checkedIds"
                :filter="filter"
                :refresh-tick="refreshUploadTick"
                @app-list-changed="handleAppListChanged"
              />
            </div>
          </div>
        </div>
      </div>
    </el-config-provider>

    <template #footer>
      <div class="upload-apk-footer">
        <el-button type="default" @click="handleClose">{{
          $t('upload.close')
        }}</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.upload-apk-body {
  min-height: 240px;
}

.body-inner {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.flex-row {
  display: flex;
  gap: 12px;
  align-items: stretch;
}

.device-col {
  flex: 0 0 26%;
  max-width: 280px;
  display: flex;
  flex-direction: column;
}

.device-scroll {
  flex: 1;
  overflow: auto;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.device-item {
  padding: 8px 10px;
  cursor: pointer;
  border-bottom: 1px solid var(--el-border-color-extra-light);
}

.device-item.active {
  background: var(--el-color-primary-light-9);
}

.ip-line {
  font-size: 13px;
}

.status-dot {
  display: inline-block;
  margin-top: 4px;
  padding: 2px 6px;
  font-size: 12px;
  color: #fff;
  border-radius: 4px;
}

.detail-col {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.detail-col.with-device-divider {
  padding-left: 12px;
  border-left: 1px solid var(--el-border-color-lighter);
}

.mb-2 {
  margin-bottom: 8px;
}

.app-name-search .search-suffix {
  cursor: pointer;
  color: var(--el-text-color-secondary);
}

.app-source-tabs {
  margin-bottom: 4px;
}

.app-source-tabs :deep(.el-tabs__header) {
  margin-bottom: 8px;
}

.upload-apk-footer {
  text-align: center;
}
</style>
