<script setup lang="ts">
/**
 * DeviceList — 设备列表组件
 *
 * WS 通过 props.devices 提供完整设备列表（来自 store 的 standbyDevices/eventRelatedDevices）。
 *
 * @module DispatchCenter/components/deviceList
 */
import { $t } from '@vben/locales';

import type { DeviceItem } from '#/views/DispatchCenter/device-pool/types';

import { resolveStatusLabel } from '#/views/DispatchCenter/device-pool/deviceFilters';

defineOptions({ name: 'DeviceList' });

const props = defineProps<{
  devices: DeviceItem[];
}>();

const emit = defineEmits<{
  (e: 'open-scrcpy', device: DeviceItem): void;
}>();

/**
 * 根据设备 accountStatus 返回 CSS class 名，用于状态颜色映射。
 * 颜色定义在 scoped CSS 中，使用 Element Plus 设计变量（--el-color-*）随主题自动适配。
 */
function statusClass(device: DeviceItem): string {
  return `status-${(device.accountStatus || 'unknown').toLowerCase()}`;
}

/** 状态标签：「活动中」且在直播间待命时显示为「待命（在直播间）」 */
function statusLabel(device: DeviceItem) {
  return resolveStatusLabel(device, {
    standby: $t('dispatchCenter.deviceList.standbyInRoom'),
    tip: $t('dispatchCenter.deviceList.standbyInRoomTip'),
  });
}
</script>

<template>
  <div class="device-list">
    <template v-if="devices.length > 0">
      <div
        class="device-row"
        :class="statusClass(device)"
        v-for="device in devices"
        :key="device.id"
      >
        <div class="col-status">
          <span class="status-dot" />
        </div>
        <el-popover
          placement="top-start"
          trigger="hover"
          width="auto"
          :show-after="300"
          :hide-after="0"
        >
          <template #reference>
        <div class="col-device">
          <a
            class="device-name device-ip-link"
            href="javascript:;"
            @click.prevent="emit('open-scrcpy', device)"
          >
            {{ device.deviceIp }}
          </a>
          <span v-if="device.deviceName" class="device-alias">
            {{ device.deviceName }}
          </span>
          <span class="device-core inline-flex items-center gap-2">
            <i>{{ device.accountName }}</i>
            <el-tag
              v-if="device.platformName"
              size="small"
              effect="plain"
              class="platform-tag"
            >
              {{ device.platformName }}
            </el-tag>

            <template v-if="device.deviceTagList?.length">
              <template v-if="device.deviceTagList?.length !== 1">
                <el-tooltip :hide-after="0">
                  <template #content v-if="device.deviceTagList?.length">
                    <span
                      v-for="(tag, tagIndex) in device.deviceTagList"
                      :key="tag"
                    >
                      <template v-if="tagIndex">、</template>{{ tag }}
                    </span>
                  </template>

                  <el-tag size="small" type="info" class="tag_list">{{
                    device.deviceTagList[0]
                  }}</el-tag>
                </el-tooltip>
              </template>

              <template v-else>
                <el-tag size="small" type="info" class="tag_list">
                  {{ device.deviceTagList[0] }}
                </el-tag>
              </template>
            </template>
          </span>
        </div>
          </template>
          <!-- 悬浮卡片：设备名称 / 应用类型 / 昵称 -->
          <div class="device-popover text-xs leading-6">
            <div>
              <span class="device-popover__label">{{ $t('dispatchCenter.deviceList.popover.deviceName') }}：</span>{{ device.deviceName || device.deviceIp || '—' }}
            </div>
            <div>
              <span class="device-popover__label">{{ $t('dispatchCenter.deviceList.popover.appType') }}：</span>{{ device.platformName || '—' }}
            </div>
            <div>
              <span class="device-popover__label">{{ $t('dispatchCenter.deviceList.popover.nickname') }}：</span>{{ device.accountName || '—' }}
            </div>
          </div>
        </el-popover>
        <div class="col-task text-xs">
          <el-tooltip
            v-if="statusLabel(device).tip"
            :content="statusLabel(device).tip"
            placement="top"
          >
            <span>{{ statusLabel(device).text }}</span>
          </el-tooltip>
          <template v-else>{{ statusLabel(device).text }}</template>
        </div>
        <div
          class="col-runs"
          :title="`${$t('dispatchCenter.devicePool.runsToday')} ${device.todayOperationNum ?? '—'} / ${$t('dispatchCenter.devicePool.runsTotal')} ${device.operationNum ?? 0}`"
        >
          <span class="runs-today">{{ device.todayOperationNum ?? '—' }}</span>
          <span class="runs-sep">/</span>
          <span class="runs-total">{{ device.operationNum ?? 0 }}</span>
        </div>
      </div>
    </template>
    <el-empty
      v-else
      :description="$t('dispatchCenter.deviceList.noData')"
      :image-size="80"
    />
  </div>
</template>

<style lang="scss" scoped>
.device-list {
  margin-top: 12px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.device-row {
  display: grid;
  grid-template-columns: auto 1fr auto auto;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
  transition: background-color 0.15s;

  &:hover {
    background-color: var(--el-fill-color-light);
  }
}

.device-alias {
  margin-left: 6px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.col-runs {
  font-size: 12px;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;

  .runs-sep {
    margin: 0 2px;
    color: var(--el-text-color-placeholder);
  }
  .runs-total {
    color: var(--el-text-color-secondary);
  }
}

.col-status {
  display: flex;
  justify-content: center;

  .status-dot {
    display: inline-block;
    width: 8px;
    height: 8px;
    border-radius: var(--el-border-radius-circle);
  }
}

.col-device {
  display: flex;
  flex-direction: column;
  min-width: 0;
  gap: 4px;

  .device-name {
    font-size: 13px;
    font-weight: 500;
    color: var(--el-text-color-primary);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .device-ip-link {
    color: var(--el-color-primary);
    text-decoration: none;

    &:hover {
      text-decoration: underline;
    }
  }

  .device-core {
    font-size: 11px;
    color: var(--el-text-color-secondary);
    margin-top: 1px;
    .tag_list {
      font-size: 10px !important;
      height: 16px;
    }
  }
}

.col-task {
  display: flex;
  justify-content: center;
}

.col-runs {
  font-size: 13px;
  font-weight: 600;
  text-align: right;
  font-variant-numeric: tabular-nums;
}

// ====== 设备状态颜色（通过 CSS 变量适配深色/浅色主题） ======
.device-row {
  // 状态圆点 —— 默认（unknown 兜底）
  .status-dot {
    background-color: var(--el-color-info);
  }
  // 状态文字 —— 默认（unknown 兜底）
  .col-task,
  .col-runs {
    color: var(--el-color-info);
  }

  &.status-idle {
    .status-dot { background-color: var(--el-color-primary); }
    .col-task, .col-runs { color: var(--el-color-primary); }
  }
  &.status-active {
    .status-dot { background-color: var(--el-color-success); }
    .col-task, .col-runs { color: var(--el-color-success); }
  }
  &.status-queue {
    .status-dot { background-color: var(--el-color-warning); }
    .col-task, .col-runs { color: var(--el-color-warning); }
  }
  &.status-exception {
    .status-dot { background-color: var(--el-color-danger); }
    .col-task, .col-runs { color: var(--el-color-danger); }
  }
  &.status-disabled {
    .status-dot { background-color: var(--el-color-info); }
    .col-task, .col-runs { color: var(--el-color-info); }
  }
}

.load-more-tip {
  text-align: center;
  padding: 8px 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.device-popover__label {
  color: var(--el-text-color-secondary);
}
</style>
