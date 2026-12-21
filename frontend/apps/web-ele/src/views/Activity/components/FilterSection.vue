<script setup lang="ts">
// @ts-nocheck
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';

import {
  Close,
  Filter,
  Plus,
  QuestionFilled,
  Refresh,
  Search,
  Setting,
} from '#/components/AppIcon/element-plus';
import dayjs from 'dayjs';
import { ElMessage } from 'element-plus';
import { $t } from '@vben/locales';

import { activitySavePointsApi, getSuitePageApi } from '#/api';
import TagCascader from '#/components/TagCascader/index.vue';
import GroupSelect from '#/components/GroupSelect/index.vue';

const props = defineProps<{
  currentPlatform: string;
  currentTab: string;
  customizeConfig: any[];
  filters: Record<string, any>;
  isCommunityDynamicTab: boolean;
  isCommunityTab: boolean;
  isCoolApp: boolean;
  isDynamicTab: boolean;
  platforms: any[];
}>();

const emit = defineEmits<{
  (e: 'export'): void;
  (e: 'search'): void;
  (e: 'update-columns', config: any[]): void;
  (e: 'update-highlight-conditions', conditions: any[]): void;
}>();

const ACCOUNT_HIGHLIGHT_FIELDS = [
  { value: 'totalPosts', labelKey: 'activity.highlight.fields.totalPosts' },
  { value: 'followers', labelKey: 'activity.highlight.fields.followers' },
  { value: 'fans', labelKey: 'activity.highlight.fields.fans' },
  {
    value: 'followersGained',
    labelKey: 'activity.highlight.fields.followersGained',
  },
  {
    value: 'likeAndCollect',
    labelKey: 'activity.highlight.fields.likeAndCollect',
  },
  {
    value: 'interactions',
    labelKey: 'activity.highlight.fields.accountInteractions',
  },
  {
    value: 'interactionRate',
    labelKey: 'activity.highlight.fields.accountInteractionRate',
  },
  {
    value: 'clickRate',
    labelKey: 'activity.highlight.fields.accountClickRate',
  },
  {
    value: 'avgWatchDuration',
    labelKey: 'activity.highlight.fields.accountAvgWatchDuration',
  },
  {
    value: 'completionRate',
    labelKey: 'activity.highlight.fields.accountCompletionRate',
  },
];

const OTHER_HIGHLIGHT_FIELDS = [
  { value: 'exposures', labelKey: 'activity.highlight.fields.exposures' },
  { value: 'views', labelKey: 'activity.highlight.fields.views' },
  { value: 'likes', labelKey: 'activity.highlight.fields.likes' },
  { value: 'comments', labelKey: 'activity.highlight.fields.comments' },
  { value: 'collects', labelKey: 'activity.highlight.fields.collects' },
  { value: 'shares', labelKey: 'activity.highlight.fields.shares' },
  {
    value: 'fansIncrements',
    labelKey: 'activity.highlight.fields.fansIncrements',
  },
  { value: 'interactions', labelKey: 'activity.highlight.fields.interactions' },
  {
    value: 'interactionRate',
    labelKey: 'activity.highlight.fields.interactionRate',
  },
  { value: 'clickRate', labelKey: 'activity.highlight.fields.clickRate' },
  {
    value: 'avgWatchDuration',
    labelKey: 'activity.highlight.fields.avgWatchDuration',
  },
  { value: 'completeRate', labelKey: 'activity.highlight.fields.completeRate' },
  {
    value: 'sourceHomepage',
    labelKey: 'activity.highlight.fields.sourceHomepage',
  },
  { value: 'weightScore', labelKey: 'activity.highlight.fields.weightScore' },
];

const groupOptions = ref<any[]>([]);
const timeRange = ref<string | null>(null);
const customizePanelVisible = ref(false);
const highlightPanelVisible = ref(false);
const isSavingPoints = ref(false);
const highlightConditions = ref([
  { color: '#C4A3E8', enabled: false, field: '', operator: 'gt', value: '' },
]);

