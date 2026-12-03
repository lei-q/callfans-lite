<script setup lang="ts">
import { computed, inject } from 'vue';

import { $t } from '@vben/locales';

import type { MatrixViewContext } from '../composables/useMatrixView';

const ctx = inject<MatrixViewContext>('matrixView')!;
const {
  showProjectPanel,
  projectEditMode,
  creatingParentId,
  creatingParentName,
  projectDetail,
  projectPanelName,
  chips,
  activeSelectedDevices,
  isDeviceInActiveProject,
  closeProjectPanel,
  saveProject,
  removeSelectedDevicesFromProject,
} = ctx;

const panelTitle = computed(() => {
  if (creatingParentId.value) return $t('matrixView.sidebar.addChild');
  if (projectEditMode.value) return $t('matrixView.projectPanel.editTitle');
  return $t('matrixView.projectPanel.groupTitle');
});

/** 侧边列表：紫色手动选中 + 黄色项目高亮（去重） */
const panelDeviceLines = computed(() => {
  const map = new Map<
    string,
    { id: string; chipName: string; slot: string; ip: string }
  >();

  const push = (d: {
    id?: string;
    chipName?: string;
    slotNumber: number | string;
    deviceIp?: string;
  }) => {
    if (!d.id || map.has(d.id)) return;
    map.set(d.id, {
      id: d.id,
      chipName: d.chipName || '-',
      slot: `#${d.slotNumber}`,
      ip: d.deviceIp || '-',
    });
  };

  for (const d of activeSelectedDevices.value) {
    push(d);
  }
  for (const chip of chips.value) {
    for (const d of chip.slots ?? []) {
      if (isDeviceInActiveProject(d)) push(d);
    }
  }

  return [...map.values()];
});

function deviceStatusLabel(status?: string) {
  if (!status) return '-';
  return $t(`matrixView.projectPanel.deviceStatusEnum.${status}`);
}
</script>

<template>
  <el-drawer
    v-model="showProjectPanel"
    direction="rtl"
    size="420px"
    :with-header="false"
    :close-on-click-modal="true"
    @closed="closeProjectPanel"
  >
    <div class="project-form">
      <div class="form-block">
        <div class="block-title">{{ panelTitle }}</div>
        <div v-if="creatingParentId" class="form-row">
          <span class="label">{{ $t('matrixView.projectPanel.parentProject') }}</span>
          <span class="value">{{ creatingParentName || '-' }}</span>
        </div>
        <div class="form-row">
          <span class="label">{{ $t('matrixView.projectPanel.name') }}</span>
          <el-input
            v-model="projectPanelName"
            class="control"
            :placeholder="$t('matrixView.projectPanel.namePlaceholder')"
          />
        </div>
      </div>

      <div v-if="projectEditMode" class="form-block">
        <div class="block-title">{{ $t('matrixView.projectPanel.detailTitle') }}</div>
        <div class="form-row">
          <span class="label">{{ $t('matrixView.projectPanel.relatedChips') }}</span>
          <span class="value">{{ projectDetail?.chipCount ?? '-' }}</span>
        </div>
        <div class="form-row">
          <span class="label">{{ $t('matrixView.projectPanel.relatedRange') }}</span>
          <span class="value">
            {{
              projectDetail
                ? $t('matrixView.projectPanel.rangeCountOnly', {
                    count: projectDetail.scopeCount,
                  })
                : '-'
            }}
          </span>
        </div>
        <div class="form-row">
          <span class="label">{{ $t('matrixView.projectPanel.availableCount') }}</span>
          <span class="value">{{ projectDetail?.availableCount ?? '-' }}</span>
        </div>
        <div class="form-row">
          <span class="label">{{ $t('matrixView.projectPanel.unavailableCount') }}</span>
          <span class="value">{{ projectDetail?.unavailableCount ?? '-' }}</span>
        </div>
        <div class="form-row">
          <span class="label">{{ $t('matrixView.projectPanel.deviceStatus') }}</span>
          <span class="value">{{ deviceStatusLabel(projectDetail?.deviceStatus) }}</span>
        </div>
      </div>

      <div class="form-block selected-devices-block">
        <div v-if="!panelDeviceLines.length" class="selected-empty">
          {{ $t('matrixView.projectPanel.noSelectedDevices') }}
        </div>
        <ul v-else class="selected-device-list">
          <li
            v-for="item in panelDeviceLines"
            :key="item.id"
            class="selected-device-item"
          >
            <span>{{ item.chipName }}</span>
            <span>{{ item.slot }}</span>
            <span>{{ item.ip }}</span>
          </li>
        </ul>
      </div>

      <div class="form-actions">
        <el-button text class="action-btn" @click="closeProjectPanel">
          {{ $t('common.cancel') }}
        </el-button>
        <el-button text type="primary" class="action-btn" @click="saveProject">
          {{
            projectEditMode
              ? $t('matrixView.projectPanel.appendSelectedDevices')
              : $t('common.save')
          }}
        </el-button>
        <el-button
          v-if="projectEditMode"
          text
          type="primary"
          class="action-btn"
          @click="removeSelectedDevicesFromProject"
        >
          {{ $t('matrixView.projectPanel.removeSelectedDevices') }}
        </el-button>
      </div>
    </div>
  </el-drawer>
</template>

<style lang="scss" scoped>
.project-form {
  display: flex;
  flex-direction: column;
  gap: 28px;
  padding: 8px 12px 24px;
  min-height: 100%;
}

.form-block {
  .block-title {
    margin-bottom: 16px;
    font-size: 16px;
    font-weight: 600;
  }
}

.form-row {
  display: flex;
  gap: 16px;
  align-items: center;
  margin-bottom: 14px;

  .label {
    flex-shrink: 0;
    width: 72px;
    color: var(--el-text-color-regular);
    font-size: 13px;
    text-align: right;
  }

  .value {
    font-size: 13px;
  }

  .control {
    flex: 1;
  }
}

.selected-devices-block {
  flex: 1;
  min-height: 80px;
  /* 与上方「项目详情」数值列对齐 */
  padding-left: 88px;
}

.selected-empty {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.selected-device-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.selected-device-item {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  color: var(--el-color-danger);
  font-size: 13px;
  line-height: 1.5;
  word-break: break-all;
}

.form-actions {
  display: flex;
  flex-wrap: nowrap;
  gap: 16px;
  align-items: center;
  justify-content: center;
  margin-top: auto;
  padding-top: 24px;
  white-space: nowrap;

  .action-btn {
    flex-shrink: 0;
    margin: 0;
    padding: 0 4px;
  }
}
</style>
