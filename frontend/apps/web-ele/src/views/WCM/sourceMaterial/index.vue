<script setup lang="ts">
import { computed, onMounted, provide, ref } from 'vue';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import { postMaterialFolderAddApi } from '#/api';
import { useSourceMaterialStore } from '#/store';

import BodyBox from './components/body/index.vue';
import HeaderBox from './components/header/index.vue';
import TagManage from './components/TagManage/index.vue';
import Tree from './components/Tree/index.vue';
import Upload from './components/upload/index.vue';

const store = useSourceMaterialStore();
const draggingItem = ref<Array<number | string>>([]);

const activeMaterialClassify = computed(() => store.activeMaterialClassify);

const componentMap: Record<string, any> = {
  TagManage,
  Upload,
};

const activeComponent = computed(() => {
  return componentMap[activeMaterialClassify.value] || BodyBox;
});

function handleDragItem(ids: Array<number | string>) {
  draggingItem.value = ids;
}

function updateFolders(material: Record<string, any>, folder: Record<string, any>) {
  if (!Array.isArray(material.folderInfos)) {
    material.folderInfos = [];
  }
  const exists = material.folderInfos.some(
    (item: Record<string, any>) => item.id === folder.id,
  );
  if (!exists) {
    material.folderInfos.push({
      ...folder,
      name: folder.folderName,
    });
    if (!material.addDate) {
      material.addDate = new Date().toISOString().slice(0, 19).replace('T', ' ');
    }
  }
}

async function handleDropItem(treeItem: Record<string, any>) {
  if (!draggingItem.value.length) return;
  try {
    await postMaterialFolderAddApi({
      materialIds: draggingItem.value,
      folderIds: [treeItem.id],
    });

    draggingItem.value.forEach((id) => {
      const material = store.materialList.find((item) => item.id === id);
      if (material) {
        updateFolders(material, treeItem);
      }
    });

    draggingItem.value = [];
    store.setCheckMaterials([]);
    store.setCheckMaterialIds([]);

    ElMessage.success($t('common.operationSuccess'));
    store.setCurrentPage(1);
    await Promise.all([
      store.getMaterialTypeTotal(),
      store.getFolderTree(),
      store.getMaterialList(),
      store.getMaterialTotalNum(),
    ]);
  } catch (error) {
    console.error(error);
    ElMessage.error($t('common.operationFailed'));
  }
}

provide('handleDragItem', handleDragItem);
provide('handleDropItem', handleDropItem);

onMounted(() => {
  void store.getFolderTree();
});
</script>

<template>
  <Page auto-content-height>
    <div class="source-material">
      <div class="left-wrap">
        <HeaderBox class="header-box" />
        <div class="folder-box">
          <Tree />
        </div>
      </div>
      <div class="list-body">
        <component :is="activeComponent" />
      </div>
    </div>
  </Page>
</template>

<style scoped>
.source-material {
  display: flex;
  height: 100%;
  min-height: 0;
  gap: 8px;
}

.left-wrap {
  display: flex;
  flex-shrink: 0;
  flex-direction: column;
  min-width: 160px;
  max-height: 100%;
  padding: 5px;
  background-color: transparent;
  border: 1px solid #d9d9d9;
  border-radius: 4px;
}

.list-body {
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
}

.header-box {
  flex-shrink: 0;
  min-height: 300px;
  margin-bottom: 4px;
}

.folder-box {
  width: 210px;
  flex: 1;
  min-height: 0;
  max-height: calc(100vh - 300px - 64px - 95px);
  overflow: hidden auto;
}

.source-material :deep(.el-input__inner::placeholder),
.source-material :deep(.el-textarea__inner::placeholder) {
  color: var(--el-text-color-secondary);
  opacity: 1;
}

html.dark .source-material {
  background: var(--el-bg-color);
}

html.dark .source-material .left-wrap {
  border-color: var(--el-border-color);
  background: var(--el-bg-color);
}

html.dark .source-material .list-body {
  background: transparent;
}
</style>
