<script setup lang="ts">
import type { UploadInstance, UploadRequestOptions } from 'element-plus';

import {
  Delete,
  Document,
  Loading,
  Plus,
  Rank,
  Upload,
  UploadFilled,
  VideoPlay,
  View,
} from '#/components/AppIcon/element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import { computed, ref, watch } from 'vue';
import draggable from 'vuedraggable';

import { $t } from '@vben/locales';

import { socialClient } from '#/api/request';
import AIGCFile from '#/components/AIGC/file/index.vue';
import AppIcon from '#/components/AppIcon/index.vue';
import { formatProcessUrl } from '#/utils/asset-url';
import { openViewFilePage } from '#/utils/view-file';

const props = withDefaults(
  defineProps<{
    aigc?: boolean;
    disabled?: boolean;
    /** 是否开启拖拽上传（默认关闭，仅点击选择） */
    drag?: boolean;
    fileFormat?: string;
    fileSize?: number | string;
    fileType?: string;
    httpMethods?: string;
    httpUrl?: string;
    maxLength?: number | string;
    modelValue?: any;
    multiple?: boolean;
  }>(),
  {
    aigc: false,
    disabled: false,
    drag: false,
    fileFormat: '.jpg,.jpeg,.png,.bmp',
    fileSize: 10,
    fileType: 'uploadImg',
    httpMethods: 'POST',
    httpUrl: '/oss/upload',
    maxLength: 1,
    modelValue: () => [],
    multiple: false,
  },
);

const emit = defineEmits<{
  (e: 'update:modelValue', v: any): void;
  (e: 'validateField'): void;
  (e: 'clearValidate'): void;
}>();

const aigcFileRef = ref<InstanceType<typeof AIGCFile>>();
const uploadRef = ref<UploadInstance>();
const loading = ref(false);
const previewVisible = ref(false);
const previewUrl = ref('');
const isVideoPreview = ref(false);
const isImagePreview = ref(false);

const fileList = ref<any[]>([]);
/** 已占用但未写入 fileList 的上传槽位，避免并发上传竞态 */
const reservedUploadSlots = ref(0);
const exceedWarnShown = ref(false);

function syncOut() {
  emit('update:modelValue', fileList.value);
  emit('validateField');
}

watch(
  () => props.modelValue,
  (val) => {
    fileList.value = normalizeFileList(val);
  },
  { immediate: true, deep: true },
);

const isUploadFile = computed(() => props.fileType === 'uploadFile');

function getMaxLength() {
  return Number(props.maxLength) || 1;
}

/** fileSize 单位为 KB；超过 1024KB 时按 MB 展示 */
function formatFileSize(size?: number | string) {
  const kb = Number(size) || 0;
  if (kb < 1024) return `${kb}KB`;
  const mb = kb / 1024;
  return `${Number(mb.toFixed(mb % 1 === 0 ? 0 : 1))}MB`;
}

/** 拖拽区副标题：格式一行、体积一行 */
const dragFormatText = computed(
  () => $t('common.dragUploadFormat', { format: props.fileFormat }) as string,
);
const dragSizeText = computed(
  () =>
    $t('common.dragUploadSize', {
      size: formatFileSize(props.fileSize),
    }) as string,
);

/** 本次仍可选择的上传数量（与老项目一致：整批超限则全部拒绝） */
const remainingUploadLimit = computed(() =>
  Math.max(0, getMaxLength() - fileList.value.length),
);

function resetUploadInnerList() {
  uploadRef.value?.clearFiles?.();
}

const VIDEO_EXTS = ['mp4', 'mov', 'avi', 'wmv', 'flv', 'webm', 'mkv', 'm4v'];
const IMAGE_EXTS = ['jpg', 'jpeg', 'png', 'bmp', 'gif', 'webp'];

