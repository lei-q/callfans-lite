<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref } from 'vue';

import { $t } from '@vben/locales';

import {
  Close,
  Document,
  UploadFilled,
} from '#/components/AppIcon/element-plus';
import type { UploadRawFile } from 'element-plus';
import { ElMessage } from 'element-plus';

import { postMaterialUploadApi } from '#/api';
import { useSourceMaterialStore } from '#/store';

defineOptions({ name: 'UploadCom' });

type UploadItem = {
  lastModified?: number;
  name: string;
  originFileObj: File;
  raw?: File;
  response?: string;
  size: number;
  source: 'directory' | 'file';
  status?: 'fail' | 'success' | 'uploading';
  type: string;
  uid: number | string;
  webkitRelativePath?: string;
};

const store = useSourceMaterialStore();
const loading = ref(false);
const uploadFileType =
  '.mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif';
const fileFileList = ref<UploadItem[]>([]);
const directoryFileList = ref<UploadItem[]>([]);
const pendingFiles = ref<UploadItem[]>([]);
const fileInputRef = ref<HTMLInputElement>();
const directoryInputRef = ref<HTMLInputElement>();
let uploadTimer: ReturnType<typeof setTimeout> | undefined;

function genFileUid() {
  return `${Date.now()}_${Math.random().toString(36).slice(2)}`;
}

function triggerFileSelect() {
  fileInputRef.value?.click();
}

function triggerDirectorySelect() {
  directoryInputRef.value?.click();
}

function processSelectedFiles(files: File[], source: 'directory' | 'file') {
  files.forEach((file) => {
    const raw = file as UploadRawFile & { uid?: number | string };
    raw.uid = genFileUid();
    beforeUpload(raw, [], source);
  });
  scheduleBatchUpload(source);
}

function onFileInputChange(event: Event) {
  const input = event.target as HTMLInputElement;
  const files = input.files ? [...input.files] : [];
  input.value = '';
  if (!files.length) return;
  processSelectedFiles(files, 'file');
}

function onFileDrop(event: DragEvent) {
  event.preventDefault();
  const files = event.dataTransfer?.files;
  if (!files?.length) return;
  processSelectedFiles([...files], 'file');
}

function onDirectoryInputChange(event: Event) {
  const input = event.target as HTMLInputElement;
  const files = input.files ? [...input.files] : [];
  input.value = '';
  if (!files.length) return;
  processSelectedFiles(files, 'directory');
}

function onDirectoryDrop(event: DragEvent) {
  event.preventDefault();
  const files = event.dataTransfer?.files;
  if (!files?.length) return;
  processSelectedFiles([...files], 'directory');
}

onBeforeUnmount(() => {
  if (uploadTimer) clearTimeout(uploadTimer);
});

function validateFileType(file: File) {
  const fileType = file.name.split('.').pop()?.toLowerCase() || '';
  if (!fileType) return false;
  return uploadFileType.toLowerCase().split(',').includes(`.${fileType}`);
}

function validateFileSize(file: File) {
  const maxSize = 500 * 1024 * 1024;
  return file.size <= maxSize;
}

function getUploadRaw(file: UploadItem) {
  return file.originFileObj || file.raw;
}

function addFileList(file: UploadRawFile, source: 'directory' | 'file') {
  const list = source === 'file' ? fileFileList.value : directoryFileList.value;
  if (list.some((item) => item.uid === file.uid)) return;

  const data: UploadItem = {
    uid: file.uid ?? genFileUid(),
    name: file.name,
    size: file.size,
    type: file.type,
    lastModified: file.lastModified,
    originFileObj: file,
    raw: file,
    webkitRelativePath: (file as File & { webkitRelativePath?: string })
      .webkitRelativePath,
    source,
    status: 'uploading',
  };
  if (source === 'file') {
    fileFileList.value.push(data);
  } else {
    directoryFileList.value.push(data);
  }
}

function updateFileList(
  file: UploadRawFile | UploadItem,
  status: UploadItem['status'],
  response: string,
  source: 'directory' | 'file',
) {
  const list = source === 'file' ? fileFileList.value : directoryFileList.value;
  const fileItem = list.find((el) => el.uid === file.uid);
  if (fileItem) {
    fileItem.status = status;
    fileItem.response = response;
  }
}

function beforeUpload(
  file: UploadRawFile,
  _fileList: UploadRawFile[],
  source: 'directory' | 'file',
) {
  if (source === 'directory' && !validateFileType(file)) {
    return false;
  }

  addFileList(file, source);
  const isValidSize = validateFileSize(file);

  if (source === 'file') {
    const isValidType = validateFileType(file);
    if (!isValidType) {
      const response = $t('sourceMaterial.upload.invalidFormat', {
        types: uploadFileType,
      });
      ElMessage.warning(response);
      updateFileList(file, 'fail', response, source);
      return false;
    }
  }

  if (!isValidSize) {
    if (source === 'file' || validateFileType(file)) {
      const response = $t('sourceMaterial.upload.sizeExceeded');
      ElMessage.warning(response);
      updateFileList(file, 'fail', response, source);
    }
    return false;
  }

  return false;
}