const localFilters = computed(() => props.filters);

const dateRangeModel = computed({
  get() {
    const s = localFilters.value.startTime;
    const e = localFilters.value.endTime;
    if (!s || !e) return undefined;
    return [dayjs(s).toDate(), dayjs(e).toDate()];
  },
  set(val: [Date, Date] | undefined) {
    if (val && Array.isArray(val) && val.length === 2) {
      localFilters.value.startTime = dayjs(val[0]);
      localFilters.value.endTime = dayjs(val[1]);
      timeRange.value = null;
    } else {
      localFilters.value.startTime = null;
      localFilters.value.endTime = null;
    }
  },
});

const highlightFieldOptions = computed(() => {
  const source =
    props.currentTab === 'account'
      ? ACCOUNT_HIGHLIGHT_FIELDS
      : OTHER_HIGHLIGHT_FIELDS;
  return source.map((field) => ({
    label: $t(field.labelKey),
    value: field.value,
  }));
});

function getCustomizeTitle() {
  if (props.isCommunityTab) return $t('activity.filter.dataCustomizeCommunity');
  if (props.isDynamicTab) return $t('activity.filter.dataCustomizeOther');
  return props.currentTab === 'account'
    ? $t('activity.filter.dataCustomizeAccount')
    : $t('activity.filter.dataCustomizeHotPost');
}

async function loadGroupOptions() {
  try {
    const res: any = await getSuitePageApi({ current: 1, size: 10000 });
    groupOptions.value = res?.data?.records || [];
  } catch {
    groupOptions.value = [];
  }
}

function applyTimeRange(preset: string) {
  const now = dayjs();
  if (preset === '24H') {
    localFilters.value.startTime = now.subtract(24, 'hour');
    localFilters.value.endTime = now;
  } else if (preset === '7D') {
    localFilters.value.startTime = now.subtract(7, 'day');
    localFilters.value.endTime = now;
  } else if (preset === '30D') {
    localFilters.value.startTime = now.subtract(30, 'day');
    localFilters.value.endTime = now;
  }
}

function applyHighlightConditions() {
  const valid = highlightConditions.value.filter((item) => {
    if (!item.enabled) return false;
    if (!item.field) return false;
    if (!item.operator) return false;
    if (
      item.operator !== 'empty' &&
      (item.value === null || item.value === undefined || item.value === '')
    )
      return false;
    return true;
  });
  emit('update-highlight-conditions', valid);
}

function handleSearch() {
  applyHighlightConditions();
  emit('search');
}

function resetFilterFields(options: { clearGroupName?: boolean } = {}) {
  const { clearGroupName = true } = options;
  timeRange.value = null;
  localFilters.value.suiteName = [];
  localFilters.value.accountId = '';
  localFilters.value.deviceNum = '';
  localFilters.value.deviceIp = '';
  localFilters.value.startTime = null;
  localFilters.value.endTime = null;
  localFilters.value.highlight = '';
  localFilters.value.tag = undefined;
  if (clearGroupName) {
    localFilters.value.groupName = undefined;
  }
  localFilters.value.collectionTime = null;
  localFilters.value.rankCondition = null;
  resetHighlightConditions();
}

function handleReset() {
  resetFilterFields({ clearGroupName: false });
  emit('search');
}

function resetHighlightConditions() {
  highlightConditions.value = [
    { color: '#C4A3E8', enabled: false, field: '', operator: 'gt', value: '' },
  ];
  applyHighlightConditions();
}

function resetAllFilters() {
  resetFilterFields();
}

function handleFieldChange() {
  emit('update-columns', props.customizeConfig);
}

function clearInvalidHighlightFields() {
  const validFields = highlightFieldOptions.value.map((item) => item.value);
  highlightConditions.value.forEach((condition) => {
    if (condition.field && !validFields.includes(condition.field)) {
      condition.field = '';
      condition.enabled = false;
    }
  });
}

