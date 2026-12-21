<script setup lang="ts">
import { computed, inject, nextTick, onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import {
  ArrowRight,
  Delete,
  Folder,
  Plus,
} from '#/components/AppIcon/element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import draggable from 'vuedraggable';

import {
  deleteMaterialFolderTreeApi,
  postMaterialFolderTreeAddApi,
  putMaterialFolderTreeUpdateApi,
} from '#/api';
import { useSourceMaterialStore } from '#/store';

defineOptions({ name: 'NestedDraggable' });

const props = withDefaults(
  defineProps<{
    expanded?: boolean;
    isSearch?: boolean;
    list: Array<Record<string, any>>;
    parentId?: number | string;
  }>(),
  {
    expanded: true,
    isSearch: false,
    parentId: 0,
  },
);

const handleDropItem = inject<
  (treeItem: Record<string, any>) => void | Promise<void>
>('handleDropItem', async () => {});

const store = useSourceMaterialStore();
const clickTimeout = ref<ReturnType<typeof setTimeout>>();
const dragOverNodeId = ref<null | number | string>(null);
const currentDragType = ref<null | string>(null);

const folderActive = computed({
  get: () => store.folderActive,
  set: (val) => store.setFolderActive(val),
});

const folderTree = computed(() => store.folderTree);

const dragOptions = {
  group: 'folder_tree',
  animation: 150,
  handle: '.node_info',
  ghostClass: 'drag_ghost',
  ignore: '.add_input, input, .node_actions',
};

function isActive(node: Record<string, any>) {
  return folderActive.value?.id === node.id;
}

function isDragOver(nodeId: number | string) {
  return (
    currentDragType.value === 'material' && dragOverNodeId.value === nodeId
  );
}

async function handleDragEnd(evt: any) {
  try {
    const toInnerHTML = evt.to?.innerHTML || '';
    let parentId = 0;
    const parentIdMatch = toInnerHTML.match(/data-parent-id="(\d*)"/);
    if (parentIdMatch?.[1]) {
      parentId = Number(parentIdMatch[1]) || 0;
    } else {
      const nodeIdMatch = toInnerHTML.match(/data-node-id="(\d*)"/);
      if (nodeIdMatch?.[1]) parentId = Number(nodeIdMatch[1]) || 0;
    }

    let materialFolderId = null;
    if (evt.item?.dataset?.nodeId) {
      materialFolderId = Number(evt.item.dataset.nodeId);
    }

    await putMaterialFolderTreeUpdateApi({
      materialFolderId,
      parentId,
      sortIndex: evt.newIndex,
    });

    await nextTick();
    await store.getFolderTree();
    if (folderActive.value?.id) {
      await store.getMaterialTotalNum();
      await store.getMaterialList();
    }
  } catch (error) {
    console.log(error);
    await store.getFolderTree();
  }
}

function handleNodeClick(node: Record<string, any>) {
  if (node.isEditing) return;
  if (clickTimeout.value) clearTimeout(clickTimeout.value);
  clickTimeout.value = setTimeout(() => {
    store.setFolderActive(node);
    store.setMaterialType({
      ...node,
      label: node.folderName,
      folderName: node.folderName,
      name: '',
    });
    store.setActiveMaterialClassify('');
  }, 300);
}

function enableEdit(node: Record<string, any>) {
  if (node.isEditing) return;
  if (clickTimeout.value) clearTimeout(clickTimeout.value);
  node.isEditing = true;
  node.editName = node.folderName;
  nextTick(() => {
    const input = document.querySelector<HTMLInputElement>(
      `[data-edit-input="${node.id}"]`,
    );
    input?.focus();
  });
}

function keyupEnter(node: Record<string, any>) {
  const input = document.querySelector<HTMLInputElement>(
    `[data-edit-input="${node.id}"]`,
  );
  input?.blur();
}

async function saveEdit(node: Record<string, any>) {
  if (!node.editName?.trim() || node.editName === node.folderName) {
    node.isEditing = false;
    return;
  }
  try {
    await putMaterialFolderTreeUpdateApi({
      materialFolderId: node.id,
      folderName: node.editName,
    });
    ElMessage.success($t('sourceMaterial.tree.editSuccess'));
    node.folderName = node.editName;
    node.isEditing = false;
  } catch (err) {
    console.error(err);
    ElMessage.error($t('sourceMaterial.tree.editFailed'));
    node.isEditing = false;
  }
}

function addChild(node: Record<string, any>) {
  node.showAddInput = true;
  node.newChildName = '';
  nextTick(() => {
    const input = document.querySelector<HTMLInputElement>(
      `[data-add-input="${node.id}"]`,
    );
    input?.focus();
  });
}

async function saveChild(node: Record<string, any>) {
  if (!node.newChildName?.trim()) {
    node.showAddInput = false;
    return;
  }
  try {
    await postMaterialFolderTreeAddApi({
      parentId: node.id,
      folderName: node.newChildName,
    });
    await store.getFolderTree();
    node.showAddInput = false;
  } catch (err) {
    console.error(err);
    ElMessage.error($t('sourceMaterial.tree.addFailed'));
  }
}

async function deleteNode(node: Record<string, any>) {
  try {
    await ElMessageBox.confirm(
      $t('sourceMaterial.tree.confirmDelete', { name: node.folderName }),
      $t('common.prompt'),
      {
        confirmButtonText: $t('common.yes'),
        cancelButtonText: $t('common.no'),
        type: 'warning',
      },
    );
    await deleteMaterialFolderTreeApi({ materialFolderId: node.id });
    ElMessage.success($t('sourceMaterial.tree.deleteSuccess'));
    await store.getFolderTree();
    await store.getMaterialTypeTotal();
    if (
      folderActive.value?.id === node.id ||
      (folderTree.value?.length === 1 && !folderTree.value[0]?.children?.length)
    ) {
      folderActive.value = {};
      store.setMaterialType({
        label: $t('sourceMaterial.tree.unclassified'),
        prop: 'UNCLASSIFIED',
        name: 'UNCLASSIFIED',
      });
    } else if (folderActive.value?.id) {
      await store.getMaterialTotalNum();
      await store.getMaterialList();
    }
  } catch (err) {
    if (err !== 'cancel') {
      console.error(err);
      ElMessage.error($t('sourceMaterial.tree.deleteFailed'));
    }
  }
}

function initNodes(nodes: Array<Record<string, any>>) {
  nodes.forEach((node) => {
    if (!Array.isArray(node.children)) node.children = [];
    if (node.expanded === undefined) node.expanded = false;
    if (node.isEditing === undefined) node.isEditing = false;
    initNodes(node.children);
  });
}

function onDrop(event: DragEvent, node: Record<string, any>) {
  try {
    const dataStr = event.dataTransfer?.getData('application/json');
    if (dataStr?.trim()) {
      const dragData = JSON.parse(dataStr);
      if (dragData?.type === 'material') {
        handleDropItem(node);
      }
    }
  } catch (error) {
    console.log('onDrop:', error);
  } finally {
    dragOverNodeId.value = null;
    currentDragType.value = null;
  }
}

function onDragEnter(event: DragEvent, nodeId: number | string) {
  const hasJsonData =
    event.dataTransfer?.types &&
    Array.from(event.dataTransfer.types).includes('application/json');
  if (hasJsonData) {
    currentDragType.value = 'material';
    dragOverNodeId.value = nodeId;
  }
}

function onDragLeave() {
  dragOverNodeId.value = null;
}

function onDragOver(event: DragEvent, nodeId: number | string) {
  const hasJsonData =
    event.dataTransfer?.types &&
    Array.from(event.dataTransfer.types).includes('application/json');
  if (hasJsonData) {
    event.preventDefault();
    if (event.dataTransfer) event.dataTransfer.dropEffect = 'move';
    dragOverNodeId.value = nodeId;
  }
}

onMounted(() => initNodes(props.list));

watch(
  () => props.list,
  (newList) => initNodes(newList),
  { deep: true },
);
</script>

<template>
  <draggable
    v-bind="dragOptions"
    tag="div"
    class="nested_container"
    :list="list"
    item-key="id"
    @end="handleDragEnd"
  >
    <template #item="{ element: node }">
      <div
        class="node_wrapper"
        :data-node-id="node.id"
        :data-parent-id="parentId"
      >
        <template v-if="expanded">
          <div
            class="node_content"
            :class="{
              active: isActive(node),
              drag_over: isDragOver(node.id),
              line: parentId && parentId != '0',
            }"
            @drop.prevent="onDrop($event, node)"
            @dragover.prevent="onDragOver($event, node.id)"
            @dragenter.prevent="onDragEnter($event, node.id)"
            @dragleave="onDragLeave"
          >
            <el-icon
              v-if="node.children?.length"
              class="toggle_icon"
              :class="{ rotate_down: node.expanded }"
              @click.stop="node.expanded = !node.expanded"
            >
              <ArrowRight />
            </el-icon>

            <div
              class="node_info"
              @click.stop="handleNodeClick(node)"
              @dblclick.stop="enableEdit(node)"
            >
              <el-icon v-if="!node.isEditing" class="folder_icon"
                ><Folder
              /></el-icon>
              <el-tooltip
                v-if="!node.isEditing"
                placement="right"
                :show-after="200"
                :hide-after="0"
              >
                <template #content>
                  {{ node.folderName }}
                  <template v-if="node.fileCount"
                    >({{ node.fileCount }})</template
                  >
                </template>
                <span class="folder_name">
                  {{ node.folderName }}
                  <template v-if="node.fileCount"
                    >({{ node.fileCount }})</template
                  >
                </span>
              </el-tooltip>
              <el-input
                v-if="node.isEditing"
                v-model="node.editName"
                size="small"
                class="edit_input"
                :data-edit-input="node.id"
                @blur="saveEdit(node)"
                @keyup.enter="keyupEnter(node)"
              />
            </div>

            <div class="node_actions">
              <el-icon class="action_icon" @click.stop="addChild(node)"
                ><Plus
              /></el-icon>
              <el-icon
                v-if="!node.children?.length"
                class="action_icon danger"
                @click.stop="deleteNode(node)"
              >
                <Delete />
              </el-icon>
            </div>
          </div>

          <div v-if="node.showAddInput" class="add_input">
            <el-input
              v-model="node.newChildName"
              size="small"
              :data-add-input="node.id"
              @blur="saveChild(node)"
              @keydown.enter.prevent="saveChild(node)"
            />
          </div>

          <div
            class="node_children"
            :class="{
              line: node.children?.length && node.expanded,
            }"
          >
            <NestedDraggable
              :list="node.children"
              :parent-id="node.id"
              :is-search="isSearch"
              :expanded="node.expanded"
            />
          </div>
        </template>
      </div>
    </template>
  </draggable>