function scheduleBatchUpload(source: 'directory' | 'file') {
  if (uploadTimer) clearTimeout(uploadTimer);
  uploadTimer = setTimeout(() => {
    nextTick(() => {
      if (source === 'directory') {
        nextTick(() => {
          if (directoryFileList.value.length === 0) {
            ElMessage.warning(
              $t('sourceMaterial.upload.directoryEmptyWarning'),
            );
            return;
          }
          collectPendingFiles(source);
          void batchUploadFiles(source);
        });
        return;
      }
      collectPendingFiles(source);
      void batchUploadFiles(source);
    });
  }, 300);
}

async function batchUploadFiles(sourceType: 'directory' | 'file') {
  if (pendingFiles.value.length === 0 || loading.value) return;

  loading.value = true;
  const formData = new FormData();
  const filesToUpload = [...pendingFiles.value];

  filesToUpload.forEach((file) => {
    const raw = getUploadRaw(file);
    if (!raw) return;
    const fileName = raw.webkitRelativePath || raw.name;
    formData.append('files', raw, fileName);
  });

  if (!formData.has('files')) {
    loading.value = false;
    return;
  }

  try {
    const res: any = await postMaterialUploadApi(formData);
    const code = Number(res?.code);
    if (code !== 200 && code !== 200) {
      const message = res?.msg || $t('sourceMaterial.upload.uploadFailed');
      filesToUpload.forEach((file) => {
        updateFileList(file, 'fail', message, file.source);
      });
      return;
    }

    filesToUpload.forEach((file) => {
      updateFileList(
        file,
        'success',
        $t('sourceMaterial.upload.uploadSuccess'),
        file.source,
      );
    });
    pendingFiles.value = pendingFiles.value.filter(
      (f) => !filesToUpload.some((uploaded) => uploaded.uid === f.uid),
    );

    if (sourceType === 'directory') {
      ElMessage.success($t('sourceMaterial.upload.uploadSuccessFiltered'));
    }
    await Promise.all([store.getMaterialTypeTotal(), store.getFolderTree()]);
  } catch (error) {
    console.error('批量上传失败:', error);
    filesToUpload.forEach((file) => {
      updateFileList(
        file,
        'fail',
        $t('sourceMaterial.upload.uploadFailed'),
        file.source,
      );
    });
  } finally {
    loading.value = false;
  }
}

function isPendingUpload(file: UploadItem) {
  return file.status === 'uploading' || !file.status;
}

function collectPendingFiles(source: 'directory' | 'file') {
  pendingFiles.value = [];
  const list = source === 'file' ? fileFileList.value : directoryFileList.value;
  list.forEach((file) => {
    if (isPendingUpload(file)) {
      file.source = source;
      pendingFiles.value.push(file);
    }
  });
}

function removeEvent(file: UploadItem, source: 'directory' | 'file') {
  if (source === 'file') {
    const index = fileFileList.value.findIndex((ele) => ele.uid === file.uid);
    if (index !== -1) fileFileList.value.splice(index, 1);
  } else {
    const index = directoryFileList.value.findIndex(
      (ele) => ele.uid === file.uid,
    );
    if (index !== -1) directoryFileList.value.splice(index, 1);
  }
}

function onRemoveFile(file: UploadItem) {
  removeEvent(file, 'file');
}

function onRemoveDirectory(file: UploadItem) {
  removeEvent(file, 'directory');
}
</script>

