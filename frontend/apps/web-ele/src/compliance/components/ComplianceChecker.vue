<script setup lang="ts">
import type { ComplianceItem } from '../items';
import type { ComplianceLayerStatus } from '../types';

import {
  computed,
  inject,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';

import {
  ArrowDown,
  ArrowUp,
  QuestionFilled,
} from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';

import { displayLevel } from '../items';
import { complianceDrawerKey } from '../panel-coordinator';
import { complianceUnifiedKey } from '../unified';
import { useComplianceReview } from '../use-compliance';

const props = withDefaults(
  defineProps<{
    /** 入口标识：batch_posting / batch_operation / task */
    entry?: string;
    /** 字段名，用于提交阻断时定位 */
    label?: string;
    /** 投放平台名，用于规则域路由 */
    platform?: string;
    /** 抽屉内结果面板的排序序号，按字段在页面上的顺序传入 */
    sortOrder?: number;
    /** 是否渲染字段级工具栏；表格单元格可关闭，结果统一进抽屉 */
    toolbar?: boolean;
  }>(),
  { entry: '', label: '', platform: '', sortOrder: 0, toolbar: true },
);

const emit = defineEmits<{
  itemsChange: [items: ComplianceItem[]];
  locate: [range: { end: number; start: number }];
}>();

const text = defineModel<string>({ default: '' });

const LAYER_LABELS: Record<ComplianceLayerStatus, string> = {
  idle: 'compliance.layer.idle',
  checking: 'compliance.layer.checking',
  done: 'compliance.layer.done',
  unavailable: 'compliance.layer.unavailable',
  failed: 'compliance.layer.failed',
};

const AI_LABELS: Record<ComplianceLayerStatus, string> = {
  idle: 'compliance.ai.idle',
  checking: 'compliance.ai.checking',
  done: 'compliance.ai.done',
  unavailable: 'compliance.ai.unavailable',
  failed: 'compliance.ai.failed',
};

const platformRef = computed(() => props.platform);
const unifiedAi = inject(complianceUnifiedKey, null);
const drawer = inject(complianceDrawerKey, null);
const {
  aiDirty,
  aiGuideSeen,
  aiStatus,
  applyAll,
  applyOne,
  bothLayersDone,
  checked,
  clearExternalAi,
  ensureLexicon,
  error,
  feedbackEnabled,
  groups,
  items,
  lexiconHits,
  lexiconStatus,
  markAiGuideSeen,
  model,
  recheckWarning,
  replaceable,
  reset,
  reviewedAt,
  runAi,
  setExternalAi,
  setFeedbackEnabled,
  suppress,
  unableToJudge,
} = useComplianceReview(text, {
  domain: unifiedAi?.domain,
  entry: props.entry,
  platform: platformRef,
});

/** 表格单元格关闭工具栏后，用极简风险徽标作为打开审查抽屉的入口 */
const complianceBadgeVisible = computed(
  () =>
    !props.toolbar &&
    (items.value.length > 0 || Boolean(error.value) || unableToJudge.value),
);

/** 统一复核按字段回填时使用的标识 */
const fieldId = Symbol('complianceField');

/** 没有任何检测活动时不渲染工具栏，避免占用表单空间 */
const rootVisible = computed(
  () =>
    !unifiedAi ||
    lexiconStatus.value !== 'idle' ||
    aiStatus.value !== 'idle' ||
    items.value.length > 0 ||
    checked.value ||
    Boolean(error.value) ||
    aiDirty.value,
);

const rootRef = ref<HTMLElement>();
const panelRef = ref<HTMLElement>();
const panelCollapsed = ref(false);
/** 回传开关使用可写计算属性，避免 el-switch 只更新 UI 不写回状态 */
const feedbackModel = computed({
  get: () => feedbackEnabled.value,
  set: (value: boolean) => setFeedbackEnabled(value),
});
const activeKey = ref('');
const panelStyle = ref<Record<string, string>>({});

/** 有结果、AI 复核中或存在异常时才展示面板；词库随输入检测过程不弹面板，避免一闪而过 */
const panelVisible = computed(
  () =>
    aiStatus.value === 'checking' ||
    items.value.length > 0 ||
    aiStatus.value === 'done' ||
    Boolean(error.value) ||
    unableToJudge.value,
);

/** 结果面板统一渲染到当前表单的右侧抽屉；独立使用时回退到 body 浮窗 */
const teleportTarget = ref<string>();
const drawerReady = ref(false);
const inDrawer = computed(() => drawerReady.value);
const drawerOpened = computed(() =>
  drawerReady.value && drawer ? drawer.open.value : true,
);
const panelExpanded = computed(
  () => panelVisible.value && !panelCollapsed.value,
);

/** 抽屉内收起只隐藏内容，保留字段分组头；浮窗模式收起则整体隐藏 */
const shouldRenderPanel = computed(
  () => panelVisible.value && (inDrawer.value || !panelCollapsed.value),
);

/** 任一层未完成时不得显示「未发现合规风险」 */
const emptyText = computed(() => {
  if (bothLayersDone.value) return 'compliance.empty.noRisk';
  if (lexiconStatus.value === 'unavailable') {
    return 'compliance.empty.lexiconUnavailable';
  }
  if (lexiconStatus.value === 'failed') {
    return 'compliance.empty.lexiconFailed';
  }
  if (aiStatus.value === 'idle') {
    return 'compliance.empty.aiNotRun';
  }
  return 'compliance.empty.none';
});

function sourceText(item: ComplianceItem) {
  if (item.sources.includes('lexicon') && item.sources.includes('ai')) {
    return 'compliance.sourceLabel.both';
  }
  if (item.sources.includes('lexicon')) return 'compliance.sourceLabel.lexicon';
  return 'compliance.sourceLabel.ai';
}

function levelText(item: ComplianceItem) {
  if (item.missingInfo) return 'compliance.levelLabel.undetermined';
  return `compliance.levelLabel.${displayLevel(item.level)}`;
}

function levelTagType(
  level: ComplianceItem['level'],
): 'danger' | 'info' | 'warning' {
  if (level === 'critical' || level === 'high') return 'danger';
  if (level === 'medium') return 'warning';
  return 'info';
}

function onItemsChange(items: ComplianceItem[]) {
  emit('itemsChange', items);
}

watch(items, onItemsChange, { immediate: true });

function updatePanelPosition() {
  const root = rootRef.value;
  if (!root) return;
  // 文本域以 .textarea-wrap 为锚点；表格单元格以 .field-input 为锚点；单行 input 回退到前一个元素
  const anchor = (root.closest('.textarea-wrap') ??
    root.closest('.field-input') ??
    root.previousElementSibling ??
    root.parentElement) as HTMLElement | null;
  if (!anchor) return;
  const rect = anchor.getBoundingClientRect();
  const width = 380;
  const gap = 12;
  const viewportWidth = window.innerWidth;
  const viewportHeight = window.innerHeight;
  const preferRight = rect.right + gap + width <= viewportWidth - 8;
  const left = preferRight
    ? rect.right + gap
    : Math.max(8, rect.left - width - gap);
  const top = Math.min(
    Math.max(rect.top, 8),
    Math.max(8, viewportHeight - 260),
  );
  panelStyle.value = {
    top: `${Math.round(top)}px`,
    left: `${Math.round(left)}px`,
    width: `${width}px`,
    maxHeight: `${Math.max(260, viewportHeight - top - 24)}px`,
  };
}

function onViewportChange() {
  if (inDrawer.value || !panelExpanded.value) return;
  updatePanelPosition();
}

watch(aiStatus, (status, previous) => {
  // 只有用户主动发起 AI 复核时才自动打开抽屉；词库随输入实时匹配不弹抽屉
  if (
    drawerReady.value &&
    drawer &&
    !drawer.dismissed.value &&
    status !== 'idle' &&
    status !== previous
  ) {
    drawer.openDrawer();
  }
});

watch(
  () => items.value.length,
  (count) => drawer?.setRiskCount(fieldId, count),
  { immediate: true },
);

watch([text, items], async () => {
  if (inDrawer.value || !panelExpanded.value) return;
  await nextTick();
  updatePanelPosition();
});

let disposed = false;

onMounted(async () => {
  unifiedAi?.register({
    clearAi: clearExternalAi,
    ensureLexicon,
    getLexiconHits: () => lexiconHits.value,
    id: fieldId,
    label: props.label,
    setAi: (hits, result) => setExternalAi(hits, result),
    text,
  });
  await nextTick();
  if (disposed) return;
  const target = drawer ? `#${drawer.slotId}` : '';
  drawerReady.value = Boolean(target && document.querySelector(target));
  teleportTarget.value = drawerReady.value && target ? target : 'body';
  // 只有浮窗模式才需要跟随页面滚动/缩放重新定位，抽屉模式监听没有意义
  if (!drawerReady.value) {
    window.addEventListener('resize', onViewportChange);
    window.addEventListener('scroll', onViewportChange, true);
  }
});

onBeforeUnmount(() => {
  disposed = true;
  unifiedAi?.unregister(fieldId);
  drawer?.removeField(fieldId);
  window.removeEventListener('resize', onViewportChange);
  window.removeEventListener('scroll', onViewportChange, true);
});

function openPanel() {
  panelCollapsed.value = false;
  if (drawerReady.value) {
    drawer?.openDrawer();
    // 抽屉里可能同时有多条字段结果，打开后滚动到当前字段
    void nextTick(() => {
      panelRef.value?.scrollIntoView({ block: 'start', behavior: 'smooth' });
    });
  } else {
    void nextTick(updatePanelPosition);
  }
}

function togglePanel() {
  panelCollapsed.value = !panelCollapsed.value;
}

async function scrollToActive() {
  await nextTick();
  const node = panelRef.value?.querySelector(
    `[data-key="${CSS.escape(activeKey.value)}"]`,
  ) as HTMLElement | null;
  node?.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
}

function focusItem(key: string, options: { open?: boolean } = {}) {
  activeKey.value = key;
  if (options.open === false) {
    // 文本域内点击高亮片段只同步选中项，不主动打开抽屉
    if (drawerOpened.value) void scrollToActive();
    return;
  }
  openPanel();
  void scrollToActive();
}

function onLocate(item: ComplianceItem) {
  emit('locate', { start: item.start, end: item.end });
  focusItem(item.key);
}

async function onReview() {
  if (aiStatus.value === 'checking') return;
  if (!text.value.trim()) {
    ElMessage.warning($t('compliance.msg.emptyInput'));
    return;
  }
  openPanel();
  // 失败原因由请求拦截器直接展示后端 msg（如内容过长、建议减少内容或更换模型），这里不再重复提示
  await runAi();
}

function onReplace(item: ComplianceItem) {
  if (item.expired) {
    ElMessage.warning($t('compliance.msg.expired'));
    return;
  }
  if (!applyOne(item, 'replace')) {
    ElMessage.warning($t('compliance.msg.noSafeReplacement'));
    return;
  }
  if (activeKey.value === item.key) activeKey.value = '';
  ElMessage.success($t('compliance.msg.replaced'));
}

function onDelete(item: ComplianceItem) {
  if (item.expired) {
    ElMessage.warning($t('compliance.msg.expired'));
    return;
  }
  applyOne(item, 'delete');
  if (activeKey.value === item.key) activeKey.value = '';
  ElMessage.success($t('compliance.msg.deleted'));
}

function onReplaceAll() {
  const count = applyAll();
  const remain = items.value.length;
  if (remain > 0) {
    ElMessage.warning($t('compliance.msg.replacedRemain', { count, remain }));
    return;
  }
  ElMessage.success($t('compliance.msg.replacedAll', { count }));
}

function onSuppress(item: ComplianceItem, action: 'false_positive' | 'ignore') {
  suppress(item, action);
  if (activeKey.value === item.key) activeKey.value = '';
  ElMessage.success(
    action === 'ignore'
      ? $t('compliance.msg.ignored')
      : $t('compliance.msg.falsePositive'),
  );
}

function onReset() {
  reset();
  // 只清除当前字段的 AI 结果，避免把同表单其他字段的结果一起清掉
  unifiedAi?.clearField(fieldId);
  activeKey.value = '';
  panelCollapsed.value = false;
}

defineExpose({ focusItem });
</script>

<template>
  <div v-if="toolbar && rootVisible" ref="rootRef" class="compliance-checker">
    <div class="checker-toolbar">
      <el-button
        v-if="!unifiedAi"
        :loading="aiStatus === 'checking'"
        size="small"
        type="primary"
        plain
        @click="onReview"
      >
        {{
          aiStatus === 'done'
            ? $t('compliance.reviewAgain')
            : $t('compliance.review')
        }}
      </el-button>
      <span
        v-if="lexiconStatus !== 'idle' || aiStatus !== 'idle'"
        class="checker-meta"
      >
        {{
          $t('compliance.statusLine', {
            lexicon: $t(LAYER_LABELS[lexiconStatus]),
            ai: $t(AI_LABELS[aiStatus]),
          })
        }}
      </span>
      <span v-if="aiDirty" class="checker-stale">
        {{ $t('compliance.stale') }}
      </span>
      <el-button v-if="checked" link size="small" @click="onReset">
        {{ $t('compliance.clear') }}
      </el-button>
      <el-button
        v-if="panelVisible && (!drawerOpened || panelCollapsed)"
        link
        size="small"
        type="primary"
        @click="openPanel"
      >
        {{
          items.length > 0
            ? $t('compliance.viewCount', { count: items.length })
            : $t('compliance.view')
        }}
      </el-button>
    </div>

    <div v-if="!unifiedAi && !aiGuideSeen" class="checker-guide">
      <span>{{ $t('compliance.guide') }}</span>
      <el-button link size="small" type="primary" @click="markAiGuideSeen">
        {{ $t('compliance.gotIt') }}
      </el-button>
    </div>
  </div>

  <button
    v-if="complianceBadgeVisible"
    :class="{ 'is-danger': items.length > 0 }"
    :title="$t('compliance.view')"
    class="cell-compliance-badge"
    type="button"
    @click.stop="openPanel"
  >
    <span class="cell-compliance-dot"></span>
    <span>
      {{
        items.length > 0
          ? $t('compliance.riskCount', { count: items.length })
          : $t('compliance.view')
      }}
    </span>
  </button>

  <Teleport v-if="teleportTarget" :to="teleportTarget">
    <div
      v-if="shouldRenderPanel"
      ref="panelRef"
      class="compliance-panel"
      :class="{ 'in-drawer': inDrawer, 'is-collapsed': panelCollapsed }"
      :style="inDrawer ? { order: sortOrder } : panelStyle"
    >
      <div class="panel-head">
        <div class="panel-title">
          <span class="panel-field-name">
            {{ label || $t('compliance.panelTitleDefault') }}
          </span>
          <span v-if="items.length > 0" class="panel-count">
            {{ $t('compliance.count', { count: items.length }) }}
          </span>
        </div>
        <div class="panel-head-actions">
          <div class="feedback-control">
            <span class="feedback-label">{{ $t('compliance.feedback') }}</span>
            <el-tooltip
              :content="$t('compliance.feedbackHint')"
              placement="top"
            >
              <el-icon class="feedback-help"><QuestionFilled /></el-icon>
            </el-tooltip>
            <el-switch v-model="feedbackModel" size="small" />
          </div>
          <el-tooltip
            :content="
              panelCollapsed
                ? $t('compliance.expand')
                : $t('compliance.collapse')
            "
            placement="top"
          >
            <button
              :aria-expanded="!panelCollapsed"
              :aria-label="
                panelCollapsed
                  ? $t('compliance.expand')
                  : $t('compliance.collapse')
              "
              class="collapse-btn"
              type="button"
              @click.stop.prevent="togglePanel"
            >
              <el-icon>
                <ArrowDown v-if="panelCollapsed" />
                <ArrowUp v-else />
              </el-icon>
            </button>
          </el-tooltip>
        </div>
      </div>

      <div v-if="!panelCollapsed" class="panel-body">
        <div class="panel-meta">
          <span class="meta-label">{{ $t('compliance.aiModel') }}</span>
          <span class="meta-value">{{ model || $t('compliance.notRun') }}</span>
          <span v-if="reviewedAt" class="meta-time">{{ reviewedAt }}</span>
        </div>

        <el-alert
          v-if="error"
          :closable="false"
          :title="error"
          class="panel-alert"
          show-icon
          type="error"
        />
        <el-alert
          v-if="unableToJudge"
          :closable="false"
          class="panel-alert"
          show-icon
          :title="$t('compliance.unableToJudge')"
          type="warning"
        />
        <el-alert
          v-if="recheckWarning"
          :closable="false"
          class="panel-alert"
          show-icon
          :title="recheckWarning"
          type="warning"
        />

        <template v-if="items.length > 0">
          <div v-if="replaceable.length > 0" class="panel-toolbar">
            <el-button size="small" type="primary" plain @click="onReplaceAll">
              {{ $t('compliance.replaceAll', { count: replaceable.length }) }}
            </el-button>
          </div>

          <div v-for="group in groups" :key="group.key" class="panel-group">
            <div class="group-title" :class="`group-${group.key}`">
              <span class="group-dot"></span>
              <span>{{ $t(group.label) }}</span>
              <span class="group-count">{{ group.items.length }}</span>
            </div>

            <article
              v-for="item in group.items"
              :key="item.key"
              :data-key="item.key"
              class="result-card"
              :class="[
                `level-${item.level}`,
                { 'is-active': activeKey === item.key },
              ]"
            >
              <header class="card-head">
                <mark class="risk-text" @click="onLocate(item)">
                  {{ item.snippet }}
                </mark>
                <div class="card-tags">
                  <el-tag
                    :type="levelTagType(item.level)"
                    effect="light"
                    size="small"
                  >
                    {{ $t(levelText(item)) }}
                  </el-tag>
                  <el-tag
                    v-if="item.category"
                    type="info"
                    effect="plain"
                    size="small"
                  >
                    {{ item.category }}
                  </el-tag>
                  <el-tag type="info" effect="plain" size="small">
                    {{ $t(sourceText(item)) }}
                  </el-tag>
                  <el-tag v-if="item.expired" type="info" size="small">
                    {{ $t('compliance.expired') }}
                  </el-tag>
                </div>
              </header>

              <div class="card-body">
                <div v-if="item.reason" class="detail-block">
                  <span class="detail-label">{{
                    $t('compliance.reason')
                  }}</span>
                  <p class="detail-text">{{ item.reason }}</p>
                </div>
                <div v-if="item.basis" class="detail-block">
                  <span class="detail-label">{{ $t('compliance.basis') }}</span>
                  <p class="detail-text">{{ item.basis }}</p>
                </div>
                <div
                  v-if="item.legalRisk || item.platformRisk"
                  class="detail-grid"
                >
                  <div v-if="item.legalRisk" class="detail-block">
                    <span class="detail-label">{{
                      $t('compliance.legalRisk')
                    }}</span>
                    <p class="detail-text">{{ item.legalRisk }}</p>
                  </div>
                  <div v-if="item.platformRisk" class="detail-block">
                    <span class="detail-label">{{
                      $t('compliance.platformRisk')
                    }}</span>
                    <p class="detail-text">{{ item.platformRisk }}</p>
                  </div>
                </div>
                <div
                  class="replacement-box"
                  :class="{ 'is-empty': !item.replacement }"
                >
                  <span class="detail-label">{{
                    $t('compliance.suggestion')
                  }}</span>
                  <p class="replacement-text">
                    {{ item.replacement || $t('compliance.noSafeReplacement') }}
                  </p>
                  <p
                    v-if="item.alternatives?.length"
                    class="detail-text alternatives"
                  >
                    {{ $t('compliance.alternatives') }}：{{
                      item.alternatives.join(' / ')
                    }}
                  </p>
                </div>
                <div v-if="item.missingInfo" class="detail-block">
                  <span class="detail-label">{{
                    $t('compliance.missingInfo')
                  }}</span>
                  <p class="detail-text">{{ item.missingInfo }}</p>
                </div>
              </div>

              <footer class="card-foot">
                <span class="card-position">
                  {{
                    $t('compliance.positionValue', {
                      start: item.start + 1,
                      end: item.end,
                    })
                  }}
                </span>
                <div class="card-actions">
                  <el-button
                    :disabled="!item.replacement || item.expired"
                    size="small"
                    type="primary"
                    @click="onReplace(item)"
                  >
                    {{ $t('compliance.replace') }}
                  </el-button>
                  <el-button
                    :disabled="item.expired"
                    size="small"
                    type="danger"
                    plain
                    @click="onDelete(item)"
                  >
                    {{ $t('compliance.delete') }}
                  </el-button>
                  <el-button
                    size="small"
                    text
                    @click="onSuppress(item, 'ignore')"
                  >
                    {{ $t('compliance.ignore') }}
                  </el-button>
                  <el-button
                    size="small"
                    text
                    @click="onSuppress(item, 'false_positive')"
                  >
                    {{ $t('compliance.falsePositive') }}
                  </el-button>
                </div>
              </footer>
            </article>
          </div>
        </template>

        <div v-else class="panel-empty">
          <span
            v-if="lexiconStatus === 'checking' || aiStatus === 'checking'"
            class="empty-loading"
          >
            {{ $t('compliance.checkingEllipsis') }}
          </span>
          <template v-else>
            <span
              class="empty-icon"
              :class="{ 'is-info': Boolean(error) || lexiconStatus !== 'done' }"
            >
              {{ bothLayersDone && !error ? '✓' : 'i' }}
            </span>
            <span>{{ $t(emptyText) }}</span>
          </template>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped lang="less">