function normalizeFileItem(item: any) {
  if (!item) return null;
  if (typeof item === 'string') {
    const fileUrl = item.trim();
    return fileUrl ? { fileUrl, fileName: '', url: fileUrl, name: '' } : null;
  }
  const fileUrl = item.fileUrl;
  if (!fileUrl) return null;
  const fileName = item.fileName;
  return { fileUrl, fileName, url: fileUrl, name: fileName };
}

function normalizeFileList(val: any) {
  if (!val) return [];
  if (typeof val === 'string') {
    try {
      val = JSON.parse(val);
    } catch {
      val = val.includes(',') ? val.split(',') : [val];
    }
  }
  return (Array.isArray(val) ? val : [val])
    .map(normalizeFileItem)
    .filter(Boolean);
}

function getFileExt(path = '') {
  const base = path.split('?')[0].split('#')[0];
  return base.split('.').pop()?.toLowerCase() || '';
}

function filePaths(file: any) {
  return [file.fileUrl, file.url, file.name, file.fileName].filter(Boolean);
}

function pickByExt(paths: string[], exts: string[]) {
  return paths.find((p) => exts.includes(getFileExt(p))) || paths[0] || '';
}

function isVideoFile(file: any) {
  const mime = (file.mimeType || file.fileType || '').toLowerCase();
  if (mime.startsWith('video/')) return true;
  return filePaths(file).some((p) => VIDEO_EXTS.includes(getFileExt(p)));
}

function isImageFile(file: any) {
  if (isVideoFile(file)) return false;
  const mime = (file.mimeType || file.fileType || '').toLowerCase();
  if (mime.startsWith('image/')) return true;
  return filePaths(file).some((p) => IMAGE_EXTS.includes(getFileExt(p)));
}

function getVideoSrc(file: any) {
  return pickByExt(filePaths(file), VIDEO_EXTS);
}

function getImageSrc(file: any) {
  return pickByExt(filePaths(file), IMAGE_EXTS);
}

function getFileUrl(file: any) {
  return file.url || file.fileUrl || '';
}

function fileItemKey(file: any, index: number) {
  return getFileUrl(file) || index;
}

async function fetchDataFromApi(requestPath: string, formData: FormData) {
  return socialClient.request(requestPath || '/oss/upload', {
    data: formData,
    headers: {
      'Content-Type': 'multipart/form-data',
    },
    method: (props.httpMethods || 'post').toUpperCase(),
  });
}

function warnUploadExceedLimitOnce() {
  if (exceedWarnShown.value) return;
  exceedWarnShown.value = true;
  ElMessage.warning(
    $t('common.fileUploadExceedsMaxLimit', { max: props.maxLength }) as string,
  );
  window.setTimeout(() => {
    exceedWarnShown.value = false;
  }, 300);
}

function handleUploadExceed() {
  warnUploadExceedLimitOnce();
}

function releaseReservedSlot() {
  reservedUploadSlots.value = Math.max(0, reservedUploadSlots.value - 1);
}

function beforeUpload(file: File) {
  const max = getMaxLength();

  if (fileList.value.length + reservedUploadSlots.value >= max) {
    warnUploadExceedLimitOnce();
    return false;
  }

  const fileType = file.name.split('.').pop()?.toLocaleLowerCase() || '';
  if (
    !props.fileFormat.toLocaleLowerCase().split(',').includes(`.${fileType}`)
  ) {
    ElMessage.warning(
      $t('common.fileFormatError', { format: props.fileFormat }) as string,
    );
    return false;
  }

  if (file.size / 1024 > Number(props.fileSize)) {
    ElMessage.error(
      $t('common.fileSizeExceedError', {
        size: formatFileSize(props.fileSize),
      }) as string,
    );
    return false;
  }

  reservedUploadSlots.value += 1;
  return true;
}

