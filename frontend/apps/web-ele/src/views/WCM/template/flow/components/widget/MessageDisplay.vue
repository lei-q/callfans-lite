<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { useWcmTemplateStore } from '#/store/modules/wcmTemplate';
import { formatProcessUrl } from '#/utils/asset-url';
import {
  buildGlobalTranslationCache,
  buildTranslationFromComponent,
  getFieldTranslation,
} from '#/utils/fieldTranslation';

const props = withDefaults(
  defineProps<{
    isPreview?: boolean;
    nodeData?: Record<string, any>;
  }>(),
  {
    isPreview: false,
    nodeData: () => ({}),
  },
);

const wcmTemplateStore = useWcmTemplateStore();

const modalVisible = ref(false);
const modalTitle = ref('');
const modalWidth = ref(800);

const componentTranslationMap = computed(() =>
  buildTranslationFromComponent(props.nodeData || {}),
);

const componentExecutionStatus = computed(() => {
  if (!props.nodeData?.execNowDetail || !props.nodeData?.componentId) {
    return null;
  }
  return props.nodeData.execNowDetail.find(
    (item: Record<string, any>) => item.id === props.nodeData.componentId,
  );
});

const showMessage = computed(() => {
  if (!componentExecutionStatus.value) return false;
  const status = componentExecutionStatus.value.componentResultFlag;
  return status === 'SUCCESS' || status === 'FAIL' || status === 'IN_QUEUE';
});

const messageClass = computed(() => {
  if (!componentExecutionStatus.value) return '';
  switch (componentExecutionStatus.value.componentResultFlag) {
    case 'SUCCESS':
      return 'success-message-display';
    case 'FAIL':
      return 'error-message-display';
    case 'IN_EXECUTION':
      return 'executing-message-display';
    case 'BE_EXECUTED':
      return 'pending-message-display';
    case 'IN_QUEUE':
      return 'queue-message-display';
    default:
      return '';
  }
});

const isImageFile = computed(
  () => componentExecutionStatus.value?.fileType?.toLowerCase() === 'image',
);
const isVideoFile = computed(
  () => componentExecutionStatus.value?.fileType?.toLowerCase() === 'video',
);
const isAudioFile = computed(
  () => componentExecutionStatus.value?.fileType?.toLowerCase() === 'audio',
);
const isTextFile = computed(
  () => componentExecutionStatus.value?.fileType?.toLowerCase() === 'text',
);
const isFile = computed(
  () => componentExecutionStatus.value?.fileType?.toLowerCase() === 'file',
);

const firstComponentResult = computed(() => {
  if (!componentExecutionStatus.value?.componentResult) return '';
  const result = componentExecutionStatus.value.componentResult;

  if (isTextFile.value) {
    if (result.coverText?.length > 0) return result.coverText[0];
    const textFields = ['title', 'mainText', 'topic', 'keyWords'];
    for (const field of textFields) {
      if (result[field]?.length > 0) return result[field][0];
    }
    return '';
  }

  if (isImageFile.value || isVideoFile.value || isAudioFile.value || isFile.value) {
    const fileTypeFields: Record<string, string> = {
      image: 'IMAGE',
      video: 'VIDEO',
      audio: 'AUDIO',
      file: 'DOCUMENT',
    };
    const fileType = componentExecutionStatus.value.fileType?.toLowerCase();
    const fieldName = fileTypeFields[fileType || ''];
    if (fieldName && result[fieldName]?.length > 0) {
      return result[fieldName][0];
    }
    if (Array.isArray(result)) return result[0] || '';
  }

  if (Array.isArray(componentExecutionStatus.value.componentResult)) {
    return componentExecutionStatus.value.componentResult[0] || '';
  }
  return componentExecutionStatus.value.componentResult;
});