.compliance-checker {
  width: 100%;
  margin-top: 8px;
}

.checker-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

/* 单元格风险徽标：仅作为打开统一审查抽屉的入口，不承载单独的结果面板 */
.cell-compliance-badge {
  display: inline-flex;
  gap: 4px;
  align-items: center;
  margin-top: 2px;
  padding: 0 6px;
  font-size: 12px;
  line-height: 18px;
  color: var(--el-text-color-secondary);
  cursor: pointer;
  background: var(--el-fill-color-light);
  border: none;
  border-radius: 9px;

  &.is-danger {
    color: var(--el-color-danger);
    background: var(--el-color-danger-light-9);
  }

  .cell-compliance-dot {
    width: 6px;
    height: 6px;
    background: currentcolor;
    border-radius: 50%;
  }
}

.checker-meta,
.checker-stale {
  padding: 2px 8px;
  font-size: 12px;
  line-height: 18px;
  border-radius: 10px;
}

.checker-meta {
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
}

.checker-stale {
  color: var(--el-color-warning-dark-2);
  background: var(--el-color-warning-light-9);
}

.checker-guide {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  justify-content: space-between;
  margin-top: 8px;
  padding: 8px 10px;
  font-size: 12px;
  line-height: 18px;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-lighter);
  border-radius: 6px;
}