async function customRequest(option: UploadRequestOptions) {
  const file = option.file as File;
  const max = getMaxLength();

  if (fileList.value.length >= max) {
    warnUploadExceedLimitOnce();
    option.onError?.(new Error('exceed max length') as any);
    releaseReservedSlot();
    return;
  }

  try {
    loading.value = true;
    const formData = new FormData();
    formData.append('file', file);
    let requestPath = '';
    if (props.httpUrl && props.httpUrl.length) {
      const query = props.httpUrl.split('?');
      requestPath = query[0] || '';
      if (query[1]) {
        query[1].split('&').forEach((el) => {
          const [key, value] = el.split('=');
          if (key && value) {
            formData.append(key, decodeURIComponent(value));
          } else if (key) {
            formData.append(key, '');
          }
        });
      }
    }
    const res: any = await fetchDataFromApi(requestPath, formData);
    if (fileList.value.length >= max) {
      warnUploadExceedLimitOnce();
      option.onError?.(new Error('exceed max length') as any);
      return;
    }
    const params = {
      ...file,
      status: 'done',
      ...res.data,
      name:
        file.name ||
        res.data.fileName ||
        res.data.fileUrl.split('/').pop().toLocaleLowerCase(),
      url: res.data.fileUrl,
      fileUrl: res.data.fileUrl,
    };
    if (max > 1) {
      fileList.value.push(params);
    } else {
      fileList.value = [params];
    }
    syncOut();
    resetUploadInnerList();
    option.onSuccess?.(res);
  } catch (error) {
    option.onError?.(error as any);
    console.log(error);
  } finally {
    releaseReservedSlot();
    loading.value = false;
  }
}

function removeFn(file: Record<string, any>) {
  const target = getFileUrl(file);
  fileList.value = fileList.value.filter((el) => getFileUrl(el) !== target);
  syncOut();
  resetUploadInnerList();
}

function removeBatchFn() {
  ElMessageBox.confirm(
    $t('common.confirmClearFiles') as string,
    $t('common.tips') as string,
    {
      cancelButtonText: $t('common.no') as string,
      confirmButtonText: $t('common.yes') as string,
      type: 'warning',
    },
  )
    .then(() => {
      fileList.value = [];
      emit('update:modelValue', fileList.value);
      emit('clearValidate');
      resetUploadInnerList();
    })
    .catch(() => {});
}

function previewFile(file: any) {
  const url =
    (isVideoFile(file) ? getVideoSrc(file) : getImageSrc(file)) ||
    getFileUrl(file);
  const ext = getFileExt(url);

  if (props.fileType === 'uploadFile') {
    if (VIDEO_EXTS.includes(ext) || IMAGE_EXTS.includes(ext)) {
      window.open(formatProcessUrl(url));
    } else {
      openViewFilePage(formatProcessUrl(url) || '');
    }
    return;
  }

  previewUrl.value = url;
  isVideoPreview.value = isVideoFile(file);
  isImagePreview.value = isImageFile(file);
  previewVisible.value = true;
}

function handlePreviewClose() {
  previewVisible.value = false;
  previewUrl.value = '';
  isVideoPreview.value = false;
  isImagePreview.value = false;
}

function openAIGC() {
  aigcFileRef.value?.open();
}

function submitAfter(files: Array<Record<string, any>>) {
  try {
    const max = getMaxLength();
    const existingUrls = new Set(
      fileList.value
        .flatMap((item) => [item.url, item.fileUrl])
        .filter(Boolean),
    );
    const candidates = files
      .filter((file) => !existingUrls.has(file.fileUrl))
      .map((file) => ({
        status: 'done',
        name: file.fileName || file.fileUrl.split('/').pop(),
        fileName: file.fileName || file.fileUrl.split('/').pop(),
        url: file.fileUrl,
        fileUrl: file.fileUrl,
        uid: file.fileUrl,
      }));
    const remaining = max - fileList.value.length;
    if (remaining <= 0) {
      warnUploadExceedLimitOnce();
      return;
    }
    const list = candidates.slice(0, remaining);
    if (candidates.length > remaining) {
      warnUploadExceedLimitOnce();
    }
    fileList.value = max > 1 ? [...fileList.value, ...list] : list;
    syncOut();
    resetUploadInnerList();
  } catch (err) {
    console.log(err);
  }
}

