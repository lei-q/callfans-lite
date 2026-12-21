<script lang="ts" setup>
import {
  computed,
  inject,
  onMounted,
  onUnmounted,
  reactive,
  ref,
  watch,
} from 'vue';
import { $t } from '@vben/locales';
import { ElMessage, ElMessageBox } from 'element-plus';
import { Delete, Edit, Message } from '#/components/AppIcon/element-plus';
import draggable from 'vuedraggable';

import type { TopicItem, TagItem } from '../types/event-form';
import TopicFormDialog from './TopicFormDialog.vue';
import { useQueueJumpCooldown } from '../composables/useQueueJumpCooldown';
import { adjustPercentages, normalizeTo100 } from '../topicPercentage';
import {
  deleteTopicTemplate,
  instantiateTemplate,
  loadTopicTemplates,
  saveTopicTemplate,
  topicMatchesKeyword,
  type TopicPoolTemplate,
} from '../topicPool';
import { formatTextareaCount } from '#/views/DispatchCenter/components/multi-track-timeline/utils';
import {
  getDispatchDevicePoolLabelApi,
  clearDispatchScreenDominanceApi,
} from '#/api';
import { storeToRefs } from 'pinia';

import { useDictStore, useDispatchTaskStore } from '#/store';
import {
  resolveCancelDominanceTarget,
  resolveScreenDominance,
} from '../eventFlags';
const dispatchStore = useDispatchTaskStore();
const dictStore = useDictStore();
/** 话题默认值 — 新增时展开，确保字段变更时无需同步修改赋值逻辑 */
const DEFAULT_TOPIC: Omit<TopicItem, 'id'> = {
  name: '',
  percentage: 50,
  completed: 0,
  total: 100,
  // matchTag: 'weight',
  deviceType: 'random',
  devices: [],
  expansionMode: 'MAX_CYCLE',
  expansionCount: undefined,
  presetTopicPoolMode: 'manual',
  presetTopicPoolContent: '',
  presetTopicPoolContentNum: 0,
};

const props = defineProps<{
  modelValue: TopicItem[];
  projectStatus?: string;
  eventId?: string;
}>();
const emit = defineEmits<{ 'update:modelValue': [value: TopicItem[]] }>();
/** 设备池标签列表 */
const tagList = ref<TagItem[]>([]);

/** 扩展模式选项 */
const expansionModeOptions = computed(() =>
  dictStore.getDictOptions('EXPANSION_MODE'),
);
/** 是否显示队列跳跃按钮：项目状态为 EXECUTING（执行中）且存在 eventId */
const showQueueJump = computed(
  () => props.projectStatus === 'EXECUTING' && !!props.eventId,
);
const { eventFlags, selectedProjectDetail, timelineEvents } =
  storeToRefs(dispatchStore);

/** 插队霸屏处理函数（由 EventFormDrawer 或 strategy-command-console/ContentStrategy provide） */
const handleImmediateQueueJump = inject<
  (topicName: string, topicId: string) => Promise<boolean>
>('handleImmediateQueueJump', async () => false);

const topics = computed({
  get: () => props.modelValue,
  set: (val: TopicItem[]) => emit('update:modelValue', val),
});

const activeNames = ref<string[]>(['topicConsole']);
const detailActive = ref<string[]>([]);
const isOpenCollapse = ref<boolean>(false);

/** 详细配置面板当前模式：true=编辑态，false=预览态（仅对现有话题有效，新建话题始终为编辑态） */
const isDetailEditing = ref<boolean>(false);

// ==================== Slider 本地值（避免 :model-value 强制回弹） ====================
/** 每个话题 slider 的本地拖拽值，独立于 props.modelValue */
const sliderValues = reactive<Record<string, number>>({});

// 同步外部 props 变化到 sliderValues
watch(
  () => topics.value,
  (newTopics) => {
    for (const t of newTopics) {
      sliderValues[t.id] = t.percentage;
    }
  },
  { immediate: true, deep: true },
);

/** 当前选中的话题 ID（用于插队霸屏等功能） */
const selectedTopicId = ref<string | null>(null);

// ==================== 插队霸屏冷却状态 ====================
// 冷却记录持久化在 sessionStorage，多实例共享；逻辑见 composables/useQueueJumpCooldown.ts