<template>
  <div class="upload_wrap">
    <div class="upload_dragger upload_dragger_file_container">
      <div class="el-upload el-upload--text">
        <div
          class="el-upload-dragger"
          @click="triggerFileSelect"
          @drop.prevent="onFileDrop"
          @dragover.prevent
        >
          <input
            ref="fileInputRef"
            type="file"
            name="files"
            multiple
            :accept="uploadFileType"
            class="file-input-hidden"
            @change="onFileInputChange"
          />
          <p class="ant-upload-drag-icon">
            <el-icon><UploadFilled /></el-icon>
          </p>
          <p class="ant-upload-text">
            {{ $t('sourceMaterial.upload.dragPrefix') }}
            <span class="highlight-text">{{
              $t('sourceMaterial.upload.fileKeyword')
            }}</span>
            {{ $t('sourceMaterial.upload.dragSuffix') }}
          </p>
          <p class="ant-upload-hint">{{ $t('sourceMaterial.upload.hint') }}</p>
        </div>
      </div>

      <ul
        v-if="fileFileList.length"
        class="el-upload-list el-upload-list--text manual-file-list"
      >
        <li
          v-for="file in fileFileList"
          :key="file.uid"
          class="el-upload-list__item"
        >
          <div class="el-upload-list__item-info">
            <span class="el-upload-list__item-name">
              <el-icon><Document /></el-icon>
              <span class="el-upload-list__item-file-name">{{
                file.name
              }}</span>
            </span>
          </div>
          <el-icon
            class="directory-file-remove"
            @click.stop="onRemoveFile(file)"
          >
            <Close />
          </el-icon>
        </li>
      </ul>
    </div>

    <div class="upload_dragger upload_dragger_directory_container">
      <div class="el-upload el-upload--text">
        <div
          class="el-upload-dragger"
          @click="triggerDirectorySelect"
          @drop.prevent="onDirectoryDrop"
          @dragover.prevent
        >
          <input
            ref="directoryInputRef"
            type="file"
            name="files"
            multiple
            webkitdirectory
            class="directory-input-hidden"
            @change="onDirectoryInputChange"
          />
          <p class="ant-upload-drag-icon">
            <el-icon><UploadFilled /></el-icon>
          </p>
          <p class="ant-upload-text">
            {{ $t('sourceMaterial.upload.dragPrefix') }}
            <span class="highlight-text">{{
              $t('sourceMaterial.upload.folderKeyword')
            }}</span>
            {{ $t('sourceMaterial.upload.dragSuffix') }}
          </p>
          <p class="ant-upload-hint">{{ $t('sourceMaterial.upload.hint') }}</p>
        </div>
      </div>

      <ul
        v-if="directoryFileList.length"
        class="el-upload-list el-upload-list--text"
      >
        <li
          v-for="file in directoryFileList"
          :key="file.uid"
          class="el-upload-list__item"
        >
          <div class="el-upload-list__item-info">
            <span class="el-upload-list__item-name">
              <el-icon><Document /></el-icon>
              <span class="el-upload-list__item-file-name">{{
                file.name
              }}</span>
            </span>
          </div>
          <el-icon
            class="directory-file-remove"
            @click.stop="onRemoveDirectory(file)"
          >
            <Close />
          </el-icon>
        </li>
      </ul>
    </div>
  </div>
</template>

<style scoped lang="less">
.upload_wrap {
  max-height: calc(100vh - 220px);
  display: grid;
  grid-template-columns: 1fr 1fr;
  column-gap: 16px;

  .upload_dragger {
    width: 100%;
    display: flex;
    flex-direction: column;

    :deep(.el-upload) {
      width: 100%;
      min-height: 450px;
      box-sizing: border-box;
      background-color: #fafafa;
      border: 1px dashed #d9d9d9;
      border-radius: 4px;
      transition: border-color 0.3s;
      display: flex;
      flex-direction: column;

      &:hover {
        border-color: #40a9ff;
      }
    }

    :deep(.el-upload-dragger) {
      width: 100%;
      flex: 1;
      padding: 16px 8px 8px;
      box-sizing: border-box;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      background: transparent;
      border: none;
      cursor: pointer;

      .ant-upload-drag-icon {
        margin-bottom: 20px;
        font-size: 48px;
        line-height: 1;
        color: #40a9ff !important;
      }

      .ant-upload-text {
        margin: 0 0 4px;
        padding: 0 8px;
        font-size: 16px;
        line-height: 1.5715;
        color: rgba(0, 0, 0, 0.85) !important;
        text-align: center;
      }

      .ant-upload-hint {
        margin: 0;
        padding: 0 8px;
        font-size: 14px;
        line-height: 1.5715;
        color: rgba(0, 0, 0, 0.45) !important;
        text-align: center;
      }

      .highlight-text {
        color: #ff4d4f !important;
        font-weight: bold;
      }
    }

    :deep(.el-upload-list),
    .manual-file-list {
      margin-top: 8px;
      padding: 0 4px;
      text-align: left;
      box-sizing: border-box;
      max-height: 200px;
      overflow-y: auto;
      list-style: none;
    }

    :deep(.el-upload-list__item),
    .el-upload-list .el-upload-list__item {
      position: relative;
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 4px;
      box-sizing: border-box;

      .el-upload-list__item-name,
      .el-upload-list__item-file-name {
        color: #52c41a !important;
        display: inline-flex;
        align-items: center;
        gap: 6px;
      }

      .el-upload-list__item-name .el-icon {
        color: #52c41a !important;
      }

      .directory-file-remove {
        cursor: pointer;
        color: var(--el-text-color-regular);
        &:hover {
          color: #ff4d4f;
        }
      }
    }
  }

  .upload_dragger_file_container,
  .upload_dragger_directory_container {
    .file-input-hidden,
    .directory-input-hidden {
      display: none;
    }
  }
}

html.dark {
  .upload_wrap .upload_dragger {
    :deep(.el-upload) {
      background-color: #141414;
      border-color: #434343;
    }

    :deep(.el-upload-dragger) {
      .ant-upload-text {
        color: rgba(255, 255, 255, 0.85) !important;
      }

      .ant-upload-hint {
        color: rgba(255, 255, 255, 0.45) !important;
      }
    }
  }
}
</style>
