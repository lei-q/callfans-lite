<script setup lang="ts">
/**
 * 文件上传（抽屉）：把文件拖入或选择，固定上传到设备 /sdcard/Movies 并触发媒体扫描，
 * 手机相册可直接看到。云机走云平台上传 + 脚本广播，真机走原有 adb 代理。
 * 不再提供设备文件浏览、下载、新建/删除/重命名。
 */
import { computed, onMounted, ref } from 'vue';

import axios from 'axios';
import { ElMessage } from 'element-plus';
import { useI18n } from 'vue-i18n';

import {
  postDeviceCloudPhoneFileUploadApi,
  postDeviceCloudPhoneScriptApi,
} from '#/api/core/cloud';
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import { resolveCloudDeviceId } from '#/utils/cloud-script';

defineOptions({ name: 'FileManager' });

const TARGET_DIR = '/sdcard/Movies';

interface UploadItem {
  id: string;
  message: string;
  name: string;
  size: number;
  state: 'done' | 'error' | 'uploading';
}

interface CloudResultItem {
  message?: string;
  remark?: string;
  status?: number;
  success?: boolean;
}

const props = defineProps({
  device: {
    type: Object,
    required: true,
  },
});

const { t } = useI18n();

const deviceSerial = computed(
  () => props.device?.serial || props.device?.deviceIp || '',
);

/** 当前设备是否为云机（CLOUD_PHONE chipCode / CLOUD deviceType） */
const isCloudDevice = computed(
  () => resolveViewerKind(props.device) === 'vmaos',
);

/** 云机接口需要的平台设备编号（mobile_device.id） */
const platformDeviceId = computed(() => resolveCloudDeviceId(props.device));

const httpPath = ref('');
const isDeviceConnected = computed(() => {
  if (isCloudDevice.value) return !!platformDeviceId.value;
  return !!deviceSerial.value && !!httpPath.value;
});

const fileInput = ref<HTMLInputElement | null>(null);
const items = ref<UploadItem[]>([]);
const dragging = ref(false);
const uploading = ref(false);
let dragDepth = 0;

const doneCount = computed(
  () => items.value.filter((it) => it.state === 'done').length,
);

function size(n: number) {
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  if (n < 1024 ** 3) return `${(n / 1024 / 1024).toFixed(1)} MB`;
  return `${(n / 1024 ** 3).toFixed(2)} GB`;
}

function stateLabel(it: UploadItem) {
  if (it.state === 'done') return t('fileManager.upload.stateDone');
  if (it.state === 'error') return t('fileManager.upload.stateError');
  return t('fileManager.upload.stateUploading');
}

function shellQuote(s: string) {
  return `'${s.replaceAll("'", "'\\''")}'`;
}

function cloudFailed(item?: CloudResultItem | null) {
  if (!item) return true;
  return (
    item.success === false ||
    item.status === -1 ||
    item.status === -2 ||
    item.status === -3 ||
    item.status === 0 ||
    item.status === 1 ||
    item.status === 2
  );
}

function cloudError(item?: CloudResultItem | null) {
  if (!item) return t('fileManager.messages.cloudScriptNoData');
  if (item.remark || item.message) return item.remark || item.message || '';
  return t('fileManager.messages.cloudScriptFailed', {
    status: item.status,
  });
}

async function scanMedia(remotePath: string) {
  const uri = `file://${remotePath}`;
  const command = `am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d ${shellQuote(uri)}`;
  if (isCloudDevice.value) {
    const res = await postDeviceCloudPhoneScriptApi(
      [platformDeviceId.value],
      command,
    );
    const item = res?.data?.[0];
    if (cloudFailed(item)) throw new Error(cloudError(item));
    return;
  }
  const res = await axios.post(`${httpPath.value}/adb/shell`, {
    serial: deviceSerial.value,
    args: command,
  });
  const output = String(res?.data?.result ?? '');
  if (/\b(error|exception)\b/i.test(output)) {
    throw new Error(output.trim());
  }
}

async function uploadOne(file: File) {
  const remotePath = `${TARGET_DIR}/${file.name}`;
  if (isCloudDevice.value) {
    if (!platformDeviceId.value) {
      throw new Error(t('fileManager.messages.cloudDeviceIdMissing'));
    }
    const res = await postDeviceCloudPhoneFileUploadApi(
      [platformDeviceId.value],
      file,
      remotePath,
    );
    const item = res?.data?.[0];
    if (cloudFailed(item)) throw new Error(cloudError(item));
  } else {
    const formData = new FormData();
    formData.append('file', file);
    formData.append('serial', deviceSerial.value);
    formData.append('filePath', remotePath);
    const res = await axios.post(`${httpPath.value}/adb/pushServer`, formData, {
      headers: {
        'Content-Type': 'multipart/form-data',
      },
    });
    if (res.data.success !== true) {
      throw new Error(res.data.error || 'upload failed');
    }
  }
  try {
    await scanMedia(remotePath);
  } catch (error: any) {
    throw new Error(
      t('fileManager.upload.mediaScanFailed', {
        error: error?.message || String(error),
      }),
    );
  }
}

async function uploadFiles(files: File[]) {
  if (
    files.length === 0 ||
    uploading.value ||
    !isDeviceConnected.value
  ) {
    return;
  }
  uploading.value = true;
  try {
    for (const file of files) {
      items.value.push({
        id: `${Date.now()}-${Math.random().toString(36).slice(2)}`,
        message: '',
        name: file.name,
        size: file.size,
        state: 'uploading',
      });
      const item = items.value[items.value.length - 1]!;
      try {
        await uploadOne(file);
        item.state = 'done';
        item.message = t('fileManager.messages.uploadSuccess', {
          fileName: file.name,
        });
        ElMessage.success(item.message);
      } catch (error: any) {
        item.state = 'error';
        item.message = t('fileManager.messages.uploadFailed', {
          error: error?.message || String(error),
        });
        ElMessage.error(item.message);
      }
    }
  } finally {
    uploading.value = false;
  }
}

