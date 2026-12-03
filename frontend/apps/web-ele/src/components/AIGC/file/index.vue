<script setup lang="ts">
import { ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import { getMaterialFolderTreeApi } from '#/api';
import BodyBox from './body/index.vue';

const props = withDefaults(
  defineProps<{
    fileListLength?: number | string;
    fileSuffix?: string;
    maxLength?: number | string;
    mediaType?: string;
  }>(),
  {
    fileListLength: 0,
    fileSuffix: '',
    maxLength: 0,
    mediaType: '',
  },
);

const emit = defineEmits<{
  (event: 'submitAfter', rows: Array<Record<string, any>>): void;
}>();

const visible = ref(false);
const confirmLoading = ref(false);
const folderTree = ref<Array<Record<string, any>>>([]);
const bodyBoxRef = ref<InstanceType<typeof BodyBox>>();

function t(key: string, fallback: string) {
  const value = $t(key as never) as string;
  return value && value !== key ? value : fallback;
}

function sortTreeByField(
  tree: Array<Record<string, any>>,
  field: string,
): Array<Record<string, any>> {
  return [...tree]
    .sort((a, b) => (a?.[field] || 0) - (b?.[field] || 0))
    .map((node) => ({
      ...node,
      children:
        node.children && node.children.length
          ? sortTreeByField(node.children, field)
          : [],
    }));
}

async function open() {
  try {
    const response: any = await getMaterialFolderTreeApi();
    folderTree.value = sortTreeByField(response.data, 'sortIndex');
  } catch {
    folderTree.value = [];
  }
  visible.value = true;
}

function onClose() {
  visible.value = false;
  confirmLoading.value = false;
}

async function submitFn() {
  confirmLoading.value = true;
  try {
    const selectedRows = bodyBoxRef.value?.getCheckMaterials() || [];
    if (selectedRows.length === 0) {
      ElMessage.warning(
        t('aigcFileBody.pleaseSelectAtLeastOneContent', '请至少选择一项内容'),
      );
      return;
    }
    if (
      props.maxLength &&
      selectedRows.length + (props.fileListLength as any) > (props.maxLength as any)
    ) {
      ElMessage.warning(
        $t('aigcFileBody.fileUploadExceedsMaxLimit', {
          max: props.maxLength,
        }) as string,
      );
      return;
    }
    emit('submitAfter', selectedRows);
    onClose();
  } finally {
    confirmLoading.value = false;
  }
}

defineExpose({ open });
</script>

<template>
  <el-drawer
    v-model="visible"
    :title="t('textLibrary.materialLibrary', '素材库')"
    size="85%"
    :append-to-body="true"
    destroy-on-close
    @close="onClose"
  >
    <BodyBox
      ref="bodyBoxRef"
      :file-suffix="fileSuffix"
      :media-type="mediaType"
      :folder-tree="folderTree"
    />
    <template #footer>
      <div class="footer-box">
        <el-button @click="onClose">
          {{ t('textLibrary.materialLibraryCancel', '取消') }}
        </el-button>
        <el-button type="primary" :loading="confirmLoading" @click="submitFn">
          {{ t('textLibrary.materialLibrarySave', '确认') }}
        </el-button>
      </div>
    </template>
  </el-drawer>
</template>

<style scoped>
.footer-box {
  display: flex;
  justify-content: center;
  gap: 8px;
}
</style>
