<script lang="ts" setup>
import { Loading } from '#/components/AppIcon/element-plus';
import { computed, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import {
  deviceUploadApi,
  mccAppDelApi,
  mccAppInstallApi,
  mccAppSetOftenApi,
} from '#/api';
import { formatProcessUrl } from '#/utils/asset-url';

type UploadRow = {
  appIcon?: string;
  appName: string;
  appVersion?: string;
  deleteStatus?: string;
  filePathId?: string;
  installMsg?: string;
  installStatus?: string;
  packageName?: string;
  size?: number;
  timestamp: number;
  uploadProgress?: number | null;
  uploadStatus?: string;
};

const props = defineProps<{
  commonAppIds: Array<number | string>;
  deviceIds: Array<number | string>;
  filter: { appName?: string; deviceId?: number | string; ip?: string };
  refreshTick?: number;
}>();

const emit = defineEmits<{
  (e: 'bump-installed'): void;
  (e: 'app-list-changed'): void;
  (e: 'install-success'): void;
}>();

const uploadInputRef = ref<HTMLInputElement | null>(null);

const upload = ref({
  checked: [] as string[],
  list: [] as UploadRow[],
  loading: false,
});

const deviceTargets = computed(() => {
  if (
    props.filter.deviceId !== '' &&
    props.filter.deviceId !== undefined &&
    props.filter.deviceId !== null
  ) {
    return [props.filter.deviceId];
  }
  return props.deviceIds;
});

function chooseApp(filePathId?: string) {
  if (!filePathId) return;
  const idx = upload.value.checked.indexOf(filePathId);
  if (idx === -1) upload.value.checked.push(filePathId);
  else upload.value.checked.splice(idx, 1);
}

function formatSize(bytes?: number) {
  if (typeof bytes !== 'number' || Number.isNaN(bytes)) return '';
  const sizes = ['Bytes', 'KB', 'MB', 'GB'];
  let i = 0;
  let b = bytes;
  for (; i < sizes.length && b >= 1024; i++) b /= 1024;
  return `${Math.round(b * 100) / 100} ${sizes[i]}`;
}

async function compressBase64(
  base64String: string,
  ratio = 0.5,
): Promise<string> {
  const img = new Image();
  const promise = new Promise<void>((resolve) => {
    img.onload = () => resolve();
    img.src = base64String;
  });
  await promise;
  const canvas = document.createElement('canvas');
  const ctx = canvas.getContext('2d');
  if (!ctx) return base64String;
  canvas.width = img.width * ratio;
  canvas.height = img.height * ratio;
  ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
  return canvas.toDataURL('image/jpeg', ratio);
}

function mccOk(res: any) {
  const c = res?.code;
  if (c === undefined || c === null) return true;
  const n = Number(c);
  return n === 200;
}

async function installApp(filePathId: string) {
  const payload = {
    deviceIds: [...deviceTargets.value],
    filePathId,
  };
  const res: any = await mccAppInstallApi(payload);
  if (!mccOk(res)) {
    throw new Error(typeof res?.msg === 'string' ? res.msg : 'install failed');
  }
}

async function uploadFile(
  timestamp: number,
  file: File,
  appInfo: Record<string, unknown>,
) {
  const idxOf = () =>
    upload.value.list.findIndex((ele) => ele.timestamp === timestamp);
  const formData = new FormData();
  formData.append('file', file);
  Object.keys(appInfo).forEach((key) => {
    const val = appInfo[key];
    if (val !== undefined && val !== null) formData.append(key, String(val));
  });

  const row = upload.value.list[idxOf()];
  if (row) row.uploadProgress = 0;

  try {
    const res: any = await deviceUploadApi(formData, {
      onUploadProgress: (evt) => {
        const total = evt.total || 0;
        if (total <= 0) return;
        const p = Math.floor((evt.loaded / total) * 100);
        const r = upload.value.list[idxOf()];
        if (r) r.uploadProgress = p === 100 ? null : p;
      },
    });

    const raw = res && typeof res === 'object' ? res : {};
    const payload =
      raw.data !== undefined &&
      raw.data !== null &&
      typeof raw.data === 'object'
        ? raw.data
        : raw;
    const filePathId = payload.filePathId as string | undefined;
    const appIcon = payload.appIcon as string | undefined;

    const cur = upload.value.list[idxOf()];
    if (!cur || !filePathId) {
      throw new Error('upload response invalid');
    }
    if (appIcon) cur.appIcon = appIcon;
    cur.filePathId = filePathId;
    cur.uploadStatus = 'success';
    cur.uploadProgress = null;
    cur.installStatus = 'pending';

    await new Promise((r) => setTimeout(r, 800));
    try {
      await installApp(filePathId);
      cur.installStatus = 'success';
      emit('bump-installed');
      emit('install-success');
    } catch (e: any) {
      cur.installStatus = 'error';
      cur.installMsg = e?.message || '';
    }
  } catch {
    const cur = upload.value.list[idxOf()];
    if (cur) cur.uploadStatus = 'error';
  }
}

async function changeFile(e: Event) {
  const input = e.target as HTMLInputElement;
  const files = input.files;
  if (!files?.length) return;

  try {
    const ApkParser = (await import('app-info-parser/src/apk')).default;
    for (let i = 0; i < files.length; i++) {
      const file = files[i]!;
      const suffix = file.name.split('.').pop()?.toLowerCase() || '';

      if (!['apk', 'xapk'].includes(suffix)) {
        ElMessage.error($t('upload.pleaseUploadApk'));
        continue;
      }

      const fallbackUpload = () => {
        const baseName = file.name.replace(/\.[^/.]+$/, '');
        const app = {
          appIcon: '',
          appName: String(baseName).replace(/[\x00-\x1F\x7F]/g, ''),
          appVersion: '',
          packageName: '',
          size: file.size,
        };
        const row: UploadRow = {
          ...app,
          filePathId: '',
          timestamp: Date.now() + i,
          uploadProgress: null,
          uploadStatus: 'pending',
          installStatus: '',
          deleteStatus: '',
        };
        upload.value.list.push(row);
        void uploadFile(row.timestamp, file, app);
      };

      if (!file.type) {
        fallbackUpload();
        continue;
      }

      try {
        const parser = new ApkParser(file);
        const res: any = await parser.parse();
        const label =
          res.application?.label?.[0] || file.name.replace(/\.[^/.]+$/, '');
        const iconRaw = res.icon || '';
        const appIcon =
          typeof iconRaw === 'string' && iconRaw.length > 5000
            ? await compressBase64(iconRaw, 0.5)
            : iconRaw;

        const app = {
          appIcon,
          appName: String(label).replace(/[\x00-\x1F\x7F]/g, ''),
          appVersion: res.versionName,
          packageName: res.package,
          size: file.size,
        };

        const row: UploadRow = {
          ...app,
          filePathId: '',
          timestamp: Date.now() + i,
          uploadProgress: null,
          uploadStatus: 'pending',
          installStatus: '',
          deleteStatus: '',
        };
        upload.value.list.push(row);
        void uploadFile(row.timestamp, file, app);
      } catch {
        if (suffix === 'xapk') {
          fallbackUpload();
        } else {
          ElMessage.error($t('upload.cannotReadFile', { suffix }));
        }
      }
    }
  } catch {
    ElMessage.error($t('upload.pleaseUploadApk'));
  } finally {
    input.value = '';
  }
}

async function deleteApp(filePathIds: string[]) {
  if (filePathIds.length > 1) upload.value.loading = true;
  upload.value.list.forEach((ele) => {
    if (filePathIds.includes(ele.filePathId || ''))
      ele.deleteStatus = 'pending';
  });
  try {
    const res: any = await mccAppDelApi({
      appFileType: 'direct',
      filePathIds,
    });
    if (mccOk(res)) {
      upload.value.list = upload.value.list.filter(
        (ele) => !filePathIds.includes(ele.filePathId || ''),
      );
      upload.value.checked = upload.value.checked.filter(
        (id) => !filePathIds.includes(id),
      );
    }
  } finally {
    upload.value.loading = false;
  }
}

async function setOften() {
  const nextIds = upload.value.checked.filter(
    (id) => !props.commonAppIds.includes(id),
  );
  upload.value.checked = nextIds;
  if (!nextIds.length) return;
  upload.value.loading = true;
  try {
    const res: any = await mccAppSetOftenApi({ filePathIds: nextIds });
    if (mccOk(res)) {
      upload.value.checked = [];
      emit('bump-installed');
    }
  } finally {
    upload.value.loading = false;
  }
}
</script>

<template>
  <div class="module-upload">
    <div class="title">{{ $t('upload.uploadApp') }}</div>

    <div class="add">
      <el-button type="default">{{ $t('upload.selectPackage') }}</el-button>
      <div class="tip">{{ $t('upload.uploadTip') }}</div>
      <input
        ref="uploadInputRef"
        accept=".apk,.xapk"
        class="file-input"
        multiple
        type="file"
        @change="changeFile"
        @click="uploadInputRef && (uploadInputRef.value = '')"
      />
    </div>

    <div class="app-list">
      <div
        v-for="(item, index) in upload.list"
        :key="index"
        class="item column"
        :class="{
          active: item.filePathId && upload.checked.includes(item.filePathId),
        }"
        @click="chooseApp(item.filePathId)"
      >
        <div class="row">
          <img :src="formatProcessUrl(item.appIcon)" alt="" class="logo" />
          <div class="center">
            <div class="name">{{ item.appName }}</div>
            <div v-if="item.appVersion" class="desc">
              {{ $t('upload.version') }}:{{ item.appVersion }}-{{
                formatSize(item.size)
              }}
            </div>
          </div>
          <div class="right">
            <div
              v-if="
                item.filePathId &&
                item.deleteStatus !== 'pending' &&
                item.installStatus !== 'pending'
              "
              class="delete"
              @click.stop="deleteApp([item.filePathId])"
            >
              {{ $t('upload.delete') }}
            </div>
            <div
              v-else-if="
                item.uploadStatus === 'pending' && item.uploadProgress != null
              "
              class="prog"
            >
              <el-progress
                :percentage="item.uploadProgress"
                type="dashboard"
                :width="42"
              />
            </div>
            <div
              v-else-if="
                item.uploadStatus === 'pending' ||
                item.installStatus === 'pending' ||
                item.deleteStatus === 'pending'
              "
              class="loading"
            >
              <el-icon class="spin" :size="28"><Loading /></el-icon>
            </div>
          </div>
        </div>

        <div
          v-if="item.uploadStatus && item.uploadStatus !== 'success'"
          class="message"
        >
          <div v-if="item.uploadStatus === 'error'" class="error">
            {{ $t('upload.uploadFailed') }}
          </div>
          <div v-if="item.uploadStatus === 'pending'" class="pending">
            {{ $t('upload.uploading') }}
          </div>
        </div>

        <div v-if="item.uploadStatus === 'success'" class="message">
          <div v-if="item.installStatus === 'pending'" class="pending">
            {{ $t('upload.installing') }}
          </div>
          <el-tooltip
            v-if="item.installStatus === 'error'"
            placement="right"
            :content="item.installMsg"
          >
            <div class="error">{{ $t('upload.installFailed') }}</div>
          </el-tooltip>
          <div v-if="item.installStatus === 'success'" class="finished">
            {{ $t('upload.installSuccess') }}
          </div>
        </div>
      </div>

      <div v-if="upload.loading" class="mask-loading">
        <el-icon class="spin large"><Loading /></el-icon>
      </div>
    </div>

    <div v-if="upload.list.length" class="btn-group">
      <el-button
        type="primary"
        :disabled="upload.checked.length === 0 || upload.loading"
        @click="setOften"
      >
        {{ $t('upload.setAsCommon') }}
      </el-button>
    </div>
  </div>