const allComponentResults = computed(() => {
  if (!componentExecutionStatus.value?.componentResult) return [];
  const result = componentExecutionStatus.value.componentResult;

  if (isTextFile.value) {
    return [formatTextResult(result)];
  }

  if (isImageFile.value || isVideoFile.value || isAudioFile.value || isFile.value) {
    const fileTypeFields: Record<string, string> = {
      image: 'IMAGE',
      video: 'VIDEO',
      audio: 'AUDIO',
      file: 'FILE',
    };
    const fileType = componentExecutionStatus.value.fileType?.toLowerCase();
    const fieldName = fileTypeFields[fileType || ''];
    if (fieldName && result[fieldName]) return result[fieldName];
    if (Array.isArray(result)) return result;
  }

  if (Array.isArray(componentExecutionStatus.value.componentResult)) {
    return componentExecutionStatus.value.componentResult;
  }
  return [componentExecutionStatus.value.componentResult];
});

const shouldShowMediaContent = computed(() => {
  if (!componentExecutionStatus.value) return false;
  // 失败时仅显示错误文本，避免出现无效媒体黑块
  if (componentExecutionStatus.value.componentResultFlag === 'FAIL') return false;
  return allComponentResults.value.length > 0;
});

/** 与旧项目一致：只读 store 缓存，不在每个节点 mounted 时重复请求 list */
function syncTranslationCache() {
  const list = wcmTemplateStore.systemComponents;
  if (list?.length) {
    buildGlobalTranslationCache(list);
  }
}

onMounted(() => {
  syncTranslationCache();
});

watch(
  () => wcmTemplateStore.systemComponents,
  () => {
    syncTranslationCache();
  },
  { deep: true },
);

function formatTextResult(componentResult: Record<string, any>) {
  if (!componentResult || typeof componentResult !== 'object') return '';
  let output = '';
  const textFields = [
    'coverText',
    'topic',
    'mainText',
    'title',
    'keyWords',
    'hashTags',
  ];
  textFields.forEach((field) => {
    if (componentResult[field]?.length) {
      output += `${getFieldLabel(field)}：\n`;
      componentResult[field].forEach((item: string, index: number) => {
        output += `  ${index + 1}. ${item}\n`;
      });
      output += '\n';
    }
  });
  Object.keys(componentResult).forEach((key) => {
    if (!textFields.includes(key) && componentResult[key]?.length) {
      output += `${key}：\n`;
      componentResult[key].forEach((item: string, index: number) => {
        output += `  ${index + 1}. ${item}\n`;
      });
      output += '\n';
    }
  });
  return output.trim();
}

function getFieldLabel(field: string) {
  return getFieldTranslation(field, componentTranslationMap.value);
}

function getTextFieldsData() {
  if (!componentExecutionStatus.value?.componentResult) return {};
  const result = componentExecutionStatus.value.componentResult;
  const fieldsData: Record<string, string[]> = {};
  Object.keys(result).forEach((key) => {
    if (result[key]?.length) fieldsData[key] = result[key];
  });
  return fieldsData;
}

function showMediaModal() {
  if (allComponentResults.value.length > 0) {
    modalTitle.value = getModalTitle();
    modalWidth.value = getModalWidth();
    modalVisible.value = true;
  }
}

function closeModal() {
  modalVisible.value = false;
}

function getModalTitle() {
  const fileType =
    componentExecutionStatus.value?.fileType || $t('common.file');
  return `${fileType}${$t('common.fileDetails')}`;
}

function getModalWidth() {
  if (isImageFile.value) return 1000;
  if (isVideoFile.value) return 900;
  if (isAudioFile.value) return 700;
  return 800;
}

function getFileName(filePath: string) {
  if (!filePath) return '未知文件';
  return filePath.split('/').pop() || filePath;
}

function previewImage(imageUrl: string) {
  window.open(formatProcessUrl(imageUrl) || imageUrl, '_blank');
}

function viewVideo(videoUrl: string) {
  try {
    window.open(formatProcessUrl(videoUrl) || videoUrl, '_blank');
  } catch {
    ElMessage.error($t('wcm.openVideoFailed'));
  }
}

function handleVideoRightClick(event: MouseEvent) {
  event.preventDefault();
  ElMessage.info($t('wcm.rightClickMenuDeveloping'));
}
</script>

