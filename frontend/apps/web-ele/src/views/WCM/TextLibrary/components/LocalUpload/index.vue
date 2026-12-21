<script setup lang="ts">
import { ref } from 'vue';

import { $t } from '@vben/locales';

import { UploadFilled } from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';
import type { UploadFile, UploadRawFile } from 'element-plus';

import { socialClient } from '#/api/request';

const props = withDefaults(
  defineProps<{
    multiple?: boolean;
  }>(),
  {
    multiple: false,
  },
);

const emit = defineEmits<{
  updateCell: [url: string];
  updateCellAll: [urls: string[]];
}>();

const visible = ref(false);
const uploadFileType =
  '.mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif';
const fileList = ref<Array<Record<string, any>>>([]);
const isUpload = ref(false);

function open() {
  fileList.value = [];
  isUpload.value = false;
  visible.value = true;
}

function cancelFn() {
  if (isUpload.value && props.multiple) {
    emit(
      'updateCellAll',
      fileList.value.map((el) => el.fileUrl).filter(Boolean),
    );
    isUpload.value = false;
  }
  visible.value = false;
}

function validateFileType(file: UploadRawFile) {
  const ext = file.name.split('.').pop()?.toLowerCase() || '';
  return uploadFileType.toLowerCase().split(',').includes(`.${ext}`);
}

function validateFileSize(file: UploadRawFile) {
  return file.size <= 500 * 1024 * 1024;
}

async function customUpload(options: { file: UploadRawFile }) {
  const { file } = options;
  try {
    const formData = new FormData();
    formData.append('file', file);
    const res: any = await socialClient.request('/oss/upload', {
      data: formData,
      method: 'POST',
      headers: { 'Content-Type': 'multipart/form-data' },
    });
    const data = res?.data ?? res;
    const fileUrl = data?.fileUrl || '';
    if (!props.multiple) {
      emit('updateCell', fileUrl);
    } else {
      isUpload.value = true;
    }
    fileList.value.push({
      uid: file.uid,
      name: file.name,
      fileUrl,
      status: 'success',
    });
  } catch {
    ElMessage.error($t('textLibrary.uploadFailed'));
  }
}

function beforeUpload(file: UploadRawFile) {
  if (!validateFileType(file)) {
    ElMessage.warning(
      $t('textLibrary.fileTypeError', { types: uploadFileType }),
    );
    return false;
  }
  if (!validateFileSize(file)) {
    ElMessage.warning($t('textLibrary.fileSizeLimit'));
    return false;
  }
  return true;
}

function onRemove(file: UploadFile) {
  const index = fileList.value.findIndex((item) => item.uid === file.uid);
  if (index !== -1) fileList.value.splice(index, 1);
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('textLibrary.localUpload')"
    width="800px"
    :close-on-click-modal="false"
    destroy-on-close
    @close="cancelFn"
  >
    <div class="upload-wrap">
      <el-upload
        drag
        multiple
        :accept="uploadFileType"
        :http-request="customUpload"
        :before-upload="beforeUpload"
        :file-list="fileList as any"
        :on-remove="onRemove"
      >
        <el-icon class="upload-icon"><UploadFilled /></el-icon>
        <div class="el-upload__text">
          {{ $t('textLibrary.uploadDragText') }}
        </div>
        <template #tip>
          <div class="el-upload__tip">
            {{ $t('textLibrary.uploadDragHint') }}
          </div>
        </template>
      </el-upload>
    </div>
  </el-dialog>
</template>

<style scoped lang="less">
.upload-wrap {
  padding-bottom: 20px;

  :deep(.el-upload-dragger) {
    min-height: 360px;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
  }
}

.upload-icon {
  font-size: 48px;
  color: var(--el-color-primary);
  margin-bottom: 12px;
}
</style>