const {
  clearCooldown,
  cooldownRemaining,
  cooldownTopicIds,
  isAnyCooldown,
  isQueueJumpCooldown,
  mount: mountCooldown,
  queueJumpCooldownSeconds,
  startCooldown,
  unmount: unmountCooldown,
} = useQueueJumpCooldown(() => props.eventId);

// ==================== 霸屏状态（以后端 screenDominance 为准） ====================
// 事件 WS / queryEventList 的 screenDominance、screenDominanceTopicId；冷却倒计时仅作辅助。
const dominance = computed(() =>
  resolveScreenDominance(eventFlags.value, timelineEvents.value, props.eventId),
);
/** 正在霸屏的话题 ID（后端 topicId） */
const dominantTopicId = computed(() =>
  dominance.value.active ? dominance.value.topicId : null,
);
/** 霸屏中但后端取不到话题 id：标识放在事件级（话题列表顶部横幅） */
const eventLevelDominance = computed(
  () => dominance.value.active && !dominance.value.topicId,
);
const cancelDominance = computed(() =>
  resolveCancelDominanceTarget(
    dominance.value,
    [...cooldownTopicIds.value][0],
    topics.value,
  ),
);

const topicFormRef = ref<InstanceType<typeof TopicFormDialog>>();
const editingTopic = ref<TopicItem | null>(null);

function generateId(): string {
  return `topic-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`;
}

function openNewTopic() {
  selectedTopicId.value = null;
  editingTopic.value = null;
  isOpenCollapse.value = true;
  detailActive.value = ['detailConfig'];
  isDetailEditing.value = true; // 新建话题直接进入编辑态
}

function openEditTopic(topic: TopicItem) {
  if (cooldownRemaining[topic.id] > 0) {
    ElMessage.warning($t('dispatchCenter.topic.cooldownEditDisabled'));
    return;
  }
  editingTopic.value = topic;
  isOpenCollapse.value = true;
  detailActive.value = ['detailConfig'];
  isDetailEditing.value = false; // 点击已有话题时进入预览态
}

/** 从预览态切换到编辑态 */
function enterEditMode() {
  if (!editingTopic.value) return;
  isDetailEditing.value = true;
}

function handleSave(values: Partial<TopicItem>) {
  if (!values.name?.trim()) return;

  const newPercentage = values.percentage ?? 50;

  if (editingTopic.value) {
    // 编辑模式 — 展开原值 + values，再同比调整其他
    const updated = topics.value.map((t) =>
      t.id === editingTopic.value!.id
        ? { ...t, ...values, percentage: newPercentage }
        : t,
    );
    const result = adjustPercentages(
      updated,
      editingTopic.value!.id,
      newPercentage,
    );
    emit('update:modelValue', result);
    // 同步 editingTopic 为保存后的最新数据，确保预览态显示正确
    editingTopic.value =
      result.find((t) => t.id === editingTopic.value!.id) ?? editingTopic.value;
  } else {
    // 新增模式 — 默认值 + values，其他话题同比调整到 ≤ 100 - newPercentage
    const newId = generateId();
    const newTopic: TopicItem = {
      ...DEFAULT_TOPIC,
      ...values,
      id: newId,
      percentage: newPercentage,
    };
    const adjusted = adjustPercentages(topics.value, null, newPercentage);
    // 新话题保持用户设定的占比，其余按比例补足，保证总和 = 100%
    emit(
      'update:modelValue',
      normalizeTo100([...adjusted, newTopic], newId),
    );
    editingTopic.value = null;
    isOpenCollapse.value = false;
  }
  // 保存后切换至预览态（保持 detail-collapse 打开）
  isDetailEditing.value = false;
}

function handleCancel() {
  // 编辑已有话题时，取消操作回退到预览态；新建话题时关闭面板
  if (editingTopic.value) {
    isDetailEditing.value = false;
    // 恢复为原始编辑话题（取消表单中的修改）
    fillFormForCancel(editingTopic.value);
  } else {
    isOpenCollapse.value = false;
    detailActive.value = [];
  }
}

/** 取消编辑时重新填充表单为原始话题数据（通过浅克隆触发 TopicFormDialog 的 watch 重新填充） */
function fillFormForCancel(topic: TopicItem) {
  editingTopic.value = { ...topic };
}