function addCondition() {
  highlightConditions.value.push({
    color: '#C4A3E8',
    enabled: true,
    field: '',
    operator: 'gt',
    value: '',
  });
}

function deleteCondition(index: number) {
  highlightConditions.value.splice(index, 1);
}

function showColorPicker(_index: number, e: MouseEvent) {
  const target = e.currentTarget as HTMLElement;
  const input = target?.querySelector?.(
    'input[type="color"]',
  ) as HTMLInputElement | null;
  input?.click();
}

function toggleHighlightPanel(e?: Event) {
  e?.stopPropagation();
  highlightPanelVisible.value = !highlightPanelVisible.value;
}

function closeHighlightPanel() {
  highlightPanelVisible.value = false;
  applyHighlightConditions();
}

function getCustomType() {
  // 酷安仅热榜使用专用 HOTLIST；酷安热帖与其他平台热帖一致使用 HOTPOST
  if (props.isCoolApp && props.currentTab === 'hotRank') return 'HOTLIST';
  if (props.isCommunityTab) return 'ANALYSIS';
  if (props.isDynamicTab) return 'OTHER';
  return props.currentTab === 'account' ? 'ACCOUNT' : 'HOTPOST';
}

async function saveSelectedPoints() {
  if (isSavingPoints.value) return;
  isSavingPoints.value = true;
  try {
    const pointIds: string[] = [];
    (props.customizeConfig || []).forEach((category) => {
      (category.fields || []).forEach((field: any) => {
        if (field.checked && field.id) pointIds.push(field.id);
      });
    });
    await activitySavePointsApi({
      appId: props.currentPlatform,
      custom: getCustomType(),
      pointIds,
    });
  } catch {
    ElMessage.warning($t('activity.messages.saveCustomFailed'));
  } finally {
    isSavingPoints.value = false;
  }
}

async function closeAndSave() {
  if (!customizePanelVisible.value) return;
  await saveSelectedPoints();
  customizePanelVisible.value = false;
}

function handleDocumentClick(e: MouseEvent) {
  const target = e.target as Node;
  const root = document.querySelector('.filter-section');
  if (!root) return;
  const panel = root.querySelector('.highlight-dropdown-panel');
  const inputWrap = root.querySelector('.highlight-input-wrapper');
  const customizeBtn = root.querySelector('.customize-wrapper .el-button');
  const customizePanel = root.querySelector('.customize-dropdown-panel');
  const popEl = (e.target as HTMLElement)?.closest?.('.el-popper');
  if (popEl) return;
  if (customizeBtn?.contains(target)) return;
  if (customizePanel?.contains(target)) return;
  if (inputWrap?.contains(target)) return;
  if (panel?.contains(target)) return;
  if (highlightPanelVisible.value) {
    highlightPanelVisible.value = false;
    applyHighlightConditions();
  }
  if (customizePanelVisible.value) {
    void closeAndSave();
  }
}

watch(timeRange, (value) => {
  if (value) applyTimeRange(value);
});

watch(
  () => props.currentPlatform,
  () => {
    resetHighlightConditions();
    clearInvalidHighlightFields();
  },
);

watch(
  () => props.currentTab,
  () => clearInvalidHighlightFields(),
);

watch(
  () => props.isDynamicTab,
  () => clearInvalidHighlightFields(),
);

onMounted(() => {
  void loadGroupOptions();
  document.addEventListener('click', handleDocumentClick);
});

onBeforeUnmount(() => {
  customizePanelVisible.value = false;
  highlightPanelVisible.value = false;
  document.removeEventListener('click', handleDocumentClick);
});

defineExpose({
  closeAndSave,
  resetAllFilters,
  resetHighlightConditions,
  timeRange,
});
</script>