.compliance-panel {
  position: fixed;
  z-index: 3000;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  font-size: 12px;
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
  box-shadow: 0 8px 24px rgb(0 0 0 / 12%);
}

.compliance-panel.in-drawer {
  position: static;
  width: 100%;
  max-height: none;
  overflow: visible;
  background: var(--el-bg-color-overlay);
  border: none;
  border-bottom: 1px solid var(--el-border-color-lighter);
  border-radius: 0;
  box-shadow: none;
}

.compliance-panel.in-drawer .panel-head {
  position: sticky;
  top: 0;
  z-index: 2;
  padding: 12px 20px;
  background: var(--el-bg-color-overlay);
  border-bottom: 1px solid var(--el-border-color-lighter);
  backdrop-filter: blur(8px);
}

.compliance-panel.in-drawer .panel-body {
  padding: 12px 20px 18px;
  overflow: visible;
}

.compliance-panel.in-drawer.is-collapsed .panel-head {
  background: var(--el-fill-color-lighter);
  border-bottom: none;
}

/* 双保险：即使指令状态未及时更新，也强制隐藏折叠字段的内容 */
.compliance-panel.is-collapsed .panel-body {
  display: none !important;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 14px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-light);
}

.panel-title {
  display: flex;
  gap: 8px;
  align-items: center;
  min-width: 0;
  font-size: 14px;
  font-weight: 600;
}