async function deleteTopic(topic: TopicItem) {
  try {
    await ElMessageBox.confirm(
      $t('dispatchCenter.topic.deleteConfirm', { name: topic.name }),
      $t('dispatchCenter.topic.deleteTitle'),
      {
        confirmButtonText: $t('dispatchCenter.common.confirm'),
        cancelButtonText: $t('dispatchCenter.common.cancel'),
        type: 'warning',
      },
    );
    // 删除后剩余话题自动归一到 100%
    emit(
      'update:modelValue',
      normalizeTo100(topics.value.filter((t) => t.id !== topic.id)),
    );
    if (selectedTopicId.value === topic.id) {
      selectedTopicId.value = null;
    }
    isOpenCollapse.value = false;
    detailActive.value = [];
  } catch {
    /* cancelled */
  }
}

function handleTopicPercentageChange(topic: TopicItem, newPercentage: number) {
  // 无变化跳过，避免多余重渲染
  if (topic.percentage === newPercentage) return;
  const updated = topics.value.map((t) =>
    t.id === topic.id ? { ...t, percentage: newPercentage } : t,
  );
  const result = adjustPercentages(updated, topic.id, newPercentage);
  // 仅当数据实际变化时才 emit
  const changed = result.some(
    (t, i) => t.percentage !== topics.value[i].percentage,
  );
  if (changed) {
    emit('update:modelValue', result);
    // 同步更新 editingTopic，确保预览面板的占比信息与 slider 调整后一致
    // 注意：adjustPercentages 可能缩放其他话题的占比，因此只要 editingTopic 存在就同步
    if (editingTopic.value) {
      const updatedEditing = result.find(
        (t) => t.id === editingTopic.value!.id,
      );
      if (updatedEditing) {
        editingTopic.value = updatedEditing;
      }
    }
  }
}

function getProgressPercentage(t: TopicItem): number {
  return t.total === 0 ? 0 : Math.round((t.completed / t.total) * 100);
}

/** 拖拽排序回调 — vuedraggable 的 @change 事件 */
function handleDragChange() {
  // v-model 已自动更新 topics 顺序，无需额外处理
}

/** 选中/取消选中话题 */
function handleSelectTopic(topic: TopicItem) {
  selectedTopicId.value = topic.id;
}

/**
 * 插队霸屏（含插队霸屏逻辑）
 *
 * 将事件时间移至当前时间（保持原时长），处理轨道冲突，然后调用霸屏 API。
 * 执行成功后该话题进入 10 秒冷却期。
 */
async function handleQueueJump() {
  if (!selectedTopicId.value) {
    ElMessage.warning($t('dispatchCenter.topic.selectFirst'));
    return;
  }
  const topic = topics.value.find((t) => t.id === selectedTopicId.value);
  if (!topic) {
    selectedTopicId.value = null;
    return;
  }

  try {
    await ElMessageBox.confirm(
      $t('dispatchCenter.topic.queueJumpConfirm', { name: topic.name }),
      $t('dispatchCenter.topic.queueJumpTitle'),
      {
        confirmButtonText: $t('dispatchCenter.topic.confirmExecute'),
        cancelButtonText: $t('dispatchCenter.common.cancel'),
        type: 'warning',
      },
    );
    // 执行插队霸屏（时间偏移 + API 调用均由 EventFormDrawer 处理）
    const success = await handleImmediateQueueJump(topic.name, topic.id);
    if (success) {
      startCooldown(topic.id);
    }
    selectedTopicId.value = null;
  } catch {
    // 用户取消
  }
}

/** 取消霸屏：目标以后端霸屏话题为准（冷却话题为辅助），topicId 为 null 时按事件级取消 */
async function handleCancelQueueJump() {
  const { topic, visible } = cancelDominance.value;
  if (!visible || !props.eventId) return;
  const name = topic?.name;

  try {
    await ElMessageBox.confirm(
      topic
        ? $t('dispatchCenter.topic.cancelQueueJumpConfirm', { name })
        : $t('dispatchCenter.topic.cancelQueueJumpConfirmEvent'),
      $t('dispatchCenter.topic.cancelQueueJumpTitle'),
      {
        confirmButtonText: $t('dispatchCenter.common.confirm'),
        cancelButtonText: $t('dispatchCenter.common.cancel'),
        type: 'warning',
      },
    );
    await clearDispatchScreenDominanceApi({ eventId: props.eventId });
    // 清除本事件所有冷却倒计时（含本地辅助状态）
    for (const id of [...cooldownTopicIds.value]) clearCooldown(id);
    if (topic) clearCooldown(topic.id);
    ElMessage.success(
      topic
        ? $t('dispatchCenter.topic.cancelQueueJumpSuccess', { name })
        : $t('dispatchCenter.topic.cancelQueueJumpEventSuccess'),
    );
  } catch {
    // 用户取消
  }
}