<template>
  <div class="filter-section">
    <div class="filter-row">
      <!-- 酷安热榜：专用筛选（更新时间/排行条件/账号/模糊搜索）；酷安热帖走通用筛选 -->
      <template v-if="isCoolApp && currentTab === 'hotRank'">
        <div class="filter-item">
          <label>{{ $t('activity.filter.updateTimeLabel') }}</label>
          <el-date-picker
            v-model="localFilters.collectionTime"
            type="date"
            value-format="YYYY-MM-DD"
            :placeholder="$t('activity.filter.datePlaceholder')"
            class="w-200"
            clearable
          />
        </div>
        <div class="filter-item">
          <label>{{ $t('activity.filter.rankConditionLabel') }}</label>
          <el-input-number
            v-model="localFilters.rankCondition"
            :min="1"
            :max="50"
            :placeholder="$t('activity.filter.rankConditionPlaceholder')"
            class="w-200"
            controls-position="right"
            @keyup.enter="handleSearch"
          />
        </div>
        <div class="filter-item">
          <label>{{ $t('activity.filter.accountLabel') }}</label>
          <el-input
            v-model="localFilters.accountId"
            class="w-200"
            clearable
            :placeholder="$t('activity.filter.accountPlaceholder')"
            @keyup.enter="handleSearch"
          />
        </div>
        <div class="filter-item">
          <label>{{ $t('activity.filter.fuzzySearchLabel') }}</label>
          <el-input
            v-model="localFilters.highlight"
            class="w-200"
            clearable
            :placeholder="$t('activity.filter.titleContentPlaceholder')"
            @keyup.enter="handleSearch"
          />
        </div>
      </template>

      <!-- 默认平台 -->
      <template v-else>
        <div class="filter-item">
          <label>{{ $t('activity.filter.groupLabel') }}</label>
          <div class="w-250">
            <GroupSelect
              v-model="localFilters.suiteName"
              multiple
              filterable
              clearable
              collapse-tags
              collapse-tags-tooltip
              :disabled="isDynamicTab"
              :options="groupOptions"
              label-field="suiteName"
              value-field="id"
              :placeholder="$t('activity.filter.groupPlaceholder')"
            />
          </div>
        </div>
        <div class="filter-item">
          <label>{{ $t('activity.filter.accountLabel') }}</label>
          <el-input
            v-model="localFilters.accountId"
            class="w-200"
            clearable
            :disabled="isDynamicTab"
            :placeholder="$t('activity.filter.accountPlaceholder')"
            @keyup.enter="handleSearch"
          />
        </div>
        <div class="filter-item">
          <label>{{ $t('activity.filter.deviceLabel') }}</label>
          <el-input
            v-model="localFilters.deviceNum"
            class="w-200"
            clearable
            :disabled="isDynamicTab"
            :placeholder="$t('activity.filter.devicePlaceholder')"
            @keyup.enter="handleSearch"
          />
        </div>

        <div class="filter-item filter-item--time">
          <label>{{ $t('activity.filter.timeRangeLabel') }}</label>
          <el-radio-group v-model="timeRange" class="preset-radios">
            <el-radio-button value="24H">24H</el-radio-button>
            <el-radio-button value="7D">7D</el-radio-button>
            <el-radio-button value="30D">30D</el-radio-button>
          </el-radio-group>
          <el-date-picker
            v-model="dateRangeModel"
            type="datetimerange"
            range-separator="—"
            :start-placeholder="$t('activity.filter.datePlaceholderStart')"
            :end-placeholder="$t('activity.filter.datePlaceholderEnd')"
            format="YYYY-MM-DD HH:mm:ss"
            class="range-picker"
            :default-time="[
              new Date(2000, 0, 1, 0, 0, 0),
              new Date(2000, 0, 1, 23, 59, 59),
            ]"
          />
        </div>

        <div v-if="isCommunityTab" class="filter-item">
          <label>{{ $t('activity.filter.tagLabel') }}</label>
          <TagCascader
            v-model="localFilters.tag"
            class="w-200"
            :placeholder="$t('activity.filter.tagPlaceholder')"
          />
        </div>

        <div v-if="!isCommunityTab" class="filter-item highlight-wrapper">
          <label>{{ $t('activity.filter.highlightLabel') }}</label>
          <div class="highlight-input-wrapper">
            <el-tooltip
              class="highlight-readonly-tooltip"
              :content="
                localFilters.highlight ||
                $t('activity.filter.highlightPlaceholder')
              "
              placement="top"
              :show-after="200"
              :disabled="!localFilters.highlight"
            >
              <el-input
                v-model="localFilters.highlight"
                class="w-200 highlight-readonly"
                readonly
                clearable
                :placeholder="$t('activity.filter.highlightPlaceholder')"
                @click="toggleHighlightPanel"
              >
                <template #suffix>
                  <el-icon
                    class="filter-suffix"
                    @click.stop="toggleHighlightPanel"
                  >
                    <Filter />
                  </el-icon>
                </template>
              </el-input>
            </el-tooltip>

            <div
              v-show="highlightPanelVisible"
              class="highlight-dropdown-panel"
              @click.stop
            >
              <div class="panel-header">
                <span class="panel-title">{{
                  $t('activity.filter.highlightPanelTitle')
                }}</span>
                <div class="panel-header-icons">
                  <el-icon class="help-icon"><QuestionFilled /></el-icon>
                  <el-icon class="close-icon" @click="closeHighlightPanel"
                    ><Close
                  /></el-icon>
                </div>
              </div>
              <div class="highlight-config">
                <div
                  v-for="(condition, index) in highlightConditions"
                  :key="index"
                  class="condition-row"
                >
                  <el-checkbox v-model="condition.enabled" />
                  <div
                    class="color-picker"
                    :style="{ backgroundColor: condition.color }"
                    @click="showColorPicker(index, $event)"
                  >
                    <input
                      v-model="condition.color"
                      type="color"
                      class="color-input"
                    />
                  </div>
                  <el-select
                    v-model="condition.field"
                    class="field-select"
                    size="small"
                    show-overflow-tooltip
                    :placeholder="
                      $t('activity.filter.highlightFieldPlaceholder')
                    "
                  >
                    <el-option
                      v-for="field in highlightFieldOptions"
                      :key="field.value"
                      :label="field.label"
                      :value="field.value"
                    />
                  </el-select>
                  <el-select
                    v-model="condition.operator"
                    class="op-select"
                    size="small"
                    show-overflow-tooltip
                    :placeholder="
                      $t('activity.filter.highlightOperatorPlaceholder')
                    "
                  >
                    <el-option
                      value="gt"
                      :label="$t('activity.highlight.operators.gt')"
                    />
                    <el-option
                      value="lt"
                      :label="$t('activity.highlight.operators.lt')"
                    />
                    <el-option
                      value="eq"
                      :label="$t('activity.highlight.operators.eq')"
                    />
                    <el-option
                      value="empty"
                      :label="$t('activity.highlight.operators.empty')"
                    />
                  </el-select>
                  <el-input
                    v-model="condition.value"
                    size="small"
                    class="val-input"
                    :placeholder="
                      $t('activity.filter.highlightValuePlaceholder')
                    "
                    :disabled="condition.operator === 'empty'"
                  />
                  <el-icon
                    v-if="highlightConditions.length > 1"
                    class="delete-icon"
                    @click.stop="deleteCondition(index)"
                  >
                    <Close />
                  </el-icon>
                </div>
                <div class="add-condition" @click="addCondition">
                  <el-icon><Plus /></el-icon>
                  <span>{{ $t('activity.filter.highlightAddCondition') }}</span>
                </div>
              </div>
            </div>
          </div>
        </div>
      </template>

      <div class="filter-submit-actions">
        <el-button type="primary" @click="handleSearch">
          <el-icon class="btn-icon"><Search /></el-icon>
          {{ $t('common.search') }}
        </el-button>
        <el-button @click="handleReset">
          <el-icon class="btn-icon"><Refresh /></el-icon>
          {{ $t('common.reset') }}
        </el-button>
      </div>

      <div class="filter-actions">
        <div class="customize-wrapper" @click.stop>
          <el-button
            type="primary"
            plain
            @click.stop="customizePanelVisible = !customizePanelVisible"
          >
            <el-icon class="btn-icon"><Setting /></el-icon>
            {{ $t('activity.filter.dataCustomizeButton') }}
          </el-button>
          <div
            v-show="customizePanelVisible"
            class="customize-dropdown-panel"
            @click.stop
          >
            <div class="panel-header">
              <span class="panel-title">{{ getCustomizeTitle() }}</span>
              <el-icon
                class="close-icon"
                @click="customizePanelVisible = false"
              >
                <Close />
              </el-icon>
            </div>
            <div class="customize-config">
              <div
                v-for="category in customizeConfig"
                :key="category.categoryKey"
                class="category-section"
              >
                <div class="category-title">{{ category.category }}</div>
                <div class="fields-grid">
                  <div
                    v-for="field in category.fields"
                    :key="field.key"
                    class="field-item"
                  >
                    <el-checkbox
                      v-model="field.checked"
                      @change="handleFieldChange"
                    >
                      <el-tooltip
                        :content="field.label"
                        placement="top"
                        :show-after="300"
                      >
                        <span class="field-label">{{ field.label }}</span>
                      </el-tooltip>
                    </el-checkbox>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
        <el-button type="primary" plain @click="emit('export')">{{
          $t('activity.filter.exportButton')
        }}</el-button>
      </div>
    </div>
  </div>
