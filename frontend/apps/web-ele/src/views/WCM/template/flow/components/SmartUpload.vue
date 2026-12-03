<script setup lang="ts">
import type { UploadRequestOptions } from 'element-plus';

import { computed, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { postCommonOssUploadApi } from '#/api';

const props = withDefaults(
  defineProps<{
    accept?: string;
    onError?: (file?: File) => void;
    onSuccess?: (payload: { name: string; url: string }) => void;
    type: string;
  }>(),
  {
    accept: '',
    onError: () => {},
    onSuccess: () => {},
  },
);

const uploading = ref(false);

const typeLabel = computed(() => {
  switch (props.type) {
    case 'image':
      return $t('wcm.image');
    case 'video':
      return $t('wcm.video');
    case 'audio':
      return $t('wcm.audio');
    case 'document':
      return $t('wcm.document');
    default:
      return $t('wcm.file');
  }
});

const acceptTypes = computed(() => {
  const map: Record<string, string> = {
    image: '.jpg,.jpeg,.png,.gif,.bmp,.webp',
    video: '.mp4,.mov,.avi,.wmv,.flv,.webm,.mkv',
    audio: '.wav,.mp3,.aac,.flac,.ogg,.wma,.aiff,.ape,.m4a',
    document: '.pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.txt',
  };
  return props.accept || map[props.type] || '';
});

function beforeUpload(file: File) {
  const typeMap: Record<string, string[]> = {
    image: ['image/jpeg', 'image/png', 'image/gif', 'image/bmp', 'image/webp'],
    video: [
      'video/mp4',
      'video/quicktime',
      'video/x-msvideo',
      'video/webm',
      'video/x-ms-wmv',
      'video/x-flv',
      'video/x-matroska',
    ],
    audio: [
      'audio/wav',
      'audio/mp3',
      'audio/mpeg',
      'audio/aac',
      'audio/flac',
      'audio/ogg',
      'audio/wma',
      'audio/x-ms-wma',
      'audio/aiff',
      'audio/x-aiff',
      'audio/ape',
      'audio/x-ape',
      'audio/m4a',
      'audio/mp4',
      'audio/x-m4a',
    ],
    document: [
      'application/pdf',
      'application/msword',
      'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
      'application/vnd.ms-excel',
      'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      'application/vnd.ms-powerpoint',
      'application/vnd.openxmlformats-officedocument.presentationml.presentation',
      'text/plain',
    ],
  };
  const extensionMap: Record<string, string[]> = {
    image: ['.jpg', '.jpeg', '.png', '.gif', '.bmp', '.webp'],
    video: ['.mp4', '.mov', '.avi', '.wmv', '.flv', '.webm', '.mkv'],
    audio: ['.wav', '.mp3', '.aac', '.flac', '.ogg', '.wma', '.aiff', '.ape', '.m4a'],
    document: ['.pdf', '.doc', '.docx', '.xls', '.xlsx', '.ppt', '.pptx', '.txt'],
  };
  const allowTypes = typeMap[props.type] || [];
  const allowExtensions = extensionMap[props.type] || [];
  const fileName = file.name.toLowerCase();
  const ok =
    allowTypes.includes(file.type) ||
    allowExtensions.some((ext) => fileName.endsWith(ext));
  if (!ok) {
    ElMessage.error($t('wcm.onlyUploadType', { type: typeLabel.value }));
    return false;
  }
  return true;
}

async function handleCustomRequest(options: UploadRequestOptions) {
  try {
    uploading.value = true;
    const formData = new FormData();
    formData.append('file', options.file);
    const result: any = await postCommonOssUploadApi(formData);
    if (result?.code === 200) {
      const fileUrl = result.data?.fileUrl || result.data?.url;
      props.onSuccess({ url: fileUrl, name: options.file.name });
      ElMessage.success($t('wcm.uploadSuccess'));
    }
  } catch (error: any) {
    // ElMessage.error(error?.message || $t('wcm.uploadFailed'));
    props.onError(options.file);
  } finally {
    uploading.value = false;
  }
}
</script>

<template>
  <el-upload
    :accept="acceptTypes"
    :show-file-list="false"
    :before-upload="beforeUpload"
    :http-request="handleCustomRequest"
  >
    <slot>
      <el-button type="primary" :loading="uploading">
        {{
          uploading
            ? $t('wcm.uploading')
            : $t('wcm.clickUpload', { type: typeLabel })
        }}
      </el-button>
    </slot>
  </el-upload>
</template>
