<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref, watch } from 'vue';

import {
  CaretRight,
  Check,
  Delete,
  EditPen,
  MoreFilled,
  Plus,
} from '#/components/AppIcon/element-plus';
import { $t } from '@vben/locales';
import { ElMessageBox } from 'element-plus';

import type { Project } from '../data';
import type { MatrixViewContext } from '../composables/useMatrixView';

const ctx = inject<MatrixViewContext>('matrixView')!;
const {
  projects,
  toggleProject,
  selectProjectDevices,
  isProjectActive,
  openProjectPanel,
  deleteProject,
  saveProjectGroupingFromSelection,
  fetchMatrixProjects,
} = ctx;

/** 以 html.dark 为准（与页面实际主题同步） */
const htmlIsDark = ref(
  typeof document !== 'undefined' &&
    document.documentElement.classList.contains('dark'),
);
let darkClassObserver: MutationObserver | null = null;

onMounted(() => {
  htmlIsDark.value = document.documentElement.classList.contains('dark');
  darkClassObserver = new MutationObserver(() => {
    htmlIsDark.value = document.documentElement.classList.contains('dark');
  });
  darkClassObserver.observe(document.documentElement, {
    attributes: true,
    attributeFilter: ['class'],
  });
});

onBeforeUnmount(() => {
  darkClassObserver?.disconnect();
  darkClassObserver = null;
});

/** 浅色底 → light 白底；深色底 → dark 黑底 */
const tooltipEffect = computed(() => (htmlIsDark.value ? 'dark' : 'light'));
const tooltipPopperClass = computed(() =>
  htmlIsDark.value
    ? 'matrix-sidebar-tooltip matrix-sidebar-tooltip--dark'
    : 'matrix-sidebar-tooltip matrix-sidebar-tooltip--light',
);

const searchKeyword = ref('');
/** 用户手动折叠的节点；未在集合内则默认展开 */
const collapsedIds = ref<Set<string>>(new Set());

/** 有搜索结果时默认展开父节点 */
watch(
  projects,
  (list) => {
    if (!searchKeyword.value.trim()) return;
    const next = new Set(collapsedIds.value);
    const openParents = (nodes: Project[]) => {
      for (const p of nodes) {
        if (p.children?.length) {
          next.delete(p.id);
          openParents(p.children);
        }
      }
    };
    openParents(list);
    collapsedIds.value = next;
  },
  { flush: 'post' },
);

function handleSearch() {
  void fetchMatrixProjects(searchKeyword.value);
}

function handleClear() {
  searchKeyword.value = '';
  void fetchMatrixProjects('');
}

function handleProjectClick(projectId: string, event: MouseEvent) {
  // 双击的第二个 click 不能再切换项目范围。
  if (event.detail < 2) toggleProject(projectId);
}

function hasChildren(project: Project) {
  return !!project.children?.length;
}

function isExpanded(id: string) {
  return !collapsedIds.value.has(id);
}

function toggleExpand(project: Project, e: MouseEvent) {
  e.stopPropagation();
  if (!hasChildren(project)) return;
  const next = new Set(collapsedIds.value);
  if (next.has(project.id)) next.delete(project.id);
  else next.add(project.id);
  collapsedIds.value = next;
}

function handleEdit(project: Project) {
  openProjectPanel('edit', project);
}

function handleAddChild(project: Project) {
  openProjectPanel('create', null, {
    parentId: project.id,
    parentName: project.name,
  });
}

function handleSaveGrouping(project: Project) {
  saveProjectGroupingFromSelection(project);
}

function handleAddProject() {
  openProjectPanel('create');
}

async function handleDelete(project: Project) {
  try {
    await ElMessageBox.confirm(
      $t('matrixView.sidebar.deleteConfirm', { name: project.name }),
      $t('matrixView.sidebar.deleteTitle'),
      {
        type: 'warning',
        confirmButtonText: $t('common.delete'),
        cancelButtonText: $t('common.cancel'),
      },
    );
    await deleteProject(project);
  } catch {
    // cancelled
  }
}
</script>