<template>
  <div>
    <div
      v-if="!isPreview && showMessage"
      class="message-display"
      :class="messageClass"
    >
      <div class="header">{{ componentExecutionStatus?.errorMsg }}</div>
      <div v-if="shouldShowMediaContent" class="content">
        <div class="media-content">
          <div class="media-preview">
            <img
              v-if="isImageFile && firstComponentResult"
              :src="formatProcessUrl(firstComponentResult)"
              class="media-thumbnail"
            />
            <video
              v-else-if="isVideoFile && firstComponentResult"
              :src="formatProcessUrl(firstComponentResult)"
              class="media-thumbnail"
              controls
              preload="metadata"
              crossorigin="anonymous"
              @contextmenu="handleVideoRightClick"
            />
            <audio
              v-else-if="isAudioFile && firstComponentResult"
              :src="formatProcessUrl(firstComponentResult)"
              class="media-thumbnail"
              controls
            />
            <el-tooltip
              v-else-if="isTextFile"
              :content="firstComponentResult"
              placement="bottom"
              :show-after="300"
              popper-class="wcm-message-text-tooltip"
            >
              <div class="media-thumbnail text-thumbnail">
                {{ firstComponentResult }}
              </div>
            </el-tooltip>
            <div v-else-if="isFile" class="media-thumbnail">
              {{ firstComponentResult }}
            </div>
          </div>
          <button
            v-if="allComponentResults.length > 0"
            class="more-btn"
            @click="showMediaModal"
          >
            {{ $t('common.more') }}
          </button>
        </div>
      </div>
    </div>

    <el-dialog
      v-model="modalVisible"
      :title="modalTitle"
      :width="`${modalWidth}px`"
      @close="closeModal"
    >
      <div class="modal-content">
        <div v-if="isImageFile" class="image-modal">
          <div
            v-for="(imageUrl, index) in allComponentResults"
            :key="index"
            class="image-item"
          >
            <img
              :src="formatProcessUrl(imageUrl)"
              class="modal-image"
              @click="previewImage(imageUrl)"
            />
          </div>
        </div>

        <div v-else-if="isVideoFile" class="video-modal">
          <div
            v-for="(videoUrl, index) in allComponentResults"
            :key="index"
            class="video-item"
          >
            <video
              :src="formatProcessUrl(videoUrl)"
              class="modal-video"
              controls
              preload="metadata"
              crossorigin="anonymous"
              @contextmenu="handleVideoRightClick"
            />
            <div class="video-actions">
              <button class="view-btn" @click="viewVideo(videoUrl)">
                👁️ {{ $t('common.view') }}
              </button>
            </div>
          </div>
        </div>

        <div v-else-if="isAudioFile" class="audio-modal">
          <div
            v-for="(audioUrl, index) in allComponentResults"
            :key="index"
            class="audio-item"
          >
            <audio
              :src="formatProcessUrl(audioUrl)"
              class="modal-audio"
              controls
            />
          </div>
        </div>

        <div v-else-if="isTextFile" class="text-modal">
          <div
            v-for="(fieldData, fieldName) in getTextFieldsData()"
            :key="fieldName"
            class="text-item"
          >
            <div class="text-header">
              <span class="file-name">{{ getFieldLabel(String(fieldName)) }}</span>
            </div>
            <div class="text-content-modal">
              <div
                v-for="(item, index) in fieldData"
                :key="index"
                class="text-item-line"
              >
                {{ index + 1 }}.{{ item }}
              </div>
            </div>
          </div>
        </div>

        <div v-else-if="isFile" class="file-modal">
          <div
            v-for="(filePath, index) in allComponentResults"
            :key="index"
            class="file-item"
          >
            <div class="file-icon">📄</div>
            <div class="file-info">
              <span class="file-name">{{ getFileName(filePath) }}</span>
              <span class="file-path">{{ filePath }}</span>
            </div>
          </div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.message-display {
  z-index: 1000;
  width: 240px;
  padding: 8px 12px;
  font-size: 12px;
  font-weight: 500;
  line-height: 1.5;
  word-break: break-all;
  white-space: pre-wrap;
  border-radius: 4px;
  box-shadow: 0 2px 8px rgb(0 0 0 / 10%);
}

