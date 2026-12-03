<script lang="ts" setup>
/** Logo 上传：选择图片后上传到本机文件存储，v-model 是存储后的文件地址。 */
import { computed, ref } from 'vue';

import { Plus } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';

import { uploadPlatformLogoApi } from '#/api/core/platform-system';
import { formatProcessUrl } from '#/utils/asset-url';

const props = withDefaults(
  defineProps<{ fileSizeKb?: number; modelValue?: string }>(),
  { fileSizeKb: 5120, modelValue: '' },
);
const emit = defineEmits<{ 'update:modelValue': [value: string] }>();

const uploading = ref(false);
const src = computed(() =>
  props.modelValue ? formatProcessUrl(props.modelValue) : '',
);

function beforeUpload(file: File) {
  if (!/\.(?:jpe?g|png|bmp|gif)$/i.test(file.name)) {
    ElMessage.warning('仅支持 jpg、jpeg、png、bmp、gif 格式的图片');
    return false;
  }
  if (file.size > props.fileSizeKb * 1024) {
    ElMessage.warning(`图片不能超过 ${props.fileSizeKb / 1024}MB`);
    return false;
  }
  return true;
}
async function upload(options: any) {
  uploading.value = true;
  try {
    const form = new FormData();
    form.append('file', options.file);
    const r: any = await uploadPlatformLogoApi(form);
    const url = r?.data?.fileUrl || r?.data?.url;
    if (url) emit('update:modelValue', url);
    else ElMessage.error('上传失败');
  } catch {
    // 业务错误已由请求拦截器提示
  } finally {
    uploading.value = false;
  }
}
</script>

<template>
  <div class="logo-up">
    <el-upload
      accept=".jpg,.jpeg,.png,.bmp,.gif"
      :before-upload="beforeUpload"
      :http-request="upload"
      :show-file-list="false"
    >
      <img v-if="src" class="logo-img" :src="src" />
      <el-icon v-else class="logo-plus" :class="{ 'is-loading': uploading }">
        <Plus />
      </el-icon>
    </el-upload>
    <el-button
      v-if="modelValue"
      link
      type="danger"
      @click="emit('update:modelValue', '')"
    >
      移除
    </el-button>
  </div>
</template>

<style scoped>
.logo-up {
  display: flex;
  gap: 10px;
  align-items: flex-end;
}
.logo-img {
  display: block;
  width: 64px;
  height: 64px;
  object-fit: contain;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
}
.logo-plus {
  width: 64px;
  height: 64px;
  font-size: 22px;
  color: var(--el-text-color-secondary);
  border: 1px dashed var(--el-border-color);
  border-radius: 6px;
}
</style>
