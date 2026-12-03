<script setup lang="ts">
import { computed, inject, nextTick, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { formatProcessUrl } from '#/utils/asset-url';

const getGraph = inject<() => any>('getGraph');
const getNode = inject<() => any>('getNode');

const nodeData = ref<Record<string, any>>({});
const videoPlayer = ref<HTMLVideoElement | null>(null);
const autoplay = ref(true);
const muted = ref(true);
const loop = ref(false);
const showControls = ref(false);
const isPlaying = ref(false);
const videoLoaded = ref(false);

const nodeStyle = computed(() => {
  const color = nodeData.value?.color || '#91d5ff';
  return {
    borderColor: color,
    boxShadow: `0 2px 8px ${color}20`,
  };
});

/** 与旧项目 DragSidebar nodeConfig 一致 */
const VIDEO_NODE_WIDTH = 240;
const VIDEO_NODE_HEIGHT = 100;

onMounted(() => {
  const node = getNode?.();
  if (!node) return;
  nodeData.value = node.data || {};
  node.on('change:data', ({ current }: { current: Record<string, any> }) => {
    nodeData.value = current;
    if (videoLoaded.value && nodeData.value.url) {
      nextTick(() => loadVideo());
    }
  });

  // 防止 X6 按视频 intrinsic 高度撑开节点（与 ImageNode 固定尺寸策略一致）
  nextTick(() => {
    const size = node.getSize();
    if (size.width !== VIDEO_NODE_WIDTH || size.height !== VIDEO_NODE_HEIGHT) {
      node.resize(VIDEO_NODE_WIDTH, VIDEO_NODE_HEIGHT);
    }
  });
});

function handleNodeClick() {
  const node = getNode?.();
  const graph = getGraph?.();
  if (graph && node) graph.select([node]);
}

function getVideoPoster() {
  if (nodeData.value.poster) {
    return formatProcessUrl(nodeData.value.poster) || '';
  }
  return '';
}

function onVideoLoaded() {
  videoLoaded.value = true;
  const video = videoPlayer.value;
  if (video && autoplay.value) {
    playVideo();
  }
}

function playVideo() {
  const video = videoPlayer.value;
  if (!video) return;
  const playPromise = video.play();
  if (playPromise !== undefined) {
    playPromise
      .then(() => {
        isPlaying.value = true;
      })
      .catch(() => {
        showControls.value = true;
      });
  }
}

function pauseVideo() {
  const video = videoPlayer.value;
  if (video) {
    video.pause();
    isPlaying.value = false;
  }
}

function toggleMute() {
  muted.value = !muted.value;
  const video = videoPlayer.value;
  if (video) video.muted = muted.value;
}

function toggleLoop() {
  loop.value = !loop.value;
  const video = videoPlayer.value;
  if (video) video.loop = loop.value;
}

function onVideoPlay() {
  isPlaying.value = true;
}

function onVideoPause() {
  isPlaying.value = false;
}

function onVideoEnded() {
  isPlaying.value = false;
  if (loop.value) {
    nextTick(() => playVideo());
  }
}

function loadVideo() {
  videoPlayer.value?.load();
}

function viewVideo() {
  try {
    if (!nodeData.value.url) {
      ElMessage.warning($t('wcm.noVideoFileToView'));
      return;
    }
    window.open(nodeData.value.url, '_blank');
  } catch {
    ElMessage.error($t('wcm.openVideoFailed'));
  }
}

function handleVideoRightClick(event: MouseEvent) {
  event.preventDefault();
}
</script>

<template>
  <div class="video-node" :style="nodeStyle" @click.stop="handleNodeClick">
    <div class="node-content">
      <div class="video-container">
        <template v-if="nodeData.url">
          <video
            ref="videoPlayer"
            :src="nodeData.url"
            :poster="getVideoPoster()"
            :autoplay="autoplay"
            :muted="muted"
            :loop="loop"
            :controls="showControls"
            preload="metadata"
            crossorigin="anonymous"
            class="video-player"
            @loadedmetadata="onVideoLoaded"
            @play="onVideoPlay"
            @pause="onVideoPause"
            @ended="onVideoEnded"
            @contextmenu="handleVideoRightClick"
          />
        </template>

        <template v-else>
          <div class="video-placeholder">
            <span class="placeholder-icon">🎥</span>
            <span class="placeholder-text">{{
              $t('wcm.pleaseUploadVideoFile')
            }}</span>
          </div>
        </template>
      </div>
    </div>

    <div
      v-if="nodeData.url && !showControls"
      class="video-controls"
    >
      <button
        v-if="!isPlaying"
        class="control-btn play-btn"
        :title="$t('wcm.play')"
        @click.stop="playVideo"
      >
        ▶️
      </button>
      <button
        v-else
        class="control-btn pause-btn"
        :title="$t('wcm.pause')"
        @click.stop="pauseVideo"
      >
        ⏸️
      </button>
      <button
        class="control-btn mute-btn"
        :title="muted ? $t('wcm.unmute') : $t('wcm.mute')"
        @click.stop="toggleMute"
      >
        {{ muted ? '🔇' : '🔊' }}
      </button>
      <button
        class="control-btn loop-btn"
        :class="{ active: loop }"
        :title="$t('wcm.loopPlayback')"
        @click.stop="toggleLoop"
      >
        🔄
      </button>
      <button
        class="control-btn view-btn"
        :title="$t('wcm.viewVideo')"
        @click.stop="viewVideo"
      >
        👁️
      </button>
    </div>
  </div>
</template>

<style scoped>
.video-node {
  position: relative;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  width: 240px;
  height: 100px;
  padding: 8px;
  overflow: visible;
  background: #fff;
  border: 2px solid;
  border-radius: 12px;
  transition: all 0.3s ease;
}

.video-node:hover {
  box-shadow: 0 4px 16px rgb(0 0 0 / 15%);
}

.node-content {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  min-height: 0;
  overflow: hidden;
}

.video-container {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
}

.video-player {
  display: block;
  width: auto;
  max-width: 100%;
  height: auto;
  max-height: 100%;
  object-fit: contain;
  background: #000;
  border-radius: 8px;
  box-shadow: 0 2px 8px rgb(0 0 0 / 10%);
}

/* 与音频节点一致：按钮在边框外，不占预览区高度 */
.video-controls {
  position: absolute;
  bottom: -20px;
  left: 50%;
  z-index: 10;
  display: flex;
  gap: 8px;
  transform: translateX(-50%);
}

.control-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  font-size: 14px;
  cursor: pointer;
  background: #f5f5f5;
  border: none;
  border-radius: 50%;
  box-shadow: 0 2px 4px rgb(0 0 0 / 10%);
  transition: all 0.2s ease;
}

.control-btn:hover {
  background: #e6f7ff;
  transform: scale(1.1);
}

.control-btn.active {
  color: white;
  background: #1890ff;
}

.play-btn:hover {
  color: white;
  background: #52c41a;
}

.pause-btn:hover {
  color: white;
  background: #faad14;
}

.mute-btn:hover {
  color: white;
  background: #ff4d4f;
}

.view-btn:hover {
  color: white;
  background: #52c41a;
}

.video-placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  height: 80px;
  color: #999;
  background: #fafafa;
  border: 2px dashed #d9d9d9;
  border-radius: 8px;
}

.placeholder-icon {
  margin-bottom: 4px;
  font-size: 24px;
}

.placeholder-text {
  font-size: 11px;
}

@media (max-width: 768px) {
  .video-node {
    width: 240px;
    height: 100px;
    padding: 8px;
  }

  .video-player {
    max-width: 150px;
    max-height: 60px;
  }

  .control-btn {
    width: 28px;
    height: 28px;
    font-size: 12px;
  }
}
</style>