.panel-count {
  flex: 0 0 auto;
  padding: 1px 8px;
  font-size: 12px;
  font-weight: 500;
  color: var(--el-color-danger);
  background: var(--el-color-danger-light-9);
  border-radius: 10px;
}

.panel-body {
  flex: 1;
  padding: 10px 14px 14px;
  overflow-y: auto;
}

.panel-meta {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
  padding: 6px 10px;
  background: var(--el-fill-color-lighter);
  border-radius: 6px;
}

.meta-label {
  flex: 0 0 64px;
  color: var(--el-text-color-secondary);
}

.meta-value {
  color: var(--el-text-color-regular);
}

.meta-time {
  margin-left: auto;
  color: var(--el-text-color-secondary);
}

.panel-domain-hint {
  margin-bottom: 6px;
  font-size: 12px;
  color: var(--el-color-warning);
}

.panel-alert {
  margin-bottom: 8px;
}

.panel-head-actions {
  display: flex;
  gap: 10px;
  align-items: center;
  justify-content: flex-end;
}

.feedback-control {
  display: flex;
  gap: 6px;
  align-items: center;
}

.feedback-label {
  font-size: 12px;
  color: var(--el-text-color-regular);
  white-space: nowrap;
}

.feedback-help {
  font-size: 14px;
  color: var(--el-text-color-secondary);
  cursor: help;
}