</template>

<style scoped lang="less">
.filter-section {
  padding: 16px;
  background: var(--el-bg-color);
  border-bottom: 1px solid var(--el-border-color);
}

.filter-row {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  align-items: center;
}

.filter-submit-actions {
  display: flex;
  gap: 12px;
  align-items: center;
}

.filter-submit-actions .el-button + .el-button {
  margin-left: 0;
}

.filter-item {
  display: flex;
  align-items: center;
  gap: 8px;

  label {
    margin: 0;
    font-size: 14px;
    color: #666;
    white-space: nowrap;
  }
}

.filter-item--time {
  flex-wrap: wrap;
  row-gap: 8px;
}

.w-200 {
  width: 200px;
}

.w-250 {
  width: 250px;
}

.range-picker {
  width: 380px;
  margin-left: 8px;
}

.preset-radios {
  :deep(.el-radio-button__inner) {
    color: var(--el-text-color-regular);
    background: var(--el-fill-color-light);
    border-color: var(--el-border-color);
    box-shadow: none;
  }

  :deep(.el-radio-button__original-radio:checked + .el-radio-button__inner) {
    color: var(--el-text-color-primary);
    background: var(--el-fill-color);
    border-color: var(--el-border-color);
    font-weight: 500;
    box-shadow: none;
  }
}

