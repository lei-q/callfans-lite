<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';

import {
  acquirePreviewSlot,
  releasePreviewSlot,
  withTimeout,
} from '#/utils/cloud-preview';

const props = withDefaults(
  defineProps<{
    alt?: string;
    /** 填满父容器（大屏/固定尺寸场景），默认按 9:16 展示 */
    fill?: boolean;
    /** 大屏场景：loading 蒙版与 ADB/Vmaos 大卡保持一致（黑底白字） */
    large?: boolean;
    /**
     * 是否实时预览，默认 true。
     *
     * false 时只拉取首帧并保留静态画面，立即停止轮询，避免长期占用预览通道。
     */
    realTime?: boolean;
    url?: string;
  }>(),
  {
    realTime: true,
  },
);

const emit = defineEmits<{
  aspectRatioChange: [ratio: number];
  renew: [];
}>();

const { t } = useI18n();

const imgRef = ref<HTMLImageElement | null>(null);
const rootRef = ref<HTMLElement | null>(null);
/** 连接中统一使用「正在连接设备」，与 ADB / Vmaos 的 loading 文案保持一致 */
const status = ref(t('scrcpy.connectingDevice'));
/** 是否处于连接中：连接中展示转圈，与 ADB / Vmaos 的 loading 蒙版保持一致 */
const connecting = ref(true);

let controller: AbortController | undefined;
let objectUrl: string | undefined;
let active = false;
/** 快照模式是否已定格首帧（定格后不再重新拉流） */
let snapshotHeld = false;
/** 上一次上报的画面宽高比，避免每帧重复上报 */
let lastRatio = 0;
/** 卡片是否在可视区域内（IntersectionObserver）；不可见或标签页隐藏时不拉图，只刷新看得见的画面 */
let inView = true;
let observer: IntersectionObserver | undefined;
/** 每帧下载+解码完成后的等待时长：官方要求每台独立等待 1 秒再加载下一张 */
const FRAME_INTERVAL_MS = 1000;
/** 连续 403 的次数：令牌失效时先请求续期并重试，反复失败才放弃（等外部给新地址） */
const MAX_AUTH_RETRIES = 6;

/**
 * 停止拉流。
 *
 * @param keepFrame true 时保留当前帧与 objectUrl（快照模式定格用）
 */
function stop(keepFrame = false) {
  controller?.abort();
  controller = undefined;
  if (keepFrame) return;
  if (objectUrl) {
    URL.revokeObjectURL(objectUrl);
    objectUrl = undefined;
  }
  imgRef.value?.removeAttribute('src');
}

async function download(url: string, signal: AbortSignal) {
  await acquirePreviewSlot(signal);
  const timed = withTimeout(signal, 5000);
  try {
    const response = await fetch(url, {
      cache: 'no-store',
      credentials: 'omit',
      referrerPolicy: 'no-referrer',
      signal: timed.signal,
    });
    const remainingRaw = response.headers.get(
      'X-Screenshot-Token-Remaining-Ms',
    );
    const remaining =
      remainingRaw !== null && /^\d+$/.test(remainingRaw)
        ? Number(remainingRaw)
        : undefined;
    const blob = response.ok ? await response.blob() : undefined;
    if (!response.ok) await response.body?.cancel();
    return { blob, remaining, status: response.status };
  } finally {
    timed.dispose();
    releasePreviewSlot();
  }
}

function wait(ms: number, signal: AbortSignal) {
  return new Promise<void>((resolve, reject) => {
    const timer = setTimeout(() => {
      signal.removeEventListener('abort', cancel);
      resolve();
    }, ms);
    function cancel() {
      clearTimeout(timer);
      reject(signal.reason);
    }
    signal.addEventListener('abort', cancel, { once: true });
  });
}