.message-display .header {
  margin-bottom: 4px;
  font-size: 12px;
  font-weight: 600;
}

.message-display .content {
  margin-bottom: 4px;
  font-size: 11px;
  font-style: italic;
}

.media-content {
  display: flex;
  gap: 8px;
  align-items: center;
}

.media-preview {
  flex: 1;
}

.media-thumbnail {
  max-width: 200px;
  max-height: 40px;
  object-fit: cover;
  border-radius: 4px;
}

.text-thumbnail {
  display: -webkit-box;
  max-width: 300px;
  max-height: 80px;
  padding: 2px 0;
  overflow: hidden;
  font-size: 12px;
  line-height: 1.4;
  word-break: break-word;
  cursor: pointer;
  background: transparent;
  border: none;
  -webkit-line-clamp: 3;
  line-clamp: 3;
  -webkit-box-orient: vertical;
}

.more-btn {
  padding: 4px 8px;
  font-size: 10px;
  color: white;
  cursor: pointer;
  background: #1890ff;
  border: none;
  border-radius: 4px;
  transition: background 0.2s;
}

.more-btn:hover {
  background: #40a9ff;
}

.success-message-display {
  color: #52c41a;
  background-color: #f6ffed;
  border: 1px solid #b7eb8f;
}

.error-message-display {
  color: #ff4d4f;
  background-color: #fff2f0;
  border: 1px solid #ffccc7;
}

.executing-message-display {
  color: #1890ff;
  background-color: #e6f7ff;
  border: 1px solid #91d5ff;
}

.pending-message-display {
  color: #8c8c8c;
  background-color: #fafafa;
  border: 1px solid #d9d9d9;
}

.queue-message-display {
  color: #fa8c16;
  background-color: #fff7e6;
  border: 1px solid #ffd591;
}

.modal-content {
  max-height: 600px;
  overflow-y: auto;
}

.image-modal .image-item,
.video-modal .video-item,
.audio-modal .audio-item,
.text-modal .text-item {
  padding: 16px;
  margin-bottom: 20px;
  background: #fafafa;
  border: 1px solid #e8e8e8;
  border-radius: 8px;
}

.modal-image {
  max-width: 100%;
  max-height: 400px;
  cursor: pointer;
  border-radius: 6px;
  transition: transform 0.2s;
}

.modal-image:hover {
  transform: scale(1.02);
}

.modal-video {
  max-width: 100%;
  max-height: 400px;
  border-radius: 6px;
}

.video-actions {
  margin-top: 12px;
  text-align: center;
}

.view-btn {
  padding: 8px 16px;
  font-size: 12px;
  color: white;
  cursor: pointer;
  background-color: #52c41a;
  border: none;
  border-radius: 4px;
  transition: background-color 0.3s;
}

.view-btn:hover {
  background-color: #73d13d;
}

.modal-audio {
  width: 100%;
  margin-bottom: 12px;
}

.text-header .file-name {
  font-weight: 600;
  color: #262626;
}

.text-content-modal {
  max-height: 300px;
  padding: 12px;
  overflow-y: auto;
  background: white;
  border: 1px solid #d9d9d9;
  border-radius: 4px;
}

.text-item-line {
  margin-bottom: 8px;
  font-size: 13px;
  line-height: 1.6;
  color: #333;
  word-break: break-word;
}

.text-item-line:last-child {
  margin-bottom: 0;
}

.file-modal .file-item {
  display: flex;
  align-items: center;
  padding: 12px;
  margin-bottom: 16px;
  background: #fafafa;
  border: 1px solid #e8e8e8;
  border-radius: 6px;
}

.file-icon {
  margin-right: 12px;
  font-size: 24px;
  color: #8c8c8c;
}

.file-info .file-name {
  display: block;
  margin-bottom: 4px;
  font-weight: 600;
  color: #262626;
}

.file-info .file-path {
  display: block;
  font-size: 12px;
  color: #8c8c8c;
  word-break: break-all;
}
</style>