/** 重置内部状态 — 供父组件 reset 时调用 */
function reset() {
  selectedTopicId.value = null;
  isOpenCollapse.value = false;
  detailActive.value = [];
  editingTopic.value = null;
}

async function getTagList() {
  try {
    const res = await getDispatchDevicePoolLabelApi({
      projectId: selectedProjectDetail.value?.projectId || '',
    });
    if (res.code === 200) {
      tagList.value = res.data || [];
    }
  } catch (error) {
    console.error('获取设备池标签失败:', error);
  }
}

function formatTagList(tags: string[]) {
  return tags
    .map((tag) => tagList.value.find((t) => t.tagId === tag)?.tagName || tag)
    .join(', ');
}

// ==================== 话题池搜索 / 模板 ====================

/** 关键字过滤（话题名 / 话题池内容）；过滤时仅隐藏，不改变数据顺序 */
const topicKeyword = ref('');
function isTopicVisible(topic: TopicItem): boolean {
  return topicMatchesKeyword(topic, topicKeyword.value);
}
const visibleTopicCount = computed(
  () => topics.value.filter((t) => isTopicVisible(t)).length,
);

/**
 * 模板存储在浏览器 localStorage，按项目隔离。
 * 注意：仅本机可见，换浏览器 / 清缓存 / 换电脑后不可用。
 */
const templateProjectId = computed(
  () => selectedProjectDetail.value?.projectId as string | undefined,
);
const templates = ref<TopicPoolTemplate[]>([]);
function refreshTemplates() {
  templates.value = loadTopicTemplates(
    typeof localStorage === 'undefined' ? undefined : localStorage,
    templateProjectId.value,
  );
}
watch(templateProjectId, refreshTemplates, { immediate: true });

async function handleSaveTemplate() {
  if (topics.value.length === 0) {
    ElMessage.warning($t('dispatchCenter.topic.templateEmpty'));
    return;
  }
  try {
    const { value } = await ElMessageBox.prompt(
      $t('dispatchCenter.topic.templateNamePrompt'),
      $t('dispatchCenter.topic.saveTemplate'),
      {
        confirmButtonText: $t('dispatchCenter.common.confirm'),
        cancelButtonText: $t('dispatchCenter.common.cancel'),
        inputPattern: /\S+/,
        inputErrorMessage: $t('dispatchCenter.topic.templateNameRequired'),
      },
    );
    const ok = saveTopicTemplate(
      typeof localStorage === 'undefined' ? undefined : localStorage,
      templateProjectId.value,
      value,
      topics.value,
    );
    if (ok) {
      refreshTemplates();
      ElMessage.success($t('dispatchCenter.topic.templateSaved'));
    } else {
      ElMessage.error($t('dispatchCenter.topic.templateSaveFailed'));
    }
  } catch {
    /* 取消 */
  }
}

async function handleLoadTemplate(tpl: TopicPoolTemplate) {
  try {
    if (topics.value.length > 0) {
      await ElMessageBox.confirm(
        $t('dispatchCenter.topic.templateLoadConfirm', { name: tpl.name }),
        $t('dispatchCenter.topic.loadTemplate'),
        {
          confirmButtonText: $t('dispatchCenter.common.confirm'),
          cancelButtonText: $t('dispatchCenter.common.cancel'),
          type: 'warning',
        },
      );
    }
    emit('update:modelValue', instantiateTemplate(tpl, generateId));
    selectedTopicId.value = null;
    isOpenCollapse.value = false;
    detailActive.value = [];
    ElMessage.success($t('dispatchCenter.topic.templateLoaded'));
  } catch {
    /* 取消 */
  }
}

function handleDeleteTemplate(tpl: TopicPoolTemplate) {
  deleteTopicTemplate(
    typeof localStorage === 'undefined' ? undefined : localStorage,
    templateProjectId.value,
    tpl.id,
  );
  refreshTemplates();
}

//// ==================== 生命周期 ====================

