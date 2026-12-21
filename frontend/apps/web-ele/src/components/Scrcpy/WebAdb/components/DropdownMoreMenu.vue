<script lang="ts" setup>
import type { AppShortcutRow, DictOption } from '../constants';

/**
 * 大屏「更多」下拉菜单内容。
 * 包含功能按钮列表 + 已安装 App 快捷方式。
 * 从 index.vue 模板中提取以减少模板行数。
 */
import { computed } from 'vue';

import { $t } from '@vben/locales';

import { ArrowRight, QuestionFilled } from '#/components/AppIcon/element-plus';

import FileManagerDrawer from '#/components/WebAdb/FileManagerDrawer.vue';
import LiveManage from '#/components/WebAdb/LiveManage.vue';
import { formatProcessUrl } from '#/utils/asset-url';
import { dictItemKey, dictItemLabel } from '#/utils/dict-helpers';

import SimulateCameraQrPopover from './SimulateCameraQrPopover.vue';

const props = defineProps<{
  /** 已安装 App 列表 */
  appList: AppShortcutRow[];
  /** 菜单项列表 */
  btnListMenu: DictOption[];
  /** 相机二维码页面完整 URL */
  cameraQrPageUrl: string;
  /** 设备数据：文件管理 / 直播管理入口依赖 */
  device?: Record<string, any>;
  /**
   * 过滤选项：仅展示指定 name 的菜单项（基于 dictItemKey 大写匹配）。
   * 不传或空数组则展示全部。
   */
  filterOptions?: string[];
  /** 是否渲染文件管理入口 */
  showFileManager?: boolean;
  /** 由调用方判定后决定是否渲染 HD 高清切换 */
  showHD?: boolean;
  /** 是否渲染直播管理入口（调用方已按芯片型号判定） */
  showLiveManage?: boolean;
}>();

const emit = defineEmits<{
  (e: 'hd-click'): void;
  (e: 'open-app', item: AppShortcutRow): void;
  /** 重新生成模拟相机二维码地址（刷新 token 与有效期） */
  (e: 'refreshCameraQr'): void;
  (e: 'rotate-screen'): void;
  (e: 'tool-click', item: DictOption): void;
}>();

/** 根据 filterOptions 过滤后的菜单项列表 */
const filteredBtnListMenu = computed(() => {
  if (!props.filterOptions || props.filterOptions.length === 0) {
    return props.btnListMenu;
  }
  const allowed = new Set(props.filterOptions.map((v) => v.toUpperCase()));
  return props.btnListMenu.filter((item) =>
    allowed.has(dictItemKey(item).toUpperCase()),
  );
});

function isSimulateCameraMenuItem(item: DictOption) {
  return dictItemKey(item).toUpperCase() === 'SIMULATE_CAMERA';
}

/** 是否渲染「设备工具」分组（由原 .right 工具区收纳而来） */
const hasDeviceTools = computed(
  () => !!props.showHD || !!props.showFileManager || !!props.showLiveManage,
);

/**
 * 文件管理 / 直播管理的触发器只有 24px 图标，热区过小，
 * 点击整行时把事件转发给内嵌组件自身的触发器。
 */
function forwardTriggerClick(e: MouseEvent, triggerSelector: string) {
  const target = e.target as HTMLElement | null;
  // 点击源就是触发器本身时不再转发，避免重复触发
  if (target?.closest(triggerSelector)) return;
  // 兜底：内嵌业务组件弹出的遮罩层（el-overlay）未 append-to-body 时，
  // 点遮罩的 click 会冒泡到本行并再次转发到触发器，导致抽屉关不掉
  if (target?.closest('.el-overlay')) return;
  const row = e.currentTarget as HTMLElement | null;
  row?.querySelector<HTMLElement>(triggerSelector)?.click();
}
</script>