</template>

<style scoped lang="less">
.nested_container {
  width: 100%;
}
.node_wrapper {
  margin-bottom: 4px;
  position: relative;
}
.node_content {
  display: flex;
  align-items: center;
  padding: 6px 8px;
  border: 1px solid transparent;
  border-radius: 4px;
  color: var(--el-text-color-primary);
  background: transparent;
  transition: all 0.2s;
  &.line::before {
    content: '';
    position: absolute;
    left: -6px;
    top: 50%;
    transform: translateY(-50%);
    width: 6px;
    height: 1px;
    background: #1890ff;
  }
  &:hover {
    color: var(--el-text-color-primary);
    background: var(--el-fill-color-light);
    border-color: var(--el-color-primary-light-3);
    .node_actions {
      display: flex;
    }
  }
  &.active {
    color: var(--el-text-color-primary);
    background: var(--el-color-primary-light-9);
    border-color: var(--el-color-primary);
  }
  &.drag_over {
    border: 1px dashed var(--el-color-primary);
    background-color: var(--el-color-primary-light-9);
  }
}
.toggle_icon {
  margin-right: 8px;
  transition: transform 0.3s;
  cursor: pointer;
  &.rotate_down {
    transform: rotate(90deg);
  }
}
.node_info {
  flex: 1;
  display: flex;
  align-items: center;
  min-width: 0;
  cursor: move;
  .folder_icon {
    color: var(--el-color-primary);
    margin-right: 6px;
    font-size: 14px;
  }
  .folder_name {
    font-size: 14px;
    color: var(--el-text-color-regular);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .edit_input {
    width: 120px;
    margin: 0 6px;
  }
}
.node_actions {
  display: none;
  gap: 8px;
  margin-left: 8px;
  .action_icon {
    font-size: 14px;
    cursor: pointer;
    color: #1890ff;
    &.danger {
      color: #f5222d;
    }
  }
}
.node_children {
  padding-left: 12px;
  margin-top: 4px;
  position: relative;
  &.line::before {
    content: '';
    position: absolute;
    top: -4px;
    left: 6px;
    bottom: 0;
    width: 2px;
    background: linear-gradient(to bottom, #1890ff 0%, #40a9ff 100%);
  }
}
.add_input {
  margin: 4px 0 4px 12px;
  width: calc(100% - 12px);
}
:deep(.drag_ghost) {
  opacity: 0.6;
  border: 1px dashed #1890ff;
  background: #e6f7ff;
}
</style>