onMounted(() => {
  // 恢复 sessionStorage 中尚未过期的冷却状态并启动定时器 / 跨实例同步轮询
  mountCooldown();
  getTagList();
});

onUnmounted(unmountCooldown);

defineExpose({ reset, isDetailEditing });
</script>

<template>
  <el-collapse v-model="activeNames" class="topic-manager">
    <!-- 话题管控台 -->
    <el-collapse-item name="topicConsole">
      <template #title>
        <div class="topic-collapse-header">
          <span class="topic-title flex-shrink-0">{{
            $t('dispatchCenter.topic.console')
          }}</span>
          <div class="topic-header-actions" @click.stop>
            <el-button size="small" type="primary" @click="openNewTopic">
              {{ $t('dispatchCenter.topic.newTopic') }}
            </el-button>
            <el-button
              v-if="showQueueJump"
              size="small"
              :disabled="isQueueJumpCooldown || !selectedTopicId"
              @click="handleQueueJump"
            >
              <template v-if="isQueueJumpCooldown">
                {{
                  $t('dispatchCenter.topic.queueJumpCooldown', {
                    seconds: queueJumpCooldownSeconds,
                  })
                }}
              </template>
              <template v-else>
                {{ $t('dispatchCenter.topic.queueJump') }}
              </template>
            </el-button>
            <el-button
              v-if="showQueueJump && cancelDominance.visible"
              size="small"
              type="danger"
              @click="handleCancelQueueJump"
            >
              {{ $t('dispatchCenter.topic.cancelQueueJumpTitle') }}
            </el-button>
          </div>
        </div>
      </template>

      <!-- 事件级霸屏标识（后端未给出话题 id 时） -->
      <div v-if="eventLevelDominance" class="topic-dominance-banner" @click.stop>
        <el-tag size="small" type="danger" effect="dark">{{
          $t('dispatchCenter.topic.screenDominating')
        }}</el-tag>
      </div>

      <!-- 话题池搜索 / 模板 -->
      <div class="topic-pool-toolbar" @click.stop>
        <el-input
          v-model="topicKeyword"
          size="small"
          clearable
          class="topic-search"
          :placeholder="$t('dispatchCenter.topic.searchPlaceholder')"
        />
        <el-button size="small" @click="handleSaveTemplate">
          {{ $t('dispatchCenter.topic.saveTemplate') }}
        </el-button>
        <el-dropdown trigger="click" :disabled="templates.length === 0">
          <el-button size="small" :disabled="templates.length === 0">
            {{ $t('dispatchCenter.topic.loadTemplate') }}
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item
                v-for="tpl in templates"
                :key="tpl.id"
                @click="handleLoadTemplate(tpl)"
              >
                <span class="tpl-name">{{ tpl.name }}</span>
                <el-icon
                  class="tpl-del"
                  :title="$t('dispatchCenter.common.delete')"
                  @click.stop="handleDeleteTemplate(tpl)"
                >
                  <Delete />
                </el-icon>
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
      <div
        v-if="topicKeyword.trim() && topics.length > 0 && visibleTopicCount === 0"
        class="topic-empty"
      >
        {{ $t('dispatchCenter.topic.searchEmpty') }}
      </div>

      <!-- Topic List（vuedraggable 拖动排序；搜索过滤时禁用拖动以免顺序混乱） -->
      <draggable
        v-if="topics.length > 0"
        v-model="topics"
        item-key="id"
        filter=".topic-row-2"
        :prevent-on-filter="false"
        class="topic-list"
        ghost-class="topic-item--ghost"
        drag-class="topic-item--dragging"
        :animation="200"
        :disabled="!!topicKeyword.trim()"
        @change="handleDragChange"
      >
        <template #item="{ element: topic }">
          <div
            v-show="isTopicVisible(topic)"
            class="topic-item"
            :class="{
              'topic-item--selected': selectedTopicId === topic.id,
              'topic-item--cooldown': cooldownTopicIds.has(topic.id),
              'topic-item--dominating': dominantTopicId === topic.id,
            }"
            @click="
              handleSelectTopic(topic);
              openEditTopic(topic);
            "
          >
            <div
              class="drag-handle"
              :title="$t('dispatchCenter.dynamicTextarea.dragHint')"
            >
              <span class="drag-dots">⋮⋮</span>
            </div>
            <div class="topic-content">
              <div class="topic-row-1">
                <span class="topic-name">{{ topic.name }}</span>
                <el-tag
                  v-if="dominantTopicId === topic.id"
                  size="small"
                  type="danger"
                  effect="dark"
                  class="topic-dominating-tag"
                  >{{ $t('dispatchCenter.topic.screenDominating') }}</el-tag
                >
                <span class="topic-percentage">{{ topic.percentage }}%</span>
              </div>
              <div class="topic-row-2" @click.stop>
                <el-slider
                  v-model="sliderValues[topic.id]"
                  :min="0"
                  :max="100"
                  :step="1"
                  :disabled="isAnyCooldown"
                  @input="
                    (val: number) => handleTopicPercentageChange(topic, val)
                  "
                />
              </div>
              <div class="topic-row-3">
                <el-icon class="sms-icon"><Message /></el-icon>
                <el-progress
                  :percentage="getProgressPercentage(topic)"
                  :stroke-width="6"
                  class="topic-progress"
                />
                <span class="topic-count">
                  {{ topic.completed }} /
                  {{
                    formatTextareaCount(topic.presetTopicPoolContent) *
                    topic.expansionCount
                  }}
                </span>
              </div>
            </div>
          </div>
        </template>
      </draggable>
      <div v-else class="topic-empty">
        {{ $t('dispatchCenter.topic.empty') }}
      </div>

      <!-- 详细配置面板（内联表单） -->
      <template v-if="isOpenCollapse">
        <el-collapse v-model="detailActive" class="detail-collapse">
          <el-collapse-item name="detailConfig">
            <template #title>
              <div class="detail-collapse-header">
                <span class="detail-title">
                  {{
                    editingTopic
                      ? editingTopic.name ||
                        $t('dispatchCenter.topic.editTopic')
                      : $t('dispatchCenter.topic.newTopic')
                  }}
                </span>
                <div class="detail-header-actions" @click.stop>
                  <!-- 预览态：显示编辑和删除图标 -->
                  <template v-if="!isDetailEditing && editingTopic">
                    <el-tooltip
                      :content="$t('dispatchCenter.topic.edit')"
                      placement="top"
                    >
                      <el-icon class="edit-icon" @click="enterEditMode">
                        <Edit />
                      </el-icon>
                    </el-tooltip>
                    <el-tooltip
                      :content="$t('dispatchCenter.topic.delete')"
                      placement="top"
                    >
                      <el-icon
                        class="delete-icon mr-2"
                        @click="deleteTopic(editingTopic)"
                      >
                        <Delete />
                      </el-icon>
                    </el-tooltip>
                  </template>
                  <!-- 编辑态：仅显示删除图标 -->
                  <el-tooltip
                    v-if="isDetailEditing && editingTopic"
                    :content="$t('dispatchCenter.topic.delete')"
                    placement="top"
                  >
                    <el-icon
                      class="delete-icon mr-2"
                      @click="deleteTopic(editingTopic)"
                    >
                      <Delete />
                    </el-icon>
                  </el-tooltip>
                </div>
              </div>
            </template>
            <div class="detail-body">
              <!-- 预览态：只读展示话题详情 -->
              <div
                v-if="!isDetailEditing && editingTopic"
                class="topic-preview"
              >
                <div class="preview-section">
                  <div class="preview-field">
                    <span class="preview-label">{{
                      $t('dispatchCenter.topic.topicName')
                    }}</span>
                    <span class="preview-value preview-value--name">{{
                      editingTopic.name
                    }}</span>
                  </div>
                  <div class="preview-field">
                    <span class="preview-label">{{
                      $t('dispatchCenter.topic.topicPercent')
                    }}</span>
                    <span class="preview-value preview-value--percent"
                      >{{ editingTopic.percentage }}%</span
                    >
                  </div>
                  <div class="preview-field">
                    <span class="preview-label">{{
                      $t('dispatchCenter.topic.deviceType')
                    }}</span>
                    <span class="preview-value">
                      {{ formatTagList(editingTopic.deviceType) }}
                    </span>
                  </div>
                  <div class="preview-field">
                    <span class="preview-label">{{
                      $t('dispatchCenter.topic.deviceAssign')
                    }}</span>
                    <span class="preview-value">
                      <template
                        v-if="
                          editingTopic.devices &&
                          editingTopic.devices.length > 0
                        "
                      >
                        <el-tag
                          v-for="d in editingTopic.devices"
                          :key="d.deviceId"
                          size="small"
                          class="preview-device-tag"
                        >
                          {{ d.deviceIp }}
                          <span
                            v-if="d.accountName"
                            class="preview-device-account"
                            >({{ d.accountName }})</span
                          >
                        </el-tag>
                      </template>
                      <span v-else class="preview-value--empty">{{
                        $t('dispatchCenter.topic.noDevice')
                      }}</span>
                    </span>
                  </div>
                </div>

                <div class="preview-section-divider">
                  <span>{{ $t('dispatchCenter.topic.topicLibrary') }}</span>
                </div>

                <div class="preview-section">
                  <div class="preview-field">
                    <span class="preview-label">{{
                      $t('dispatchCenter.topic.expansionMode')
                    }}</span>
                    <span class="preview-value">
                      {{
                        expansionModeOptions.find(
                          (o) => o.name === editingTopic.expansionMode,
                        )?.content || ''
                      }}
                    </span>
                  </div>
                  <div class="preview-field">
                    <span class="preview-label">{{
                      editingTopic.expansionMode === 'MAX_CYCLE'
                        ? $t('dispatchCenter.topic.cycleCount')
                        : $t('dispatchCenter.topic.extractCount')
                    }}</span>
                    <span class="preview-value">{{
                      editingTopic.expansionCount
                    }}</span>
                  </div>
                  <div class="preview-field">
                    <span class="preview-label">{{
                      $t('dispatchCenter.topic.presetTopicPool')
                    }}</span>
                    <span class="preview-value">
                      {{
                        editingTopic.presetTopicPoolMode === 'manual'
                          ? $t('dispatchCenter.topic.presetManual')
                          : $t('dispatchCenter.topic.presetSynonym')
                      }}
                    </span>
                  </div>
                  <div class="preview-field preview-field--content">
                    <span class="preview-label">{{
                      $t('dispatchCenter.topic.topicContent')
                    }}</span>
                    <pre class="preview-content-text">{{
                      editingTopic.presetTopicPoolContent ||
                      $t('dispatchCenter.topic.noContent')
                    }}</pre>
                  </div>
                </div>
              </div>

              <!-- 编辑态 / 新建话题：显示表单 -->
              <TopicFormDialog
                v-else
                ref="topicFormRef"
                :editing-topic="editingTopic"
                :disable-percentage="isAnyCooldown"
                @save="handleSave"
                @cancel="handleCancel"
              />
            </div>
          </el-collapse-item>
        </el-collapse>
      </template>
    </el-collapse-item>
  </el-collapse>