function onDragEnd() {
  syncOut();
}

/**
 * 整行都能拖动；但「预览 / 删除」图标按下时不触发拖拽（点它们要能点）。
 * 注意：最右侧的拖拽手柄（.drag-handle）本身也要能拖，所以不能一起过滤掉。
 */
function shouldFilterUploadDrag(_evt: Event, target: HTMLElement) {
  if (!target?.closest) return false;
  if (target.closest('.drag-handle')) return false;
  return !!target.closest('.action-icon');
}
</script>

<template>
  <div class="upload-form-container">
    <div class="upload-content-wrapper">
      <div
        v-if="maxLength && fileList.length < Number(maxLength) && !disabled"
        :class="[
          isUploadFile ? 'upload-control-file' : 'upload-control-media',
          drag ? 'upload-control-drag' : '',
          'upload-item',
        ]"
      >
        <el-upload
          ref="uploadRef"
          :accept="fileFormat"
          :before-upload="beforeUpload"
          :disabled="disabled"
          :drag="drag"
          :http-request="customRequest"
          :limit="remainingUploadLimit"
          :multiple="multiple"
          :on-exceed="handleUploadExceed"
          :show-file-list="false"
          class="upload-trigger"
          list-type="text"
        >
          <template v-if="drag">
            <div class="drag-zone-inner">
              <el-icon v-if="loading" class="drag-zone-icon is-loading">
                <Loading />
              </el-icon>
              <el-icon v-else class="drag-zone-icon"><UploadFilled /></el-icon>
              <p class="drag-zone-title">
                {{
                  isUploadFile
                    ? $t('common.dragUploadTip')
                    : $t('common.dragUploadMediaTip')
                }}
              </p>
              <p class="drag-zone-desc">{{ dragFormatText }}</p>
              <p class="drag-zone-desc">{{ dragSizeText }}</p>
            </div>
          </template>
          <template v-else-if="isUploadFile">
            <el-button type="default">
              <el-icon><Upload /></el-icon>
              {{ $t('common.selectFile') }}
            </el-button>
          </template>
          <template v-else>
            <div class="picture-card-trigger">
              <el-icon v-if="loading" class="is-loading"><Loading /></el-icon>
              <el-icon v-else><Plus /></el-icon>
            </div>
          </template>
        </el-upload>

        <div v-if="aigc || fileList.length" class="upload-extra-actions">
          <el-tooltip v-if="aigc" :content="$t('common.aigc')" placement="top">
            <span class="aigc-trigger" @click.stop="openAIGC">
              <AppIcon name="icon-aigc" class="iconfont icon" />
            </span>
          </el-tooltip>

          <el-tooltip
            v-if="fileList.length"
            :content="$t('common.clearFiles')"
            placement="top"
          >
            <el-icon class="batch-del" @click="removeBatchFn">
              <Delete />
            </el-icon>
          </el-tooltip>
        </div>
      </div>

      <draggable
        v-model="fileList"
        :class="
          isUploadFile ? 'draggable-container-single' : 'draggable-container'
        "
        :filter="isUploadFile ? shouldFilterUploadDrag : undefined"
        :prevent-on-filter="false"
        :disabled="disabled"
        item-key="url"
        @end="onDragEnd"
      >
        <template #item="{ element: file, index }">
          <div
            :key="fileItemKey(file, index)"
            :class="isUploadFile ? 'upload-file-item' : 'file-item'"
          >
            <template v-if="isUploadFile">
              <div class="upload-file-index-num">{{ index + 1 }}</div>
              <div class="file-thumbnail">
                <video
                  v-if="isVideoFile(file)"
                  class="thumb-media"
                  muted
                  preload="metadata"
                >
                  <source
                    :src="formatProcessUrl(getVideoSrc(file))"
                    :type="`video/${getFileExt(getVideoSrc(file))}`"
                  />
                </video>
                <img
                  v-else-if="isImageFile(file)"
                  :src="formatProcessUrl(getImageSrc(file))"
                  alt=""
                  class="thumb-media"
                />
                <el-icon v-else class="file-doc-icon"><Document /></el-icon>
              </div>
              <span class="file-name">{{ file.fileName }}</span>
              <div class="file-actions">
                <el-icon class="action-icon" @click="previewFile(file)">
                  <View />
                </el-icon>
                <el-icon
                  v-if="!disabled"
                  class="action-icon"
                  @click="removeFn(file)"
                >
                  <Delete />
                </el-icon>
                <el-icon v-if="!disabled" class="action-icon drag-handle">
                  <Rank />
                </el-icon>
              </div>
            </template>
            <template v-else>
              <video
                v-if="isVideoFile(file)"
                class="media-card-video"
                muted
                preload="metadata"
                playsinline
              >
                <source
                  :src="formatProcessUrl(getVideoSrc(file))"
                  :type="`video/${getFileExt(getVideoSrc(file))}`"
                />
              </video>
              <img
                v-else-if="isImageFile(file)"
                class="media-card-img"
                :src="formatProcessUrl(getImageSrc(file))"
                alt=""
                draggable="false"
              />
              <span v-if="isVideoFile(file)" class="media-video-badge">
                <el-icon><VideoPlay /></el-icon>
              </span>
              <div class="media-icon-box">
                <el-icon class="media-icon" @click="previewFile(file)">
                  <View />
                </el-icon>
                <el-icon
                  v-if="!disabled"
                  class="media-icon"
                  @click="removeFn(file)"
                >
                  <Delete />
                </el-icon>
              </div>
            </template>
          </div>
        </template>
      </draggable>
    </div>

    <el-dialog
      v-model="previewVisible"
      append-to-body
      class="upload-preview-dialog"
      width="720px"
      @closed="handlePreviewClose"
    >
      <video
        v-if="isVideoPreview"
        :key="previewUrl"
        controls
        style="width: 100%"
      >
        <source
          :src="formatProcessUrl(previewUrl)"
          :type="`video/${getFileExt(previewUrl)}`"
        />
      </video>
      <img
        v-else-if="isImagePreview"
        :alt="$t('common.preview')"
        :src="formatProcessUrl(previewUrl)"
        style="width: 100%"
      />
    </el-dialog>

    <AIGCFile
      v-if="aigc"
      ref="aigcFileRef"
      :file-list-length="fileList.length"
      :file-suffix="fileFormat"
      :max-length="maxLength"
      :media-type="fileType"
      @submit-after="submitAfter"
    />
  </div>
