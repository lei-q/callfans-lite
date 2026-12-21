<script setup lang="ts">
import { ref } from 'vue';

import { View } from '#/components/AppIcon/element-plus';
import { $t } from '@vben/locales';

import { formatProcessUrl } from '#/utils/asset-url';

const visible = ref(false);
const mediaList = ref<Array<{ type: 'image' | 'video'; url: string }>>([]);
const previewVisible = ref(false);
const previewUrl = ref('');
const previewType = ref<'image' | 'video'>('image');

const videoTypes = ['mp4', 'mov', 'avi', 'wmv', 'flv', 'webm', 'mkv'];

function getMediaType(extension: string) {
  return videoTypes.includes(extension) ? 'video' : 'image';
}

function open(record: Record<string, any> = {}) {
  const taskRef = record.taskRef || '';
  mediaList.value = String(taskRef)
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean)
    .map((url) => {
      const extension = url.split('.').pop()?.toLowerCase() || '';
      return {
        type: getMediaType(extension),
        url,
      };
    });
  visible.value = true;
}

function onClose() {
  visible.value = false;
  mediaList.value = [];
}

function handlePreview(item: { type: 'image' | 'video'; url: string }) {
  previewUrl.value = formatProcessUrl(item.url);
  previewType.value = item.type;
  previewVisible.value = true;
}

function handleCancelPreview() {
  previewVisible.value = false;
}

defineExpose({ open });
</script>

<template>
  <el-drawer
    v-model="visible"
    :title="$t('textLibrary.previewLinkedInfo')"
    size="80%"
    destroy-on-close
    class="text-library-view-file-drawer"
    @close="onClose"
  >
    <div class="content">
      <ul class="img_list media_list">
        <li v-for="item in mediaList" :key="item.url" class="media_item">
          <div class="media-container">
            <img
              v-if="item.type === 'image'"
              :src="formatProcessUrl(item.url)"
              :alt="item.url"
              class="lazy-media"
            />
            <video
              v-else
              :src="formatProcessUrl(item.url)"
              controls
              class="video-preview"
            />
          </div>
          <div class="icon_box" @click.stop="handlePreview(item)">
            <el-icon class="icon"><View /></el-icon>
          </div>
        </li>
      </ul>
    </div>

    <div class="footer_box">
      <el-button @click="onClose">{{ $t('common.close') }}</el-button>
    </div>
  </el-drawer>

  <el-dialog
    v-model="previewVisible"
    class="imgModal"
    width="80%"
    destroy-on-close
    :show-close="true"
    align-center
    @close="handleCancelPreview"
  >
    <img
      v-if="previewType === 'image'"
      :src="previewUrl"
      :alt="$t('textLibrary.previewImage')"
      class="full-media"
    />
    <video v-else controls autoplay :src="previewUrl" class="full-media" />
  </el-dialog>
</template>

<style scoped lang="less">
.text-library-view-file-drawer {
  :deep(.el-drawer__body) {
    display: flex;
    flex-direction: column;
    padding: 0 !important;
    overflow: hidden;
  }
}

.content {
  flex: 1 1 0;
  overflow-y: auto;
  height: 100%;
  padding: 20px;
  box-sizing: border-box;
}

.footer_box {
  height: 53px;
  flex-shrink: 0;
  border-top: 1px solid #e9e9e9;
  background: var(--el-bg-color);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 16px;
}

.img_list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  gap: 16px;
  padding: 0;
  list-style: none;
  margin: 0;
}

.media_item {
  position: relative;
  border: 1px solid #e8e8e8;
  border-radius: 4px;
  overflow: hidden;
  transition: all 0.3s;

  &:hover {
    box-shadow: 0 2px 8px rgb(0 0 0 / 15%);
    transform: translateY(-6px);

    .icon_box {
      display: flex;
    }
  }
}

.media-container {
  width: 100%;
  height: 150px;
  position: relative;
  background: var(--el-fill-color-light);

  img,
  video {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
    background: transparent;
  }
}

.icon_box {
  position: absolute;
  inset: 0;
  display: none;
  align-items: center;
  justify-content: center;
  background: rgb(0 0 0 / 50%);
  cursor: pointer;

  .icon {
    color: #fff;
    font-size: 28px;
  }
}

.full-media {
  max-width: 100%;
  max-height: 80vh;
  display: block;
  margin: 0 auto;
  object-fit: contain;
}
</style>

<style lang="less">
/* 与旧项目 .imgModal 大图预览一致 */
.imgModal.el-dialog {
  background: transparent;
  box-shadow: none;
}

.imgModal .el-dialog__header {
  padding: 0;
  margin: 0;
}

.imgModal .el-dialog__body {
  padding: 0;
  display: flex;
  align-items: center;
  justify-content: center;
}

.imgModal .el-dialog__headerbtn {
  top: 0;
  right: 0;
  width: 40px;
  height: 40px;
  background: #f0f2f5;
  border-radius: 50%;
}

/* drawer 可能挂载到 body，暗色需全局选择器 */
html.dark .text-library-view-file-drawer,
body.dark .text-library-view-file-drawer,
.dark .text-library-view-file-drawer {
  .media-container {
    background: #141414;
  }

  .media_item {
    border-color: #434343;
  }

  .footer_box {
    border-top-color: #434343;
  }
}
</style>