function decode(image: HTMLImageElement, signal: AbortSignal) {
  return new Promise<void>((resolve, reject) => {
    function cancel() {
      image.src = '';
      reject(signal.reason);
    }
    signal.addEventListener('abort', cancel, { once: true });
    image
      .decode()
      .then(() => {
        signal.removeEventListener('abort', cancel);
        resolve();
      })
      .catch((error) => {
        signal.removeEventListener('abort', cancel);
        reject(error);
      });
  });
}

async function run(url: string, signal: AbortSignal) {
  let authRetries = 0;
  while (!signal.aborted) {
    // 看不见的卡片（滚出可视区 / 页面在后台）不拉图，等它重新可见
    if (!inView || document.hidden) {
      try {
        await wait(300, signal);
      } catch {
        return;
      }
      continue;
    }
    // 下载+解码完成后等待 1 秒再拉下一张（官方群控要求），避免对预览服务施压
    let delay = FRAME_INTERVAL_MS;
    let nextObjectUrl: string | undefined;
    try {
      const frame = await download(url, signal);
      if (signal.aborted) return;

      // 快照模式只取一帧，无需为避免过期而续期，避免额外占用预览凭证
      if (
        props.realTime &&
        (frame.status === 200 || frame.status === 404) &&
        frame.remaining !== undefined &&
        frame.remaining <= 30_000
      ) {
        emit('renew');
      }
      if (frame.status === 403) {
        // 令牌失效/过期/容器换代：请求续期，稍后重试。续期可能被节流丢掉或返回同一地址，
        // 所以这里不能直接结束轮询，否则卡片会永久停在「授权失效」
        status.value = t('scrcpy.previewAuthExpired');
        connecting.value = false;
        emit('renew');
        authRetries += 1;
        if (authRetries > MAX_AUTH_RETRIES) return;
        delay = 3000;
      } else {
        authRetries = 0;
      }
      if (frame.status === 403) {
        // 已在上面处理
      } else if (frame.status === 404) {
        // 云机尚未产出首帧，仍属于连接中，统一展示「正在连接设备」
        status.value = t('scrcpy.connectingDevice');
        connecting.value = true;
      } else if (frame.status !== 200) {
        status.value = t('scrcpy.previewFailedRetrying');
        connecting.value = false;
        delay = 5000;
      } else if (frame.blob) {
        nextObjectUrl = URL.createObjectURL(frame.blob);
        const image = new Image();
        image.alt = props.alt ?? t('scrcpy.cloudScreen');
        image.decoding = 'async';
        image.src = nextObjectUrl;
        await decode(image, signal);
        if (signal.aborted) return;

        // 从控没有真实 WebRTC 连接，宽高比只能从截图本身拿；
        // 上报后外层机身/占位框才能和其他设备保持同一比例。
        if (image.naturalWidth > 0 && image.naturalHeight > 0) {
          const ratio = image.naturalWidth / image.naturalHeight;
          if (Math.abs(ratio - lastRatio) > 0.001) {
            lastRatio = ratio;
            emit('aspectRatioChange', ratio);
          }
        }

        if (imgRef.value) imgRef.value.src = nextObjectUrl;
        if (objectUrl) URL.revokeObjectURL(objectUrl);
        objectUrl = nextObjectUrl;
        nextObjectUrl = undefined;
        status.value = '';
        connecting.value = false;

        // 快照模式：首帧到手即定格，停止后续轮询，避免持续占用预览通道
        if (!props.realTime) {
          snapshotHeld = true;
          stop(true);
          return;
        }
      }
    } catch {
      if (signal.aborted) return;
      status.value = t('scrcpy.previewFailedRetrying');
      connecting.value = false;
      delay = 5000;
    } finally {
      if (nextObjectUrl) URL.revokeObjectURL(nextObjectUrl);
    }

    try {
      // 每帧下载+解码后至少等待一个间隔，避免固定周期刷图
      await wait(delay, signal);
    } catch {
      return;
    }
  }
}