<template>
  <el-dropdown-menu>
    <!-- 设备工具组：原大屏 .right 工具区收纳到此处 -->
    <template v-if="hasDeviceTools">
      <el-dropdown-item
        v-if="showHD"
        key="device-hd"
        @click.stop="emit('hd-click')"
      >
        <div class="menu-item-row">
          <span class="menu-item-icon device-tool-hd">HD</span>
          <span class="menu-item-text">{{ $t('scrcpy.hdVideo') }}</span>
        </div>
      </el-dropdown-item>

      <el-dropdown-item
        v-if="showFileManager && device"
        key="device-file-manager"
        @click.stop
      >
        <div
          class="menu-item-row"
          @click="forwardTriggerClick($event, '.folder-icon-container')"
        >
          <span class="menu-item-icon menu-item-icon--component">
            <FileManagerDrawer :device="device" />
          </span>
          <span class="menu-item-text">
            {{ $t('fileManager.drawer.tooltip') }}
          </span>
        </div>
      </el-dropdown-item>

      <el-dropdown-item
        v-if="showLiveManage && device"
        key="device-live-manage"
        @click.stop
      >
        <div
          class="menu-item-row"
          @click="forwardTriggerClick($event, '.live-trigger')"
        >
          <span class="menu-item-icon menu-item-icon--component">
            <LiveManage :device="device" />
          </span>
          <span class="menu-item-text">
            {{ $t('fileManager.drawer.tooltipLive') }}
          </span>
        </div>
      </el-dropdown-item>

      <!-- <el-dropdown-item key="device-tools-sep" class="menu-divider-item" /> -->
    </template>

    <template v-for="item in filteredBtnListMenu" :key="dictItemKey(item)">
      <!-- 模拟相机：带 popover -->
      <el-dropdown-item
        v-if="isSimulateCameraMenuItem(item)"
        :key="`sim-${dictItemKey(item)}`"
        @click.stop
      >
        <div
          class="dropdown-tooltip-anchor dropdown-tooltip-anchor--simulate-camera"
        >
          <SimulateCameraQrPopover
            :qr-page-url="cameraQrPageUrl"
            @refresh="emit('refreshCameraQr')"
          >
            <template #reference>
              <el-tooltip
                placement="right"
                :show-after="200"
                :content="dictItemLabel(item)"
              >
                <div
                  class="menu-item-row menu-item-row--popover-ref"
                  @click.stop
                >
                  <span class="menu-item-icon">
                    <img
                      v-if="item.logo"
                      :src="formatProcessUrl(item.logo)"
                      alt=""
                      class="menu-item-logo"
                    />
                  </span>
                  <span class="menu-item-text">{{ dictItemLabel(item) }}</span>
                </div>
              </el-tooltip>
            </template>
          </SimulateCameraQrPopover>
        </div>
      </el-dropdown-item>

      <!-- 旋转：二级菜单 -->
      <el-dropdown-item
        v-else-if="item.name === 'ROTATE'"
        :key="`rotate-${dictItemKey(item)}`"
        class="rotate-submenu-item"
      >
        <el-dropdown
          placement="right-start"
          class="w-full"
          trigger="hover"
          :hide-on-click="false"
          :offset="4"
          popper-class="scrcpy-rotate-sub-dropdown"
        >
          <div class="menu-item-row rotate-trigger w-full select-none">
            <span class="menu-item-icon">
              <img
                v-if="item.logo"
                :src="formatProcessUrl(item.logo)"
                alt=""
                class="menu-item-logo"
              />
            </span>
            <span class="menu-item-text">{{ dictItemLabel(item) }}</span>
            <el-icon class="submenu-arrow"><ArrowRight /></el-icon>
          </div>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item @click.stop="emit('rotate-screen')">
                <div class="menu-item-row">
                  <span class="menu-item-icon"></span>
                  <span class="menu-item-text">{{
                    $t('projectionMatrix.btnOptions.deviceRotation')
                  }}</span>
                  <el-tooltip
                    :content="
                      $t('projectionMatrix.btnOptions.deviceRotationTooltip')
                    "
                    placement="right"
                  >
                    <el-icon class="ml-1"><QuestionFilled /></el-icon>
                  </el-tooltip>
                </div>
              </el-dropdown-item>
              <el-dropdown-item @click.stop="emit('tool-click', item)">
                <div class="menu-item-row">
                  <span class="menu-item-icon"></span>
                  <span class="menu-item-text">{{
                    $t('projectionMatrix.btnOptions.screenRotation')
                  }}</span>
                  <el-tooltip
                    :content="
                      $t('projectionMatrix.btnOptions.screenRotationTooltip')
                    "
                    placement="right"
                  >
                    <el-icon class="ml-1"><QuestionFilled /></el-icon>
                  </el-tooltip>
                </div>
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </el-dropdown-item>

      <!-- 普通菜单项 -->
      <el-dropdown-item
        v-else
        :key="`normal-${dictItemKey(item)}`"
        @click.stop="emit('tool-click', item)"
      >
        <div class="dropdown-tooltip-anchor">
          <el-tooltip
            placement="right"
            :show-after="200"
            :content="dictItemLabel(item)"
          >
            <div class="menu-item-row">
              <span class="menu-item-icon">
                <img
                  v-if="item.logo"
                  :src="formatProcessUrl(item.logo)"
                  alt=""
                  class="menu-item-logo"
                />
              </span>
              <span class="menu-item-text">{{ dictItemLabel(item) }}</span>
            </div>
          </el-tooltip>
        </div>
      </el-dropdown-item>
    </template>

    <!-- App 快捷方式 -->
    <el-dropdown-item
      v-for="(item, idx) in appList"
      :key="`${item.packageName}/${item.activityName}`"
      :divided="idx === 0 && filteredBtnListMenu.length > 0"
      @click.stop="emit('open-app', item)"
    >
      <div class="dropdown-tooltip-anchor">
        <el-tooltip
          placement="right"
          :show-after="200"
          :content="item.apkName ?? ''"
        >
          <div class="menu-item-row">
            <span class="menu-item-icon">
              <img
                v-if="item.logo"
                :src="formatProcessUrl(item.logo)"
                alt=""
                class="menu-item-logo"
              />
            </span>
            <span class="menu-item-text">{{ item.apkName }}</span>
          </div>
        </el-tooltip>
      </div>
    </el-dropdown-item>
  </el-dropdown-menu>