.highlight-wrapper {
  position: relative;
}

.highlight-input-wrapper {
  position: relative;
}

.highlight-readonly-tooltip {
  display: inline-block;
  width: 200px;
  max-width: 100%;
  vertical-align: middle;
}

.highlight-readonly {
  cursor: pointer;
}

.filter-suffix {
  cursor: pointer;
  color: #909399;

  &:hover {
    color: var(--el-color-primary);
  }
}

.highlight-dropdown-panel {
  position: absolute;
  top: calc(100% + 4px);
  left: 0;
  z-index: 1000;
  box-sizing: border-box;
  min-width: min(580px, calc(100vw - 32px));
  max-width: calc(100vw - 24px);
  padding: 16px;
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  box-shadow: 0 2px 8px rgb(0 0 0 / 15%);

  .panel-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding-bottom: 12px;
    margin-bottom: 16px;
    border-bottom: 1px solid var(--el-border-color);

    .panel-title {
      font-size: 16px;
      font-weight: 500;
      color: var(--el-text-color-primary);
    }

    .panel-header-icons {
      display: flex;
      gap: 12px;
      align-items: center;

      .help-icon {
        font-size: 14px;
        color: var(--el-text-color-secondary);
        cursor: pointer;

        &:hover {
          color: var(--el-color-primary);
        }
      }

      .close-icon {
        font-size: 16px;
        color: var(--el-text-color-secondary);
        cursor: pointer;

        &:hover {
          color: var(--el-color-danger);
        }
      }
    }
  }

  .highlight-config {
    max-width: 100%;
    overflow-x: auto;
    overflow-y: visible;
    padding-bottom: 2px;
  }

  .condition-row {
    display: flex;
    flex-wrap: nowrap;
    gap: 8px;
    align-items: center;
    width: max-content;
    min-width: 100%;
    margin-bottom: 12px;

    .color-picker {
      position: relative;
      flex-shrink: 0;
      width: 28px;
      height: 28px;
      cursor: pointer;
      border: 1px solid var(--el-border-color);
      border-radius: 4px;
      transition: all 0.3s;

      &:hover {
        border-color: var(--el-color-primary);
        box-shadow: 0 0 0 2px rgb(64 158 255 / 20%);
      }

      .color-input {
        position: absolute;
        width: 0;
        height: 0;
        opacity: 0;
      }
    }

    .field-select {
      flex: 0 0 auto;
      width: 200px;
      min-width: 160px;
    }

    .op-select {
      flex: 0 0 auto;
      width: 110px;
      min-width: 96px;
    }

    .val-input {
      flex: 0 0 auto;
      width: 120px;
      min-width: 96px;
    }

    .delete-icon {
      flex-shrink: 0;
      font-size: 16px;
      color: #999;
      cursor: pointer;

      &:hover {
        color: var(--el-color-danger);
      }
    }
  }

  .add-condition {
    display: inline-flex;
    gap: 8px;
    align-items: center;
    margin-top: 8px;
    font-size: 14px;
    color: var(--el-color-primary);
    cursor: pointer;

    &:hover {
      opacity: 0.85;
    }
  }
}

