<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import { Loading, VideoCamera } from '@element-plus/icons-vue';

import { formatProcessUrl, toProxyUrl } from '#/utils/asset-url';
import { mediaManager } from '#/utils/mediaResourceManager';

const props = defineProps<{
  videoUrl: string;
}>();

const rootRef = ref<HTMLElement>();
const shouldLoad = ref(false);
const loading = ref(false);
const failed = ref(false);
const videoSrc = ref('');

let observer: IntersectionObserver | null = null;
let loadTimer: null | ReturnType<typeof setTimeout> = null;

function clearLoadTimer() {
  if (loadTimer) {
    clearTimeout(loadTimer);
    loadTimer = null;
  }
}

function handleVideoReady(video: HTMLVideoElement) {
  clearLoadTimer();
  loading.value = false;
  tryCapture(video);
}

function handleVideoMetadata(video: HTMLVideoElement) {
  // 只加载元数据，再定位到第一帧，避免整段视频并发下载把缩略图拖超时。
  try {
    if (Number.isFinite(video.duration) && video.duration > 0) {
      video.currentTime = Math.min(0.1, video.duration / 2);
    }
  } catch {
    // 某些编码不允许 seek，仍等待 loadeddata
  }
}

function handleVideoError() {
  clearLoadTimer();
  loading.value = false;
  failed.value = true;
}

function tryCapture(video) {
  if (video.videoWidth === 0 || video.videoHeight === 0) return;

  const canvas = document.createElement('canvas');
  canvas.width = video.videoWidth;
  canvas.height = video.videoHeight;
  canvas.getContext('2d')?.drawImage(video, 0, 0);

  const dataUrl = canvas.toDataURL('image/jpeg', 0.8);
  const url = formatProcessUrl(props.videoUrl) || props.videoUrl;
  mediaManager.storeFirstFrame(url, dataUrl);
}

onMounted(() => {
  if (!props.videoUrl) {
    failed.value = true;
    return;
  }

  observer = new IntersectionObserver(
    async (entries) => {
      if (!entries.some((entry) => entry.isIntersecting)) return;
      observer?.disconnect();
      observer = null;
      shouldLoad.value = true;
      loading.value = true;
      const url = formatProcessUrl(props.videoUrl) || props.videoUrl;
      videoSrc.value = toProxyUrl(url);
      clearLoadTimer();
      loadTimer = setTimeout(() => {
        if (loading.value) {
          loading.value = false;
          failed.value = true;
        }
      }, 20000);
    },
    { rootMargin: '120px' },
  );

  if (rootRef.value) observer.observe(rootRef.value);
});

onBeforeUnmount(() => {
  observer?.disconnect();
  clearLoadTimer();
});
</script>

<template>
  <div ref="rootRef" class="video-thumbnail">
    <video
      v-if="videoSrc && !failed"
      :src="videoSrc"
      muted
      playsinline
      preload="metadata"
      @loadedmetadata="handleVideoMetadata($event.target)"
      @loadeddata="handleVideoReady($event.target)"
      @seeked="handleVideoReady($event.target)"
      @canplay="handleVideoReady($event.target)"
      @error="handleVideoError"
    />
    <div v-if="loading" class="video_loading">
      <el-icon class="is-loading"><Loading /></el-icon>
    </div>
    <div v-else-if="failed" class="video_loading">
      <el-icon><VideoCamera /></el-icon>
      <span class="tip">{{ $t('sourceMaterial.videoThumbnail.loadFail') }}</span>
    </div>
    <el-icon v-else-if="!videoSrc" class="video_placeholder"><VideoCamera /></el-icon>
  </div>
</template>

<style scoped lang="less">
.video_loading {
  position: absolute;
  top: 50%;
  left: 50%;
  transform: translate(-50%, -50%);
  color: #1890ff;
  display: flex;
  flex-direction: column;
  align-items: center;
  font-size: 10px;
  .tip {
    display: inline-block;
    width: 80px;
    margin-top: 5px;
    text-align: center;
  }
  .el-icon {
    font-size: 28px;
  }
}
.video_placeholder {
  font-size: 28px;
  color: #1890ff;
}
.video-thumbnail {
  position: relative;
  width: 100%;
  height: 100%;
  display: flex;
  justify-content: center;
  align-items: center;
  video {
    max-width: 100%;
    max-height: 100%;
    object-fit: contain;
  }
}
</style>