.collapse-btn {
  position: relative;
  z-index: 3;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  font-size: 14px;
  color: var(--el-text-color-regular);
  cursor: pointer;
  background: transparent;
  border: none;
  border-radius: 4px;
  transition:
    color 0.18s ease,
    background 0.18s ease;
}

.collapse-btn:hover {
  color: var(--el-color-primary);
  background: var(--el-fill-color);
}

.panel-field-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.panel-toolbar {
  display: flex;
  justify-content: flex-end;
  margin: 4px 0 8px;
}

.panel-group {
  margin-top: 4px;
}

.group-title {
  display: flex;
  gap: 6px;
  align-items: center;
  margin: 12px 0 8px;
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-regular);
}

.group-dot {
  width: 6px;
  height: 6px;
  background: var(--el-color-info);
  border-radius: 50%;
}

.group-high .group-dot {
  background: var(--el-color-danger);
}

.group-medium .group-dot {
  background: var(--el-color-warning);
}

.group-low .group-dot {
  background: var(--el-color-info);
}

.group-count {
  padding: 0 6px;
  font-size: 11px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color);
  border-radius: 8px;
}

.result-card {
  margin-bottom: 12px;
  overflow: hidden;
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color-lighter);
  border-left: 3px solid var(--el-border-color);
  border-radius: 10px;
  transition:
    border-color 0.18s ease,
    box-shadow 0.18s ease;
}

