<script setup lang="ts">
import type { MatrixViewContext } from '../composables/useMatrixView';

import { inject } from 'vue';

import { $t } from '@vben/locales';

import { ArrowDown, ArrowUp } from '#/components/AppIcon/element-plus';

import { useDictStore } from '#/store';

const dictStore = useDictStore();
const ctx = inject<MatrixViewContext>('matrixView')!;
const {
  filters,
  platformOptions,
  showAssignedUserFilter,
  filterExpanded,
  tagOptions,
  networkRegionOptions,
  tagOptionsLoading,
  networkRegionOptionsLoading,
  searchTagOptions,
  searchNetworkRegionOptions,
  suiteOptions,
  chipTreeOptions,
  chipTreeLoading,
  chipCascaderProps,
  applySearch,
} = ctx;
</script>

<template>
  <div class="filter-panel">
    <!-- 常用筛选：默认常驻，保证首屏可直接操作 -->
    <div class="filter-primary-row">
      <div class="filter-grid filter-grid-primary">
        <div class="filter-field">
          <span class="field-label">{{ $t('matrixView.filter.keyword') }}</span>
          <el-input
            v-model="filters.keyword"
            clearable
            :placeholder="$t('matrixView.filter.keywordPlaceholder')"
            @keyup.enter="applySearch"
          />
        </div>

        <div class="filter-field">
          <span class="field-label">{{
            $t('matrixView.filter.deviceStatus')
          }}</span>
          <el-select v-model="filters.availability" clearable filterable>
            <el-option
              v-for="opt in dictStore.getDictOptions('AVAILABILITY_FILTER')"
              :key="opt.name"
              :label="opt.content"
              :value="opt.name"
            />
          </el-select>
        </div>

        <div class="filter-field">
          <span class="field-label">{{
            $t('matrixView.filter.platforms')
          }}</span>
          <el-select v-model="filters.appId" clearable filterable>
            <el-option
              v-for="opt in platformOptions"
              :key="opt.id"
              :label="opt.applicationName"
              :value="opt.id"
            />
          </el-select>
        </div>

        <div class="filter-field">
          <span class="field-label">{{
            $t('matrixView.filter.groupQuery')
          }}</span>
          <el-select
            v-model="filters.suiteIds"
            multiple
            clearable
            filterable
            collapse-tags
            collapse-tags-tooltip
          >
            <el-option
              v-for="opt in suiteOptions"
              :key="opt.id"
              :label="opt.suiteName"
              :value="opt.id"
            />
          </el-select>
        </div>
      </div>
      <el-button
        text
        class="filter-more-toggle"
        aria-controls="matrix-advanced-filters"
        :aria-expanded="filterExpanded"
        @click="filterExpanded = !filterExpanded"
      >
        <el-icon>
          <ArrowUp v-if="filterExpanded" />
          <ArrowDown v-else />
        </el-icon>
        {{
          filterExpanded
            ? $t('matrixView.toolbar.collapseFilters')
            : $t('matrixView.toolbar.expandFilters')
        }}
      </el-button>
    </div>

    <!-- 高级筛选：默认折叠，由筛选行右侧「更多筛选」控制 -->
    <div
      id="matrix-advanced-filters"
      v-show="filterExpanded"
      class="filter-grid filter-grid-advanced"
    >
      <div class="filter-field">
        <span class="field-label">{{ $t('matrixView.filter.chips') }}</span>
        <el-cascader
          v-model="filters.chipNodeIds"
          class="chip-cascader"
          :options="chipTreeOptions"
          :props="chipCascaderProps"
          :disabled="chipTreeLoading"
          clearable
          filterable
          collapse-tags
          collapse-tags-tooltip
          :placeholder="$t('common.pleaseSelect')"
        />
      </div>

      <div class="filter-field">
        <span class="field-label">{{
          $t('matrixView.filter.mirrorRegion')
        }}</span>
        <el-select v-model="filters.mirrorRegion" clearable filterable>
          <el-option
            v-for="opt in dictStore.getDictOptions('MIRROR_REGION')"
            :key="opt.name"
            :label="opt.content"
            :value="opt.name"
          />
        </el-select>
      </div>

      <div v-if="showAssignedUserFilter" class="filter-field">
        <span class="field-label">{{
          $t('matrixView.filter.assignedUser')
        }}</span>
        <el-input
          v-model="filters.userName"
          clearable
          :placeholder="$t('common.pleaseInput')"
          @keyup.enter="applySearch"
        />
      </div>

      <div class="filter-field">
        <span class="field-label">{{
          $t('matrixView.filter.accountStatus')
        }}</span>
        <el-select
          v-model="filters.loginStatus"
          multiple
          clearable
          filterable
          collapse-tags
          collapse-tags-tooltip
        >
          <el-option
            v-for="opt in dictStore.getDictOptions('LOGIN_STATUS')"
            :key="opt.name"
            :label="opt.content"
            :value="opt.name"
          />
        </el-select>
      </div>

      <div class="filter-field">
        <span class="field-label">{{ $t('matrixView.filter.tags') }}</span>
        <el-select
          v-model="filters.accountTags"
          multiple
          collapse-tags
          collapse-tags-tooltip
          clearable
          filterable
          remote
          reserve-keyword
          :loading="tagOptionsLoading"
          :remote-method="searchTagOptions"
        >
          <el-option
            v-for="opt in tagOptions"
            :key="opt.tagId"
            :label="opt.tagName"
            :value="opt.tagId"
          />
        </el-select>
      </div>

      <div class="filter-field">
        <span class="field-label">{{
          $t('matrixView.filter.networkRegions')
        }}</span>
        <el-select
          v-model="filters.networkRegions"
          multiple
          collapse-tags
          collapse-tags-tooltip
          clearable
          filterable
          remote
          reserve-keyword
          :loading="networkRegionOptionsLoading"
          :remote-method="searchNetworkRegionOptions"
        >
          <el-option
            v-for="opt in networkRegionOptions"
            :key="opt.region"
            :label="opt.region"
            :value="opt.region"
          />
        </el-select>
      </div>

      <div class="filter-field">
        <span class="field-label">{{
          $t('matrixView.filter.taskStatus')
        }}</span>
        <el-select v-model="filters.taskStatus" clearable filterable>
          <el-option
            v-for="opt in dictStore.getDictOptions('TASK_STATUS')"
            :key="opt.name"
            :label="opt.content"
            :value="opt.name"
          />
        </el-select>
      </div>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.filter-panel {
  padding: 0;
  background: transparent;
  border: none;
}