<template>
  <div class="project-sidebar">
    <div class="sidebar-header">
      <span>{{ $t('matrixView.sidebar.title') }}</span>
      <el-button
        text
        type="primary"
        class="add-project-btn"
        @click="handleAddProject"
      >
        <el-icon><Plus /></el-icon>
        {{ $t('matrixView.sidebar.addProject') }}
      </el-button>
    </div>

    <div class="search-box">
      <div class="search-label">{{ $t('matrixView.sidebar.searchLabel') }}</div>
      <el-input
        v-model="searchKeyword"
        class="search-input"
        :placeholder="$t('matrixView.sidebar.searchPlaceholder')"
        size="default"
        clearable
        @keyup.enter="handleSearch"
        @clear="handleClear"
      />
    </div>

    <div class="project-list">
      <div v-for="project in projects" :key="project.id" class="project-group">
        <div
          class="project-item"
          :class="{
            active: isProjectActive(project.id),
            expandable: hasChildren(project),
          }"
          @click="handleProjectClick(project.id, $event)"
          @dblclick.prevent="selectProjectDevices(project.id)"
        >
          <span
            v-if="hasChildren(project)"
            class="expand-icon"
            :class="{ open: isExpanded(project.id) }"
            @click="toggleExpand(project, $event)"
            @dblclick.stop
          >
            <el-icon :size="12"><CaretRight /></el-icon>
          </span>
          <span v-else class="expand-placeholder" />

          <span class="project-name" :title="project.name">{{
            project.name
          }}</span>
          <span class="project-count">{{ project.slotCount }}</span>

          <el-dropdown trigger="click" placement="bottom-end" @click.stop>
            <span class="more-btn" @click.stop @dblclick.stop>
              <el-icon :size="14"><MoreFilled /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu class="project-ops-menu">
                <el-dropdown-item @click="handleSaveGrouping(project)">
                  <el-tooltip
                    :content="$t('matrixView.sidebar.saveGrouping')"
                    :effect="tooltipEffect"
                    :popper-class="tooltipPopperClass"
                    placement="right"
                  >
                    <el-icon><Check /></el-icon>
                  </el-tooltip>
                </el-dropdown-item>
                <el-dropdown-item @click="handleAddChild(project)">
                  <el-tooltip
                    :content="$t('matrixView.sidebar.addChild')"
                    :effect="tooltipEffect"
                    :popper-class="tooltipPopperClass"
                    placement="right"
                  >
                    <el-icon><Plus /></el-icon>
                  </el-tooltip>
                </el-dropdown-item>
                <el-dropdown-item @click="handleEdit(project)">
                  <el-tooltip
                    :content="$t('matrixView.sidebar.edit')"
                    :effect="tooltipEffect"
                    :popper-class="tooltipPopperClass"
                    placement="right"
                  >
                    <el-icon><EditPen /></el-icon>
                  </el-tooltip>
                </el-dropdown-item>
                <el-dropdown-item @click="handleDelete(project)">
                  <el-tooltip
                    :content="$t('matrixView.sidebar.delete')"
                    :effect="tooltipEffect"
                    :popper-class="tooltipPopperClass"
                    placement="right"
                  >
                    <el-icon><Delete /></el-icon>
                  </el-tooltip>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>

        <div
          v-if="hasChildren(project) && isExpanded(project.id)"
          class="project-children"
        >
          <div
            v-for="child in project.children"
            :key="child.id"
            class="project-item child"
            :class="{ active: isProjectActive(child.id) }"
            @click="handleProjectClick(child.id, $event)"
            @dblclick.prevent="selectProjectDevices(child.id)"
          >
            <span class="project-name" :title="child.name">{{
              child.name
            }}</span>
            <span class="project-count">{{ child.slotCount }}</span>

            <el-dropdown trigger="click" placement="bottom-end" @click.stop>
              <span class="more-btn" @click.stop @dblclick.stop>
                <el-icon :size="14"><MoreFilled /></el-icon>
              </span>
              <template #dropdown>
                <el-dropdown-menu class="project-ops-menu">
                  <el-dropdown-item @click="handleSaveGrouping(child)">
                    <el-tooltip
                      :content="$t('matrixView.sidebar.saveGrouping')"
                      :effect="tooltipEffect"
                      :popper-class="tooltipPopperClass"
                      placement="right"
                    >
                      <el-icon><Check /></el-icon>
                    </el-tooltip>
                  </el-dropdown-item>
                  <el-dropdown-item @click="handleEdit(child)">
                    <el-tooltip
                      :content="$t('matrixView.sidebar.edit')"
                      :effect="tooltipEffect"
                      :popper-class="tooltipPopperClass"
                      placement="right"
                    >
                      <el-icon><EditPen /></el-icon>
                    </el-tooltip>
                  </el-dropdown-item>
                  <el-dropdown-item @click="handleDelete(child)">
                    <el-tooltip
                      :content="$t('matrixView.sidebar.delete')"
                      :effect="tooltipEffect"
                      :popper-class="tooltipPopperClass"
                      placement="right"
                    >
                      <el-icon><Delete /></el-icon>
                    </el-tooltip>
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </div>
      </div>

      <div v-if="!projects.length" class="empty-tip">
        {{
          searchKeyword.trim()
            ? $t('matrixView.sidebar.noMatch')
            : $t('matrixView.sidebar.noProject')
        }}
      </div>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.project-sidebar {
  display: flex;
  flex-direction: column;
  height: 100%;
  padding: 16px 14px;
  background: var(--el-bg-color);
}