.result-card.level-critical,
.result-card.level-high {
  border-left-color: var(--el-color-danger);
}

.result-card.level-medium {
  border-left-color: var(--el-color-warning);
}

.result-card.level-low {
  border-left-color: var(--el-color-info);
}

.result-card:hover {
  border-color: var(--el-color-primary-light-5);
  box-shadow: 0 6px 18px rgb(0 0 0 / 6%);
}

.result-card.is-active {
  border-color: var(--el-color-primary);
  box-shadow: 0 0 0 2px var(--el-color-primary-light-8);
}

.card-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  padding: 12px 14px;
  background: var(--el-fill-color-lighter);
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.risk-text {
  padding: 2px 8px;
  font-size: 14px;
  font-weight: 600;
  color: var(--el-color-danger);
  cursor: pointer;
  background: var(--el-color-danger-light-9);
  border-radius: 4px;
  transition: background 0.18s ease;
}

.risk-text:hover {
  background: var(--el-color-danger-light-7);
}

.card-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-left: auto;
}

.card-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px 14px;
}

.detail-block {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.detail-label {
  font-size: 11px;
  font-weight: 500;
  color: var(--el-text-color-secondary);
}

.detail-text {
  margin: 0;
  font-size: 13px;
  line-height: 20px;
  color: var(--el-text-color-regular);
  word-break: break-word;
}

.detail-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 10px;
}