</template>

<style scoped lang="less">
.upload-form-container {
  width: 100%;
}

.upload-content-wrapper {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
  width: 100%;
}

.upload-item {
  display: flex;
  flex-direction: row;
  flex-wrap: nowrap;
  align-items: center;
  gap: 16px;
  width: 100%;
}

.upload-item :deep(.upload-trigger),
.upload-item :deep(.el-upload) {
  display: inline-flex;
  width: auto;
  flex: 0 0 auto;
}

.upload-control-file :deep(.el-button) {
  background: var(--el-fill-color-light);
  border-color: var(--el-border-color);
  color: var(--el-text-color-regular);
}

.upload-control-file :deep(.el-button:hover) {
  background: var(--el-fill-color);
  border-color: var(--el-color-primary-light-5);
  color: var(--el-color-primary);
}

/* 方卡尺寸由 .picture-card-trigger 决定，勿把整行锁成 80px，否则与 AIGC/清空对齐异常 */
.upload-control-media {
  width: auto;
  max-width: 100%;
}

.upload-item.upload-control-media {
  align-items: center;
}

.upload-item.upload-control-media :deep(.el-upload) {
  align-items: center;
  justify-content: center;
  min-height: 80px;
  line-height: 1;
}

.upload-item.upload-control-media:not(.upload-control-drag)
  :deep(.el-tooltip__trigger) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-height: 80px;
  line-height: 1;
}