function pick() {
  if (!uploading.value) fileInput.value?.click();
}

function onInput(ev: Event) {
  const input = ev.target as HTMLInputElement;
  const files = [...(input.files ?? [])];
  input.value = '';
  if (files.length > 0) void uploadFiles(files);
}

function onDragEnter(ev: DragEvent) {
  ev.preventDefault();
  dragDepth += 1;
  dragging.value = true;
}

function onDragLeave(ev: DragEvent) {
  ev.preventDefault();
  dragDepth = Math.max(0, dragDepth - 1);
  if (dragDepth === 0) dragging.value = false;
}

function onDrop(ev: DragEvent) {
  ev.preventDefault();
  dragDepth = 0;
  dragging.value = false;
  if (uploading.value) {
    ElMessage.warning(t('fileManager.upload.stateUploading'));
    return;
  }
  const files = [...(ev.dataTransfer?.files ?? [])];
  if (files.length > 0) void uploadFiles(files);
}

onMounted(() => {
  if (!isCloudDevice.value) {
    const hostname =
      import.meta.env.MODE === 'development'
        ? 'test.callfansai.cn'
        : window.location.host;
    const connIp =
      props.device.chipCode === 'AIBOX_L02'
        ? `https://${hostname}/${props.device.connIp}/3333`
        : `https://${hostname}/${hostname}/3333`;
    httpPath.value = connIp;
  }
});
</script>

<template>
  <div class="file-upload">
    <div v-if="!isDeviceConnected" class="file-upload__error">
      <el-alert
        :closable="false"
        show-icon
        :title="$t('fileManager.connectionError.title')"
        :description="$t('fileManager.connectionError.description')"
        type="error"
      />
    </div>

    <template v-else>
      <div
        class="fu-drop"
        :class="{ 'is-busy': uploading, 'is-dragging': dragging }"
        role="button"
        tabindex="0"
        @click="pick"
        @keydown.enter.prevent="pick"
        @keydown.space.prevent="pick"
        @dragenter.prevent="onDragEnter"
        @dragover.prevent
        @dragleave.prevent="onDragLeave"
        @drop.prevent="onDrop"
      >
        <div class="fu-drop__icon" aria-hidden="true">⇧</div>
        <strong v-if="uploading">
          {{
            $t('fileManager.upload.uploading', {
              done: doneCount,
              total: items.length,
            })
          }}
        </strong>
        <strong v-else>{{ $t('fileManager.upload.dropTitle') }}</strong>
        <p>{{ $t('fileManager.upload.dropDesc') }}</p>
        <span class="fu-drop__hint">
          {{ $t('fileManager.upload.multipleHint') }}
        </span>
        <input
          ref="fileInput"
          hidden
          multiple
          type="file"
          @change="onInput"
          @click.stop
        />
      </div>

      <ul v-if="items.length" class="fu-list">
        <li
          v-for="it in items"
          :key="it.id"
          class="fu-item"
          :class="`is-${it.state}`"
        >
          <div class="fu-item__row">
            <span class="fu-item__name" :title="it.name">{{ it.name }}</span>
            <span class="fu-item__size">{{ size(it.size) }}</span>
            <span class="fu-item__state">{{ stateLabel(it) }}</span>
          </div>
          <p v-if="it.message" class="fu-item__msg">{{ it.message }}</p>
        </li>
      </ul>
    </template>
  </div>
</template>

<style lang="scss" scoped>
.file-upload {
  height: 100%;
  overflow: auto;
  padding: 16px 0;
}
.fu-drop {
  display: flex;
  flex-direction: column;
  gap: 6px;
  align-items: center;
  justify-content: center;
  min-height: 220px;
  padding: 24px;
  text-align: center;
  cursor: pointer;
  border: 2px dashed #dcdfe6;
  border-radius: 12px;
  background: #f8f9fb;
  transition:
    border-color 0.2s,
    background 0.2s;
}
.fu-drop:hover,
.fu-drop:focus-visible,
.fu-drop.is-dragging {
  border-color: #409eff;
  outline: none;
  background: #ecf5ff;
}
.fu-drop.is-busy {
  cursor: progress;
  opacity: 0.8;
}
.fu-drop__icon {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  margin-bottom: 4px;
  font-size: 24px;
  color: #409eff;
  background: #d9ecff;
  border-radius: 50%;
}
.fu-drop strong {
  font-size: 15px;
}
.fu-drop p {
  max-width: 520px;
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
  color: #606266;
}
.fu-drop__hint {
  font-size: 12px;
  color: #909399;
}
.fu-list {
  margin: 16px 0 0;
  padding: 0;
  list-style: none;
}
.fu-item {
  padding: 10px 12px;
  border: 1px solid #ebeef5;
  border-radius: 8px;
}
.fu-item + .fu-item {
  margin-top: 8px;
}
.fu-item__row {
  display: flex;
  gap: 10px;
  align-items: center;
  font-size: 13px;
}
.fu-item__name {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.fu-item__size {
  flex: none;
  margin-left: auto;
  color: #909399;
}
.fu-item__state {
  flex: none;
  color: #909399;
}
.fu-item.is-done .fu-item__state {
  color: #67c23a;
}
.fu-item.is-error .fu-item__state {
  color: #f56c6c;
}
.fu-item__msg {
  margin: 6px 0 0;
  font-size: 12px;
  word-break: break-all;
  color: #606266;
}
.fu-item.is-error .fu-item__msg {
  color: #f56c6c;
}
</style>