.sidebar-header {
  display: flex;
  gap: 8px;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 12px;
  margin-bottom: 14px;
  font-size: 14px;
  font-weight: 600;
  letter-spacing: 0.2px;
  line-height: 1.4;
  border-bottom: 1px solid var(--line, var(--el-border-color-lighter));

  /* 标题前的小青绿点，给侧栏一个视觉锚点 */
  > span::before {
    display: inline-block;
    width: 6px;
    height: 6px;
    margin-right: 8px;
    vertical-align: 2px;
    content: '';
    background: var(--brand, var(--el-color-primary));
    border-radius: 50%;
  }

  .add-project-btn {
    display: inline-flex;
    flex-shrink: 0;
    gap: 2px;
    align-items: center;
    height: 24px;
    padding: 0 4px;
    font-size: 13px;
    font-weight: 500;
    /* 行高与字号一致，避免文字行盒超出容器被裁切 */
    line-height: 1;

    :deep(span) {
      display: inline-flex;
      align-items: center;
      line-height: 1;
    }
  }
}

.search-box {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 16px;

  .search-label {
    flex-shrink: 0;
    color: var(--ink-3, var(--el-text-color-secondary));
    font-size: 12px;
    line-height: 1.4;
    white-space: nowrap;
  }

  :deep(.el-input__wrapper) {
    background: var(--surface-2, var(--el-fill-color-light));
    box-shadow: 0 0 0 1px var(--line, var(--el-border-color-lighter)) inset;
  }

  .search-input {
    flex: 1;
    min-width: 0;
  }
}

.project-list {
  flex: 1;
  overflow-y: auto;
}

.project-group {
  margin-bottom: 8px;
}

.project-children {
  padding: 0 0 0 22px;
}

.project-item {
  display: flex;
  gap: 8px;
  align-items: center;
  padding: 8px 10px;
  margin-bottom: 2px;
  cursor: pointer;
  background: transparent;
  border: 1px solid transparent;
  border-radius: 8px;
  transition:
    background 0.15s,
    color 0.15s,
    border-color 0.15s;

  &:last-child {
    margin-bottom: 0;
  }

  &:hover {
    background: var(--el-fill-color-light);
  }

  &.active {
    color: var(--el-color-primary);
    background: hsl(var(--primary) / 12%);
    border-color: var(--el-color-primary);
  }
}

.expand-icon {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 14px;
  color: var(--el-text-color-secondary);
  transition: transform 0.15s;

  &.open {
    transform: rotate(90deg);
  }
}

.expand-placeholder {
  flex-shrink: 0;
  width: 14px;
}

.project-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.project-count {
  flex-shrink: 0;
  margin-right: 2px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.more-btn {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  color: var(--el-text-color-secondary);
  border-radius: 4px;

  &:hover {
    color: var(--el-color-primary);
    background: var(--el-fill-color);
  }
}

.empty-tip {
  padding: 24px 0;
  color: var(--el-text-color-placeholder);
  font-size: 12px;
  text-align: center;
}
</style>

<style lang="scss">
.project-ops-menu {
  min-width: 48px !important;
  padding: 4px 0 !important;

  .el-dropdown-menu__item {
    justify-content: center;
    padding: 8px 12px;
  }
}

/* 强制与页面主题一致：浅色白底、深色黑底 */
.matrix-sidebar-tooltip.matrix-sidebar-tooltip--light {
  background: #ffffff !important;
  color: #303133 !important;
  border: 1px solid #e4e7ed !important;

  .el-popper__arrow::before {
    background: #ffffff !important;
    border: 1px solid #e4e7ed !important;
  }
}

.matrix-sidebar-tooltip.matrix-sidebar-tooltip--dark {
  background: #303133 !important;
  color: #ffffff !important;
  border-color: #303133 !important;

  .el-popper__arrow::before {
    background: #303133 !important;
    border: 1px solid #303133 !important;
  }
}
</style>