.replacement-box {
  padding: 10px 12px;
  background: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-8);
  border-radius: 8px;
}

.replacement-box.is-empty {
  background: var(--el-fill-color-lighter);
  border-color: var(--el-border-color-lighter);
}

.replacement-text {
  margin: 2px 0 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-color-primary-dark-2);
  word-break: break-word;
}

.replacement-box.is-empty .replacement-text {
  font-weight: 400;
  color: var(--el-text-color-secondary);
}

.alternatives {
  margin-top: 4px;
}

.card-foot {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  justify-content: space-between;
  padding: 10px 14px;
  background: var(--el-fill-color-lighter);
  border-top: 1px dashed var(--el-border-color-lighter);
}

.card-position {
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.card-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  justify-content: flex-end;
}

.panel-empty {
  display: flex;
  flex-direction: column;
  gap: 8px;
  align-items: center;
  padding: 32px 0;
  color: var(--el-text-color-secondary);
}

.empty-icon {
  display: flex;
  width: 36px;
  height: 36px;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  color: var(--el-color-success);
  background: var(--el-color-success-light-9);
  border-radius: 50%;
}

.empty-icon.is-info {
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color);
}

.empty-loading {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

@media (max-width: 640px) {
  .card-tags {
    margin-left: 0;
  }
}
</style>