</template>

<style lang="scss" scoped>
.topic-manager {
  :deep(.el-collapse-item__header) {
    border: none;
    padding: 0 8px;
    background-color: #f4f4f5;
  }
  :deep(.el-collapse-item__wrap) {
    padding: 0 8px;
  }
}

.topic-title {
  font-weight: 500;
  font-size: 14px;
  color: var(--el-text-color-primary);
}
.topic-header-actions {
  display: flex;
  gap: 6px;
  margin-right: 4px;
  .el-button + .el-button {
    margin-left: 0;
  }
}
.topic-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 8px 0;
}
.topic-item {
  display: flex;
  align-items: stretch;
  gap: 8px;
  padding: 10px 12px;
  cursor: pointer;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
  transition: background-color 0.2s;
  &:hover {
    background-color: var(--el-fill-color-light);
  }
}
.topic-item--ghost {
  opacity: 0.3;
  background-color: var(--el-color-primary-light-7);
  border: 2px dashed var(--el-color-primary);
}
.topic-item--dragging {
  opacity: 0.85;
  transform: scale(1.03);
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.25);
  border-color: var(--el-color-primary);
  background-color: var(--el-color-primary-light-9);
  z-index: 100;
}
.topic-item--selected {
  border-color: var(--el-color-primary);
  background-color: var(--el-color-primary-light-9);
  box-shadow: 0 0 0 1px var(--el-color-primary);
}
.topic-item--dominating {
  border-color: var(--el-color-danger);
  box-shadow: 0 0 0 1px var(--el-color-danger);
}
.topic-dominating-tag {
  margin-left: 6px;
  flex-shrink: 0;
}
.topic-dominance-banner {
  margin-bottom: 8px;
}
.topic-item--cooldown {
  border-color: var(--el-color-warning);
  background-color: var(--el-color-warning-light-9);
  box-shadow: 0 0 0 1px var(--el-color-warning);
}
.drag-handle {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  flex-shrink: 0;
  color: var(--el-text-color-placeholder);
  cursor: grab;
  &:active {
    cursor: grabbing;
  }
}
.drag-dots {
  font-size: 16px;
  line-height: 1;
  letter-spacing: -2px;
}
.topic-content {
  flex: 1;
  min-width: 0;
}
.topic-row-1 {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}
.topic-name {
  font-size: 13px;
  color: var(--el-text-color-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 70%;
}
.topic-pool-toolbar {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;

  .topic-search {
    flex: 1;
    min-width: 0;
  }
}

.tpl-name {
  margin-right: 12px;
}

.tpl-del {
  margin-left: auto;
  color: var(--el-text-color-placeholder);

  &:hover {
    color: var(--el-color-danger);
  }
}

.topic-percentage {
  font-size: 14px;
  font-weight: 500;
  color: #0037ff;
  flex-shrink: 0;
}
.topic-row-2 {
  margin-bottom: 6px;
}
.topic-row-3 {
  display: flex;
  align-items: center;
  gap: 8px;
}
.sms-icon {
  font-size: 14px;
  color: var(--el-text-color-secondary);
  flex-shrink: 0;
}
.topic-progress {
  flex: 1;
}
.topic-count {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  flex-shrink: 0;
  white-space: nowrap;
}
.topic-empty {
  padding: 24px 0;
  text-align: center;
  color: var(--el-text-color-placeholder);
  font-size: 13px;
}
.detail-collapse {
  margin-top: 12px;
  background: var(--el-fill-color-lighter);
  border-radius: var(--el-border-radius-base);
}
.detail-collapse-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  flex: 1;
}
.detail-title {
  font-weight: 500;
  font-size: 14px;
}
.delete-icon {
  font-size: 16px;
  color: #ff3860;
  cursor: pointer;
  &:hover {
    opacity: 0.7;
  }
}
.detail-body {
  padding-top: 8px;
}