.upload-item.upload-control-media .aigc-trigger .icon {
  line-height: 1;
  display: block;
}

/* 拖拽上传：铺满整行的虚线投放区 */
.upload-item.upload-control-drag {
  position: relative;
  align-items: stretch;
  width: 100%;
}

.upload-item.upload-control-drag :deep(.upload-trigger),
.upload-item.upload-control-drag :deep(.el-upload) {
  display: block;
  flex: 0 0 100%;
  width: 100%;
  min-height: 0;
}

.upload-item.upload-control-drag :deep(.el-upload-dragger) {
  width: 100%;
  height: auto;
  padding: 20px 16px;
  border: 1px dashed color-mix(in srgb, var(--el-border-color) 70%, transparent);
  border-radius: 8px;
  background: color-mix(in srgb, var(--el-fill-color-light) 55%, transparent);
  transition:
    border-color 0.2s,
    background-color 0.2s;
}

.upload-item.upload-control-drag :deep(.el-upload-dragger:hover),
.upload-item.upload-control-drag :deep(.el-upload-dragger.is-dragover) {
  border-color: var(--el-color-primary);
  background: color-mix(in srgb, var(--el-color-primary) 6%, transparent);
}

.drag-zone-inner {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 88px;
  transition: transform 0.2s;
}

.upload-item.upload-control-drag
  :deep(.el-upload-dragger.is-dragover)
  .drag-zone-inner {
  transform: translateY(-2px);
}

.drag-zone-icon {
  margin-bottom: 2px;
  font-size: 30px;
  color: var(--el-color-primary);
}

.drag-zone-title {
  margin: 0;
  font-size: 14px;
  line-height: 1.4;
  color: var(--el-text-color-regular);
}

.drag-zone-desc {
  margin: 0;
  font-size: 12px;
  line-height: 1.4;
  color: var(--el-text-color-secondary);
  word-break: break-all;
}

.upload-item.upload-control-drag .upload-extra-actions {
  position: absolute;
  top: 8px;
  right: 8px;
  z-index: 3;
  padding: 2px 6px;
  border-radius: 6px;
  background: color-mix(in srgb, var(--el-bg-color) 82%, transparent);
}

.picture-card-trigger {
  width: 80px;
  height: 80px;
  border: 1px dashed color-mix(in srgb, var(--el-border-color) 55%, transparent);
  border-radius: 6px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  background: color-mix(in srgb, var(--el-fill-color-light) 65%, transparent);
  font-size: 22px;
  color: var(--el-text-color-placeholder);
  transition:
    border-color 0.2s,
    color 0.2s,
    background-color 0.2s;
}

.picture-card-trigger:hover {
  border-color: color-mix(in srgb, var(--el-color-primary) 70%, transparent);
  color: var(--el-color-primary);
  background: color-mix(in srgb, var(--el-fill-color) 80%, transparent);
}

.upload-extra-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}

.aigc-trigger {
  color: #4166e1;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
}

.batch-del {
  cursor: pointer;
  font-size: 18px;
  color: var(--el-text-color-secondary);
  flex-shrink: 0;
}

.batch-del:hover {
  color: var(--el-color-danger);
}

.draggable-container {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  width: 100%;
}

.draggable-container-single {
  display: flex;
  flex-direction: column;
  gap: 6px;
  width: 100%;
}

.upload-form-container :deep(.file-item) {
  position: relative;
  width: 80px;
  height: 80px;
  margin: 0;
  padding: 0;
  border: none;
  border-radius: 6px;
  background: transparent;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: move;
  box-sizing: border-box;
  overflow: hidden;
  box-shadow: 0 0 0 1px
    color-mix(in srgb, var(--el-border-color) 35%, transparent);
  transition: box-shadow 0.2s;
}