</template>

<style lang="scss" scoped>
/*
 * 菜单行统一两栏布局：左侧固定宽度的图标槽 + 右侧文本列。
 * 所有 icon / 图片 / logo（含文件管理、直播管理的业务图标）都放进同一个槽位并居中，
 * 因此它们共用一条竖轴；文本列起点 = 槽位宽 + gap，文案自然也成一列。
 * 没有图标的项渲染空槽位占位，避免文案左移破坏对齐。
 */
$menu-icon-slot: 22px;
$menu-icon-gap: 8px;

/* tooltip 挂载点撑满整行，保证两栏布局与整行热区一致 */
.dropdown-tooltip-anchor {
  display: flex;
  width: 100%;
  min-width: 0;
}

.menu-item-row {
  display: flex;
  align-items: center;
  gap: $menu-icon-gap;
  width: 100%;
  min-width: 0;
  line-height: 1.4;
}

.menu-item-icon {
  display: flex;
  flex: 0 0 auto;
  align-items: center;
  justify-content: center;
  width: $menu-icon-slot;
  height: $menu-icon-slot;
  overflow: hidden;
  font-size: $menu-icon-slot;
  line-height: 1;

  /* 不同来源的图标尺寸不一（15px logo / 24px 业务图标），统一限制在槽位内等比缩放 */
  :deep(img),
  .menu-item-logo {
    display: block;
    max-width: 100%;
    max-height: 100%;
    object-fit: contain;
  }
}

/* 内嵌业务组件（文件管理 / 直播管理）自带的 24~26px 触发区需收缩到槽位内 */
.menu-item-icon--component {
  :deep(.file-manager-drawer),
  :deep(.live-manage),
  :deep(.folder-icon-container),
  :deep(.live-trigger) {
    display: flex !important;
    align-items: center !important;
    justify-content: center !important;
    width: 100% !important;
    height: 100% !important;
  }

  :deep(.folder-icon-container img),
  :deep(.live-trigger img),
  :deep(.live-trigger i) {
    width: auto !important;
    height: auto !important;
    max-width: 100% !important;
    max-height: 100% !important;
    object-fit: contain;
  }
}

.menu-item-text {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.device-tool-hd {
  font-size: 15px;
  font-weight: 700;
  line-height: 1;
  color: var(--el-color-warning);
  letter-spacing: 0.02em;
  white-space: nowrap;
}

/* 分组分隔线：高度压到 1px，仅作分隔 */
.menu-divider-item {
  height: 1px;
  min-height: 1px;
  padding: 0 !important;
  margin: 5px 12px;
  overflow: hidden;
  font-size: 0;
  line-height: 0;
  background: var(--el-border-color-lighter);
  pointer-events: none;

  &:hover {
    background: var(--el-border-color-lighter);
  }
}
</style>