.topic-collapse-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  flex: 1;
}

/* ====== 预览态样式 ====== */

.detail-header-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.edit-icon {
  font-size: 15px;
  color: var(--el-color-primary);
  cursor: pointer;
  transition: opacity 0.2s;
  &:hover {
    opacity: 0.7;
  }
}

.topic-preview {
  display: flex;
  flex-direction: column;
  gap: 0;
}

.preview-section {
  display: flex;
  flex-direction: column;
  gap: 0;
}

.preview-field {
  display: flex;
  align-items: baseline;
  padding: 8px 0;
  border-bottom: 1px solid var(--el-border-color-extra-light);

  &:last-child {
    border-bottom: none;
  }
}

.preview-field--content {
  flex-direction: column;
  gap: 8px;
}

.preview-label {
  flex-shrink: 0;
  width: 72px;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
  line-height: 22px;
  user-select: none;
}

.preview-value {
  flex: 1;
  font-size: 13px;
  color: var(--el-text-color-primary);
  line-height: 22px;
  word-break: break-all;
  min-width: 0;
}

.preview-value--name {
  font-weight: 500;
  font-size: 14px;
}

.preview-value--percent {
  font-weight: 500;
  color: var(--el-color-primary);
  font-size: 14px;
}

.preview-value--empty {
  color: var(--el-text-color-placeholder);
  font-style: italic;
}

.preview-device-tag {
  margin-right: 4px;
  margin-bottom: 4px;
}

.preview-device-account {
  color: var(--el-text-color-placeholder);
  font-size: 11px;
}

.preview-section-divider {
  display: flex;
  align-items: center;
  padding: 12px 0 8px;
  font-size: 12px;
  font-weight: 500;
  color: var(--el-text-color-secondary);

  &::after {
    content: '';
    flex: 1;
    height: 1px;
    margin-left: 10px;
    background: var(--el-border-color-light);
  }
}

.preview-content-text {
  margin: 0;
  padding: 10px 12px;
  background: var(--el-fill-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-regular);
  white-space: pre-wrap;
  word-break: break-all;
  max-height: 210px;
  overflow-y: auto;
  width: 100%;
}
</style>
