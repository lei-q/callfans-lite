<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

const getGraph = inject<() => any>('getGraph');
const getNode = inject<() => any>('getNode');

const nodeData = ref<Record<string, any>>({});
const isLoading = ref(false);
const errorMessage = ref('');

const nodeStyle = computed(() => {
  const color = nodeData.value?.color || '#d3adf7';
  return {
    borderColor: color,
    boxShadow: `0 2px 8px ${color}20`,
  };
});

onMounted(() => {
  const node = getNode?.();
  if (!node) return;
  nodeData.value = node.data || {};
  node.on('change:data', ({ current }: { current: Record<string, any> }) => {
    nodeData.value = current;
    errorMessage.value = '';
  });
});

function handleNodeClick() {
  const node = getNode?.();
  const graph = getGraph?.();
  if (graph && node) graph.select([node]);
}

function handleAudioRightClick(event: MouseEvent) {
  event.preventDefault();
  event.stopPropagation();
}

function getFileExtension() {
  if (!nodeData.value.url) return '.mp3';
  const matches = nodeData.value.url.match(/\.(\w+)(\?|$)/);
  return matches ? `.${matches[1]}` : '.mp3';
}

async function downloadAudio() {
  if (!nodeData.value.url) {
    ElMessage.warning($t('wcm.noAudioFileToDownload'));
    return;
  }
  isLoading.value = true;
  errorMessage.value = '';
  try {
    const response = await fetch(nodeData.value.url, {
      method: 'GET',
      mode: 'cors',
      cache: 'no-cache',
    });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    const blob = await response.blob();
    const downloadUrl = window.URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = downloadUrl;
    link.download = `audio_${Date.now()}${getFileExtension()}`;
    link.style.display = 'none';
    document.body.append(link);
    link.click();
    link.remove();
    window.URL.revokeObjectURL(downloadUrl);
  } catch {
    errorMessage.value = $t('wcm.downloadAudioFailed');
    ElMessage.error($t('wcm.downloadAudioFailed'));
  } finally {
    isLoading.value = false;
  }
}

function handleAudioError(event: Event) {
  const target = event.target as HTMLAudioElement;
  const code = target.error?.code;
  if (code === MediaError.MEDIA_ERR_NETWORK) {
    errorMessage.value = $t('wcm.networkErrorCannotLoadAudio');
  } else if (code === MediaError.MEDIA_ERR_DECODE) {
    errorMessage.value = $t('wcm.audioDecodeFailed');
  } else if (code === MediaError.MEDIA_ERR_SRC_NOT_SUPPORTED) {
    errorMessage.value = $t('wcm.unsupportedAudioFormat');
  } else {
    errorMessage.value = $t('wcm.audioLoadFailed');
  }
}
</script>

<template>
  <div class="audio-node" :style="nodeStyle" @click.stop="handleNodeClick">
    <div class="audio-info">
      <template v-if="nodeData.url">
        <audio
          :src="nodeData.url"
          controls
          class="audio-player"
          :class="{ loading: isLoading }"
          controlslist="nodownload"
          @error="handleAudioError"
          @contextmenu="handleAudioRightClick"
        />
        <div v-if="errorMessage" class="error-message">{{ errorMessage }}</div>
      </template>
      <template v-else>
        <span class="audio-label">{{ $t('wcm.audioFile') }}</span>
      </template>
    </div>
    <div v-if="nodeData.url" class="audio-controls">
      <button
        class="control-btn download-btn"
        :disabled="isLoading"
        :title="$t('wcm.downloadAudio')"
        @click.stop="downloadAudio"
      >
        📥
      </button>
    </div>
  </div>
</template>

<style scoped>
.audio-node {
  position: relative;
  display: flex;
  align-items: center;
  width: 100%;
  height: 50px;
  padding: 8px;
  background: #fff;
  border: 2px solid;
  border-radius: 8px;
  transition: all 0.2s ease;
}

.audio-player {
  width: 100%;
  height: 32px;
  min-height: 32px;
  max-height: 32px;
  padding: 2px 0;
  background: #f9f0ff;
  border-radius: 6px;
  outline: none;
  box-shadow: 0 1px 6px #d3adf755;
  transition: all 0.2s;
}

.audio-player.loading {
  opacity: 0.7;
}

.audio-controls {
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
  width: 32px;
  height: 32px;
  font-size: 14px;
  cursor: pointer;
  background: #f5f5f5;
  border: none;
  border-radius: 50%;
  box-shadow: 0 2px 4px rgb(0 0 0 / 10%);
  transition: all 0.2s ease;
}

.download-btn:hover {
  color: white;
  background: #52c41a;
}

.control-btn:disabled {
  cursor: not-allowed;
  opacity: 0.6;
  background: #d9d9d9;
}

.audio-info {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  background: #faf7ff;
  border-radius: 6px;
}

.audio-label {
  font-size: 12px;
  font-weight: 500;
  color: #b37feb;
  letter-spacing: 1px;
}

.error-message {
  margin-top: 4px;
  padding: 0 4px;
  font-size: 12px;
  line-height: 1.4;
  color: #e53e3e;
  text-align: center;
}
</style>