function restart() {
  // 快照模式已定格首帧：地址续期等变化不再重新拉流
  if (!props.realTime && snapshotHeld) return;
  stop();
  snapshotHeld = false;
  // 无预览地址 / 正在加载预览，统一展示「正在连接设备」
  status.value = t('scrcpy.connectingDevice');
  connecting.value = true;
  if (!props.url) return;
  const next = new AbortController();
  controller = next;
  void run(props.url, next.signal);
}

watch(
  () => props.url,
  () => {
    if (active) restart();
  },
);

// 实时开关：关闭时定格当前帧（尚无帧则拉一帧后自动定格），重新打开时恢复轮询
watch(
  () => props.realTime,
  (next) => {
    if (!active) return;
    if (!next) {
      if (objectUrl) {
        snapshotHeld = true;
        stop(true);
        return;
      }
      restart();
      return;
    }
    snapshotHeld = false;
    restart();
  },
);

onMounted(() => {
  active = true;
  if (typeof IntersectionObserver !== 'undefined' && rootRef.value) {
    observer = new IntersectionObserver((entries) => {
      inView = entries.some((entry) => entry.isIntersecting);
    });
    observer.observe(rootRef.value);
  }
  restart();
});

onBeforeUnmount(() => {
  active = false;
  observer?.disconnect();
  observer = undefined;
  stop();
});

/** 纯前端截取当前预览画面（返回 PNG Blob，不触发下载） */
async function captureScreenshot(): Promise<Blob | null> {
  const image = imgRef.value;
  if (!image || !image.naturalWidth || !image.naturalHeight) return null;
  const canvas = document.createElement('canvas');
  canvas.width = image.naturalWidth;
  canvas.height = image.naturalHeight;
  const ctx = canvas.getContext('2d');
  if (!ctx) return null;
  ctx.drawImage(image, 0, 0, canvas.width, canvas.height);
  return new Promise<Blob | null>((resolve) => {
    canvas.toBlob((blob) => resolve(blob), 'image/png');
  });
}

defineExpose({ captureScreenshot });
</script>

<template>
  <div ref="rootRef" class="follower-preview" :class="{ 'is-fill': fill }">
    <img
      ref="imgRef"
      :alt="alt ?? t('scrcpy.cloudScreen')"
      class="follower-preview__img"
      :class="{ 'is-visible': status === '' }"
    />
    <div
      v-if="status"
      class="follower-preview__status"
      :class="{ 'is-large': large }"
    >
      <span v-if="connecting" class="follower-preview__spinner"></span>
      <span>{{ status }}</span>
    </div>
  </div>
</template>

<style scoped>
.follower-preview {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  aspect-ratio: 9 / 16;
  overflow: hidden;
  border-radius: 6px;
  background: #000;

  &.is-fill {
    width: 100%;
    height: 100%;
    aspect-ratio: auto;
    border-radius: 0;
  }
}

.follower-preview__img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  opacity: 0;
  transition: opacity 0.2s ease;

  &.is-visible {
    opacity: 1;
  }
}

/* 与 ADB / Vmaos 的 loading 蒙版保持一致：小卡浅底，大卡黑底 */
.follower-preview__status {
  position: absolute;
  inset: 0;
  z-index: 2;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 8px;
  color: #6f7684;
  font-size: 12px;
  font-weight: 400;
  line-height: 1.2;
  text-align: center;
  background: #C6C6C6;

  &.is-large {
    padding: 16px;
    color: rgb(255 255 255 / 55%);
    font-size: 14px;
    line-height: 1.4;
    background: #000;
  }
}

.follower-preview__spinner {
  flex-shrink: 0;
  width: 28px;
  height: 28px;
  margin-bottom: 10px;
  border: 2px solid rgb(64 158 255 / 35%);
  border-top-color: #409eff;
  border-radius: 50%;
  animation: follower-preview-spin 0.85s linear infinite;

  .is-large & {
    width: 40px;
    height: 40px;
    margin-bottom: 14px;
  }
}

@keyframes follower-preview-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