.upload-form-container :deep(.file-item:hover) {
  box-shadow: 0 0 0 1px
    color-mix(in srgb, var(--el-color-primary) 55%, transparent);
}

.upload-form-container :deep(.file-item:active) {
  opacity: 0.85;
}

.upload-form-container :deep(.file-item .media-card-img),
.upload-form-container :deep(.file-item .media-card-video) {
  max-width: 100%;
  max-height: 100%;
  width: 100%;
  height: 100%;
  object-fit: cover;
  border-radius: 6px;
  cursor: move;
  display: block;
}

.upload-form-container :deep(.media-video-badge) {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 28px;
  pointer-events: none;
  text-shadow: 0 1px 6px rgba(0, 0, 0, 0.45);
  z-index: 1;
}

.upload-form-container :deep(.media-icon-box) {
  position: absolute;
  inset: 0;
  z-index: 2;
  width: 100%;
  height: 100%;
  background-color: rgba(0, 0, 0, 0.5);
  opacity: 0;
  transition: opacity 0.25s;
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 8px;
  cursor: move;
  box-sizing: border-box;
}

.upload-form-container :deep(.file-item:hover .media-icon-box) {
  opacity: 1;
}

.upload-form-container :deep(.media-icon-box .media-icon) {
  width: 16px;
  margin: 0 4px;
  color: rgba(255, 255, 255, 0.9);
  font-size: 16px;
  cursor: pointer;
  transition: color 0.2s;
}

.upload-form-container :deep(.media-icon-box .media-icon:hover) {
  color: #fff;
}

.upload-form-container :deep(.upload-file-item) {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 12px;
  border: none;
  border-radius: 6px;
  width: 100%;
  max-width: 100%;
  line-height: 32px;
  background: color-mix(in srgb, var(--el-fill-color-light) 70%, transparent);
  cursor: move;
  box-shadow: 0 0 0 1px
    color-mix(in srgb, var(--el-border-color) 40%, transparent);
  transition:
    box-shadow 0.2s,
    background-color 0.2s;
}

.upload-form-container :deep(.upload-file-item:hover) {
  background: color-mix(in srgb, var(--el-fill-color) 85%, transparent);
  box-shadow: 0 0 0 1px
    color-mix(in srgb, var(--el-color-primary) 50%, transparent);
}

.upload-form-container :deep(.upload-file-index-num) {
  width: 24px;
  height: 24px;
  min-width: 24px;
  flex-shrink: 0;
  margin-right: 10px;
  background-color: var(--el-color-primary, #409eff);
  color: #fff;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  line-height: 1;
}

.upload-form-container :deep(.file-thumbnail) {
  width: 30px;
  height: 30px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 4px;
  overflow: hidden;
  background-color: color-mix(in srgb, var(--el-fill-color) 80%, transparent);
  box-shadow: 0 0 0 1px
    color-mix(in srgb, var(--el-border-color) 30%, transparent);
}

.upload-form-container :deep(.thumb-media) {
  width: 30px;
  height: 30px;
  object-fit: cover;
  border-radius: 2px;
}

.upload-form-container :deep(.file-doc-icon) {
  font-size: 24px;
  color: var(--el-text-color-secondary);
}

.upload-form-container :deep(.file-name) {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 14px;
  color: var(--el-text-color-regular);
}

.upload-form-container :deep(.file-actions) {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  opacity: 0;
  transition: opacity 0.2s;
}

.upload-form-container :deep(.upload-file-item:hover .file-actions) {
  opacity: 1;
}

.upload-form-container :deep(.action-icon) {
  cursor: pointer;
  font-size: 14px;
  color: var(--el-text-color-secondary);
  transition: color 0.2s;
}

.upload-form-container :deep(.action-icon:hover) {
  color: var(--el-color-primary);
}
</style>