.filter-actions {
  display: flex;
  gap: 8px;
  margin-left: auto;
}

.customize-wrapper {
  position: relative;
  display: inline-block;
}

.customize-dropdown-panel {
  position: absolute;
  top: calc(100% + 4px);
  right: 0;
  z-index: 1000;
  min-width: 480px;
  max-width: 600px;
  max-height: 600px;
  padding: 12px 16px;
  overflow-y: auto;
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  box-shadow: 0 2px 8px rgb(0 0 0 / 15%);

  .panel-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding-bottom: 10px;
    margin-bottom: 12px;
    border-bottom: 1px solid var(--el-border-color);

    .panel-title {
      font-size: 16px;
      font-weight: 500;
      color: var(--el-text-color-primary);
    }

    .close-icon {
      font-size: 16px;
      color: var(--el-text-color-secondary);
      cursor: pointer;

      &:hover {
        color: var(--el-color-danger);
      }
    }
  }

  .category-section {
    margin-bottom: 16px;

    &:last-child {
      margin-bottom: 0;
    }

    .category-title {
      margin-bottom: 4px;
      padding-left: 8px;
      font-size: 14px;
      font-weight: 600;
      color: var(--el-text-color-primary);
    }

    .fields-grid {
      display: grid;
      grid-template-columns: repeat(3, minmax(120px, 1fr));
      gap: 8px 12px;
      padding: 2px 12px;

      .field-item {
        :deep(.el-checkbox__label) {
          display: inline-block;
          max-width: 100%;
          overflow: hidden;
          font-size: 13px;
          text-overflow: ellipsis;
          white-space: nowrap;
          vertical-align: middle;
        }

        .field-label {
          display: inline-block;
          max-width: 140px;
          overflow: hidden;
          text-overflow: ellipsis;
        }
      }
    }
  }
}

.btn-icon {
  margin-right: 4px;
  vertical-align: middle;
}
</style>
