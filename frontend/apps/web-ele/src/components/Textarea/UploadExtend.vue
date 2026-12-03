<script setup lang="ts">
import type { UploadRequestOptions } from 'element-plus';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import { socialClient } from '#/api/request';
import { resolveRequestPath, splitHttpUrl } from '#/utils/dynamic-form-http';

const props = withDefaults(
  defineProps<{
    fileFormat?: string;
    httpMethods?: string;
    httpUrl?: string;
    label?: string;
  }>(),
  {
    fileFormat: '.txt',
    httpMethods: 'POST',
    httpUrl: '',
    label: '',
  },
);

const emit = defineEmits<{
  update: [value: string];
}>();

function t(key: string, fallback: string) {
  const v = $t(key as never) as string;
  return v && v !== key ? v : fallback;
}

function validateFileType(file: File) {
  const ext = file.name.split('.').pop()?.toLowerCase() || '';
  const allowed = props.fileFormat
    .toLowerCase()
    .split(',')
    .map((s) => s.trim().replace(/^\./, ''));
  return allowed.includes(ext);
}

function validateFileSize(file: File) {
  const maxSize = 500 * 1024 * 1024;
  return file.size <= maxSize;
}

async function customRequest(option: UploadRequestOptions) {
  const file = option.file as File;
  try {
    const { params, path } = splitHttpUrl(props.httpUrl);
    const requestPath = resolveRequestPath(path);
    const formData = new FormData();
    formData.append('file', file);
    Object.entries(params).forEach(([key, value]) => {
      formData.append(key, `${value ?? ''}`);
    });
    const method = (props.httpMethods || 'POST').toUpperCase();
    const response: any = await socialClient.request(requestPath, {
      data: formData,
      headers: { 'Content-Type': 'multipart/form-data' },
      method,
    });
    const payload = response?.data ?? response;
    let text = '';
    if (typeof payload === 'string') text = payload;
    else if (typeof payload?.text === 'string') text = payload.text;
    else if (typeof payload?.content === 'string') text = payload.content;
    else if (payload != null) text = String(payload);
    emit('update', text);
    option.onSuccess?.(response as any);
  } catch (error: any) {
    option.onError?.(error as any);
  }
}

function beforeUpload(file: File) {
  if (!validateFileType(file)) {
    ElMessage.warning(
      t('common.fileFormatError', '文件格式错误').replace(
        '{format}',
        props.fileFormat,
      ),
    );
    return false;
  }
  if (!validateFileSize(file)) {
    ElMessage.warning(t('common.fileSizeError', '文件大小超出限制'));
    return false;
  }
  return true;
}
</script>

<template>
  <div class="upload-extend">
    <el-upload
      :show-file-list="false"
      :accept="fileFormat"
      :before-upload="beforeUpload"
      :http-request="customRequest"
    >
      <a href="javascript:;">
        {{ t('common.import', '导入') }}{{ label }}
      </a>
    </el-upload>
  </div>
</template>

<style scoped lang="less">
.upload-extend {
  display: inline-flex;
  align-items: center;

  a {
    color: var(--el-color-primary);
    font-size: 14px;
    text-decoration: none;
    cursor: pointer;
    transition: color 0.2s;

    &:hover {
      color: var(--el-color-primary-light-3);
    }
  }
}
</style>
