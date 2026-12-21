<script setup lang="ts">
import { computed, nextTick, ref } from 'vue';

import { $t } from '@vben/locales';

import { Plus, QuestionFilled } from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';

import { postMaterialFolderTreeAddApi } from '#/api';
import { useSourceMaterialStore } from '#/store';

import NestedDraggable from './TreeNode.vue';

const store = useSourceMaterialStore();
const isAddingRoot = ref(false);
const newName = ref('');
const searchText = ref('');
const newRootInputRef = ref();

const folderTree = computed(() => store.folderTree);

function searchInTree(
  nodes: Array<Record<string, any>>,
  searchTerm: string,
): Array<Record<string, any>> {
  const results: Array<Record<string, any>> = [];
  nodes.forEach((node) => {
    const isMatch =
      node.folderName &&
      String(node.folderName).toLowerCase().includes(searchTerm);
    if (isMatch) {
      const expandAllChildren = (childNodes: Array<Record<string, any>>) =>
        childNodes.map((child) => ({
          ...child,
          expanded: true,
          children: child.children ? expandAllChildren(child.children) : [],
        }));
      results.push({
        ...node,
        expanded: true,
        children: node.children ? expandAllChildren(node.children) : [],
      });
    } else if (node.children?.length) {
      const matchedChildren = searchInTree(node.children, searchTerm);
      if (matchedChildren.length) {
        results.push({
          ...node,
          expanded: true,
          children: matchedChildren,
        });
      }
    }
  });
  return results;
}

const displayTree = computed(() => {
  const term = searchText.value.trim().toLowerCase();
  if (!term) return folderTree.value;
  return searchInTree(folderTree.value, term);
});

function showAddInput() {
  isAddingRoot.value = true;
  nextTick(() => newRootInputRef.value?.focus());
}

async function saveNew() {
  if (!newName.value.trim()) {
    isAddingRoot.value = false;
    return;
  }
  try {
    await postMaterialFolderTreeAddApi({
      parentId: 0,
      folderName: newName.value,
    });
    ElMessage.success($t('sourceMaterial.tree.addSuccess'));
    await store.getFolderTree();
    isAddingRoot.value = false;
    newName.value = '';
  } catch (err) {
    console.error(err);
    ElMessage.error($t('sourceMaterial.tree.addFailed'));
  }
}
</script>

<template>
  <div class="tree-container">
    <div class="search-container">
      <el-input
        v-model.trim="searchText"
        :placeholder="$t('sourceMaterial.tree.searchFolderPlaceholder')"
        clearable
      />
    </div>

    <div class="folder_title">
      <span>
        {{ $t('sourceMaterial.tree.folderTitle') }}
        <el-tooltip>
          <template #content>
            <div>{{ $t('sourceMaterial.tree.dragTooltip') }}</div>
          </template>
          <el-icon class="red"><QuestionFilled /></el-icon>
        </el-tooltip>
      </span>
      <el-icon class="icon_plus" @click.stop="showAddInput"><Plus /></el-icon>
    </div>

    <div v-show="isAddingRoot" class="root_add_input">
      <el-tooltip
        :trigger="['focus']"
        :content="newName || $t('sourceMaterial.tree.inputFolderNameTooltip')"
        placement="top-start"
      >
        <el-input
          ref="newRootInputRef"
          v-model="newName"
          size="small"
          :maxlength="10"
          :placeholder="$t('sourceMaterial.tree.inputFolderPlaceholder')"
          @blur="saveNew"
          @keydown.enter.prevent="saveNew"
        />
      </el-tooltip>
    </div>

    <NestedDraggable
      :list="displayTree"
      :is-search="!!searchText.length"
      :parent-id="0"
    />
  </div>
</template>

<style scoped lang="less">
.tree-container {
  padding: 0 5px 0;
  color: var(--el-text-color-primary);

  :deep(.el-input__wrapper) {
    background-color: transparent;
    box-shadow: 0 0 0 1px var(--el-border-color) inset;
  }

  :deep(.el-input__inner) {
    color: var(--el-text-color-primary);
  }
}

.search-container {
  margin-top: 12px;
  margin-bottom: 10px;
}
.folder_title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 5px 8px 2px;
  font-size: 14px;
  font-weight: 700;
  color: var(--el-text-color-regular);
  .icon_plus {
    cursor: pointer;
    color: #1890ff;
  }
  .red {
    color: #f5222d;
    margin-left: 4px;
  }
}
.root_add_input {
  margin: 0 0 10px;
  padding-left: 5px;
}
</style>