</template>

<style scoped>
.module-upload {
  box-sizing: border-box;
  width: 100%;
  padding: 12px;
  margin-bottom: 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}

.title {
  margin-bottom: 8px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.add {
  position: relative;
  box-sizing: border-box;
  display: flex;
  align-items: center;
  min-height: 72px;
  padding: 16px;
  margin-bottom: 10px;
  background: var(--el-fill-color-light);
  border: 1px dashed var(--el-border-color);
  border-radius: 8px;
}

.file-input {
  position: absolute;
  inset: 0;
  cursor: pointer;
  opacity: 0;
}

.tip {
  margin-left: 16px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.app-list {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.item {
  padding: 10px;
  cursor: pointer;
  border: 1px solid var(--el-border-color-extra-light);
  border-radius: 8px;
}

.item.active {
  border-color: var(--el-color-primary);
}

.row {
  display: flex;
  gap: 10px;
  align-items: center;
}

.logo {
  flex-shrink: 0;
  width: 40px;
  height: 40px;
  object-fit: cover;
  border-radius: 8px;
}

.center {
  flex: 1;
  min-width: 0;
}

.name {
  font-weight: 600;
}

.desc {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.right {
  flex-shrink: 0;
}

.delete {
  font-size: 12px;
  color: var(--el-color-danger);
}

.loading {
  display: flex;
  align-items: center;
  justify-content: center;
}

.spin {
  animation: spin 1s linear infinite;
}

.spin.large {
  font-size: 36px;
}

@keyframes spin {
  from {
    transform: rotate(0);
  }

  to {
    transform: rotate(360deg);
  }
}

.message {
  margin-top: 8px;
  font-size: 12px;
}

.error {
  color: var(--el-color-danger);
}

.pending {
  color: var(--el-color-primary);
}

.finished {
  color: var(--el-color-success);
}

.btn-group {
  margin-top: 10px;
}

.mask-loading {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  pointer-events: none;
  background: rgb(255 255 255 / 35%);
}

.prog {
  width: 48px;
}
</style>