.filter-primary-row {
  display: flex;
  gap: 12px;
  align-items: flex-end;
}

.filter-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px 12px;
}

.filter-grid-primary {
  flex: 1;
  min-width: 0;
}

.filter-primary-row .filter-more-toggle {
  display: inline-flex;
  flex-shrink: 0;
  gap: 2px;
  align-items: center;
  padding: 0;
  margin-bottom: 6px;
  color: var(--el-color-primary);
  font-size: 14px;
  font-weight: 400;
  white-space: nowrap;

  &:hover {
    color: var(--el-color-primary-light-3);
  }
}

.filter-grid-advanced {
  margin-top: 10px;
}

.filter-field {
  display: flex;
  gap: 8px;
  align-items: center;
  min-width: 0;

  .field-label {
    flex-shrink: 0;
    width: 56px;
    color: var(--el-text-color-regular);
    font-size: 12px;
    text-align: right;
    white-space: nowrap;
  }

  :deep(.el-input),
  :deep(.el-select),
  :deep(.el-cascader),
  :deep(.chip-cascader) {
    flex: 1;
    min-width: 0;
    width: 100%;
  }

  :deep(.el-input__wrapper),
  :deep(.el-select__wrapper),
  :deep(.el-cascader .el-input__wrapper) {
    border-radius: var(--el-border-radius-base);
  }
}

@media (max-width: 1200px) {
  .filter-primary-row {
    flex-wrap: wrap;
  }

  .filter-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .filter-more-toggle {
    margin-left: auto;
  }
}

@media (max-width: 1100px) {
  .filter-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
