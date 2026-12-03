<script setup lang="ts">
import { ref, watch } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { downloadAccountTemplateApi, importAccountXlsxApi } from '#/api';

const props = withDefaults(
  defineProps<{
    params?: Record<string, any>;
    fileFormat?: string;
    fileName?: string;
    fileSize?: number;
  }>(),
  {
    params: () => ({}),
    fileFormat: '.xls,.xlsx',
    fileName: 'file',
    fileSize: 51200,
  },
);

const visible = defineModel<boolean>({ default: false });

const emit = defineEmits<{
  getPageList: [];
}>();

const confirmLoading = ref(false);
const importFile = ref<File | null>(null);

watch(visible, (val) => {
  if (!val) {
    importFile.value = null;
  }
});

function downloadBlob(blob: Blob, filename: string) {
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  document.body.append(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(a.href);
}

async function downloadTemplate() {
  try {
    const { blob, filename } = await downloadAccountTemplateApi();
    downloadBlob(blob, filename);
  } catch (error) {
    console.error(error);
  }
}

function onImportFileChange(uploadFile: any) {
  const file = uploadFile?.raw as File | undefined;
  if (!file) {
    importFile.value = null;
    return;
  }

  const fileType = file.name.split('.').pop()?.toLowerCase() || '';
  if (!props.fileFormat.toLowerCase().split(',').includes(`.${fileType}`)) {
    ElMessage.warning(
      $t('common.fileFormatError', { format: props.fileFormat }),
    );
    importFile.value = null;
    return;
  }

  if (file.size / 1024 > props.fileSize) {
    ElMessage.error($t('common.fileSizeError', { size: props.fileSize }));
    importFile.value = null;
    return;
  }

  importFile.value = file;
}

function onCancel() {
  importFile.value = null;
  visible.value = false;
}

async function onSave() {
  if (!importFile.value) {
    ElMessage.warning($t('netWorkConfig.pleaseInputFile'));
    return;
  }

  confirmLoading.value = true;
  try {
    const formData = new FormData();
    Object.entries(props.params || {}).forEach(([key, value]) => {
      if (value !== null && value !== undefined && value !== '') {
        formData.append(key, String(value));
      }
    });
    formData.append(props.fileName, importFile.value);

    const response: any = await importAccountXlsxApi(formData);
    ElMessage.success($t('common.operationSuccess'));
    emit('getPageList');
    onCancel();
  } catch (error) {
    console.error(error);
    // ElMessage.error($t('common.operationFailed'));
  } finally {
    confirmLoading.value = false;
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('common.import')"
    width="500px"
    destroy-on-close
    :close-on-click-modal="false"
    @close="onCancel"
  >
    <div class="content">
      <el-button type="primary" link @click="downloadTemplate">
        {{ $t('netWorkConfig.downloadTemplate') }}
      </el-button>
      <br />
      <br />
      <el-upload
        :auto-upload="false"
        :limit="1"
        :accept="fileFormat"
        :on-change="onImportFileChange"
        :show-file-list="true"
      >
        <el-button>{{ $t('common.selectFile') }}</el-button>
      </el-upload>
      <slot name="footerText" />
    </div>
    <template #footer>
      <el-button @click="onCancel">{{ $t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="confirmLoading" @click="onSave">
        {{ $t('common.confirm') }}
      </el-button>
    </template>
  </el-dialog>
</template>
