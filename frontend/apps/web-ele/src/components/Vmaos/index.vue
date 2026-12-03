<script lang="ts" setup>
/**
 * VMAOS 低层云机组件
 *
 * 定位与 components/WebAdb 对齐：只负责「把云机画面渲染出来 + 基础输入」，
 * 卡片外壳、额头、下巴、大小屏、更多菜单等由上层 Scrcpy/WebAdb 负责。
 *
 * 能力边界：连接、触控/鼠标、键盘（含中文）、返回/主页/任务、音频。
 * ADB shell、截图、应用安装、相机二维码等真机专属能力不支持。
 */

import { ActionType, ChannelDataType, TouchData } from '@vmaos/webrtc-sdk';

import type { VmaosConnectionState, VmaosDevice } from './types';

import type { RawVmaosTicket } from '#/api/core/vmaos-ticket';

import {
  computed,
  onActivated,
  onBeforeUnmount,
  onDeactivated,
  onMounted,
  ref,
  watch,
} from 'vue';

import { ElMessage } from 'element-plus';
import { useI18n } from 'vue-i18n';

import { copyTextToLocal } from '#/utils/cloud-clipboard';

import { useVmaosSdk } from './useVmaosSdk';

const { t } = useI18n();

const props = withDefaults(
  defineProps<{
    /** 挂载后自动连接，默认 true */
    autoConnect?: boolean;
    /** 云机设备；仅提供 deviceId 时走后端取票 */
    device?: VmaosDevice;
    /** 群控主控：把主控输入转发给从控（不改变内置输入行为） */
    // eslint-disable-next-line vue/require-default-prop
    groupForward?: (type: ChannelDataType, data: unknown) => void;
    /**
     * KeepAlive 缓存页切换时是否保持连接，默认 false（切走即销毁）。
     *
     * 投屏矩阵等需要「短时切换不重连」的场景传 true：切走只标记状态，
     * 连接、票据与画面全部保留，回到页面直接续用；真正释放交给卸载/关闭页面。
     */
    keepAliveSession?: boolean;
    /**
     * 是否大屏模式，影响 loading 蒙版颜色（大屏黑色 / 小卡浅灰），默认 false。
     * 由上层 Scrcpy/WebAdb 传入，与 WebAdb 的 large-screen prop 对齐。
     */
    largeScreen?: boolean;
    /** 手动票据（调试用），优先级高于后端取票 */
    manualTicket?: RawVmaosTicket;
    /**
     * 只读模式：显示遮罩拦截鼠标/触摸，并关闭键盘与音频，默认 true。
     * 上层在「大屏」或「允许小屏操作」时传 false。
     */
    readonly?: boolean;
    /**
     * 是否实时投屏，默认 true。
     *
     * false 时只取云机首帧用于展示，取到后立即断开 RTC，避免长期占用连接资源。
     */
    realTime?: boolean;
    /**
     * 画面「设备旋转」角度（纯 CSS 旋转，由上层 .scrcpy_box 的 transform 实现）。
     *
     * 非 0 时 SDK 内部按 getBoundingClientRect 换算的触控坐标会错位，
     * 因此本组件改由旋转态遮罩接管输入，按未旋转的局部坐标注入触摸。
     */
    rotation?: number;
  }>(),
  {
    autoConnect: true,
    keepAliveSession: false,
    largeScreen: false,
    readonly: true,
    realTime: true,
    rotation: 0,
  },
);

const emit = defineEmits<{
  (e: 'aspect-ratio-change', ratio: number): void;
  (e: 'connection-state', state: VmaosConnectionState): void;
  (e: 'error', error: Error): void;
}>();

const containerRef = ref<HTMLElement>();

// ── 云机剪贴板（cloud → 本机） ──
const clipboardVisible = ref(false);
const clipboardText = ref('');
const clipboardExpanded = ref(false);
const clipboardMessage = ref('');

async function receiveCloudClipboard(text: string) {
  if (!text) return;
  const copied = await copyTextToLocal(text);
  if (copied) {
    clipboardVisible.value = false;
    clipboardMessage.value = '';
    return;
  }
  clipboardText.value = text;
  clipboardExpanded.value = false;
  clipboardMessage.value = t('scrcpy.cloudClipboardPending');
  clipboardVisible.value = true;
}

async function handleCopyCloudClipboard() {
  const copied = await copyTextToLocal(clipboardText.value);
  clipboardMessage.value = copied
    ? t('scrcpy.cloudClipboardCopied')
    : t('scrcpy.cloudClipboardCopyFailed');
}

function closeCloudClipboard() {
  clipboardVisible.value = false;
  clipboardText.value = '';
  clipboardExpanded.value = false;
  clipboardMessage.value = '';
}

/**
 * KeepAlive 保活期间临时挂起输入/音频。
 *
 * 页面被缓存时不销毁 SDK，视频与连接继续保留，但音频和全局键盘监听必须停掉，
 * 否则在其它 Tab 会听到云机声音、甚至把按键注入到云机。
 */
const suspendedForKeepAlive = ref(false);

const {
  connectionState,
  deviceSize,
  snapshotSrc,
  setRealTime,
  connect,
  reconnect,
  destroy,
  destroyClient,
  applyReadonly,
  captureScreenshot,
  goBack,
  goHome,
  goTask,
  sendInput,
  click,
  swipe,
  drag,
  scroll,
  volumeUp,
  volumeDown,
  enableAudio,
  disableAudio,
} = useVmaosSdk({
  containerRef,
  device: () => props.device,
  groupForward: () => props.groupForward,
  manualTicket: () => props.manualTicket,
  // 保活挂起期间按只读处理：后台重连后也不会自动恢复音频/键盘
  readonly: () => props.readonly || suspendedForKeepAlive.value,
  realTime: () => props.realTime,
  onStateChange: (state) => emit('connection-state', state),
  onAspectRatioChange: (ratio) => emit('aspect-ratio-change', ratio),
  onError: (error) => {
    emit('error', error);
    // ElMessage.error(t('scrcpy.cloudLoadFailed'));
  },
  onCloudClipboard: receiveCloudClipboard,
});

// ── 画面「设备旋转」输入接管 ──
/**
 * 上层用 CSS transform 旋转 .scrcpy_box 后，SDK 内部 MouseTouchControl 依赖
 * getBoundingClientRect + clientX 换算坐标，会整体错位。
 *
 * 这里在非只读且已旋转时铺一层透明遮罩：
 * - pointer 事件的 offsetX/offsetY 是元素自身（未受祖先 transform 影响）的局部坐标，
 *   正好等于画面未旋转时的像素位置；
 * - 按云机真实宽高比换算（与 SDK 的 object-fit: cover 渲染一致）后归一化成 0~1；
 * - 直接以 ClickData(TouchData) 注入 DOWN/MOVE/UP，得到与未旋转时一致的触控体验。
 */
const normalizedRotation = computed(() => {
  const angle = ((props.rotation % 360) + 360) % 360;
  return angle % 90 === 0 ? angle : 0;
});

const rotationInputEnabled = computed(
  () => !props.readonly && normalizedRotation.value !== 0,
);

interface RotationGesture {
  downTime: number;
  lastX: number;
  lastY: number;
  pointerId: number;
}

let rotationGesture: null | RotationGesture = null;

/** 把遮罩上的局部像素坐标换算成云机画面的归一化坐标（0~1） */
function toNormalizedPoint(event: PointerEvent) {
  const element = event.currentTarget as HTMLElement | null;
  const width = element?.clientWidth ?? 0;
  const height = element?.clientHeight ?? 0;
  const deviceWidth = deviceSize.value.width;
  const deviceHeight = deviceSize.value.height;
  if (!width || !height || !deviceWidth || !deviceHeight) return null;

  // 与 SDK 样式一致：.webrtc-remote-view 是 object-fit: cover，
  // 画面等比放大铺满后居中裁剪，这里按同样规则反算归一化坐标。
  const scale = Math.max(width / deviceWidth, height / deviceHeight);
  const contentWidth = deviceWidth * scale;
  const contentHeight = deviceHeight * scale;
  const offsetX = (width - contentWidth) / 2;
  const offsetY = (height - contentHeight) / 2;

  return {
    x: Math.min(1, Math.max(0, (event.offsetX - offsetX) / contentWidth)),
    y: Math.min(1, Math.max(0, (event.offsetY - offsetY) / contentHeight)),
  };
}

function sendTouch(
  action: ActionType,
  pointerId: number,
  point: { x: number; y: number },
  offsetTime: number,
) {
  sendInput(
    ChannelDataType.ClickData,
    new TouchData(action, pointerId, point.x, point.y, offsetTime, 'web'),
  );
}

/** 旋转态遮罩拦住了键盘容器，pointerdown 时手动把焦点交给 SDK 的隐藏输入框以保留中文输入 */
function focusCloudIme() {
  containerRef.value
    ?.querySelector<HTMLTextAreaElement>('textarea.webrtc-ime-input')
    ?.focus();
}

function handleRotationPointerDown(event: PointerEvent) {
  if (event.button > 0) return;
  const point = toNormalizedPoint(event);
  if (!point) return;
  event.preventDefault();
  (event.currentTarget as HTMLElement).setPointerCapture?.(event.pointerId);
  focusCloudIme();
  rotationGesture = {
    downTime: event.timeStamp,
    lastX: point.x,
    lastY: point.y,
    pointerId: event.pointerId,
  };
  sendTouch(ActionType.ACTION_DOWN, event.pointerId, point, 0);
}

function handleRotationPointerMove(event: PointerEvent) {
  const gesture = rotationGesture;
  if (!gesture || gesture.pointerId !== event.pointerId) return;
  const point = toNormalizedPoint(event);
  if (!point) return;
  event.preventDefault();
  gesture.lastX = point.x;
  gesture.lastY = point.y;
  sendTouch(
    ActionType.ACTION_MOVE,
    event.pointerId,
    point,
    Math.trunc(event.timeStamp - gesture.downTime),
  );
}

function handleRotationPointerUp(event: PointerEvent) {
  const gesture = rotationGesture;
  if (!gesture || gesture.pointerId !== event.pointerId) return;
  rotationGesture = null;
  const point = toNormalizedPoint(event) ?? {
    x: gesture.lastX,
    y: gesture.lastY,
  };
  sendTouch(
    ActionType.ACTION_UP,
    event.pointerId,
    point,
    Math.trunc(event.timeStamp - gesture.downTime),
  );
  (event.currentTarget as HTMLElement).releasePointerCapture?.(
    event.pointerId,
  );
}

function handleRotationWheel(event: WheelEvent) {
  if (!Number.isFinite(event.deltaY) || !event.deltaY) return;
  scroll(event.deltaY);
}

/**
 * 是否具备自动连接条件。
 * manualTicket 允许为空串场景下的设备 ID 兜底，因此用 !== undefined 判断。
 */
function canAutoConnect() {
  return (
    props.autoConnect &&
    (props.manualTicket !== undefined || props.device?.deviceId !== undefined)
  );
}

/**
 * 是否处于「曾被 deactivated」状态。
 *
 * 在 KeepAlive 内首次挂载时 Vue 会先触发 onMounted 再触发 onActivated，
 * 若无此标记会连续取两张一次性票据并重建两次 SDK。
 */
let deactivated = false;

// 只读切换不重建 SDK、不重取票据，只操作 IME 与音频
watch(
  () => props.readonly,
  (value) => applyReadonly(value),
  {
    immediate: true,
  },
);

// 设备或票据变化才重新连接
watch(
  () => props.device?.deviceId,
  (next, prev) => {
    if (next === prev) return;
    if (canAutoConnect()) void connect();
  },
);

watch(
  () => props.manualTicket,
  (next, prev) => {
    if (next === prev) return;
    if (canAutoConnect()) void connect();
  },
);

// 实时投屏开关：关闭时抓当前帧并断开，重新打开时重建 RTC
watch(
  () => props.realTime,
  (next) => {
    void setRealTime(next);
  },
);

onMounted(() => {
  if (canAutoConnect()) void connect();
});

onActivated(() => {
  // 首次挂载由 onMounted 负责，这里只处理「缓存后重新激活」
  if (!deactivated) return;
  deactivated = false;
  if (props.keepAliveSession) {
    // 保活模式：连接与画面原样保留，只恢复离开时临时挂起的输入与音频
    suspendedForKeepAlive.value = false;
    applyReadonly(props.readonly);
    return;
  }
  if (canAutoConnect()) void connect();
});

onDeactivated(() => {
  deactivated = true;
  if (props.keepAliveSession) {
    // 保活模式：不销毁连接，但静音并摘掉全局键盘监听，避免后台出声/按键注入云机
    suspendedForKeepAlive.value = true;
    applyReadonly(true);
    return;
  }
  destroy();
});

onBeforeUnmount(() => {
  deactivated = false;
  destroy();
});

defineExpose({
  reconnect,
  destroy,
  destroyClient,
  captureScreenshot,
  goBack,
  goHome,
  goTask,
  sendInput,
  click,
  swipe,
  drag,
  scroll,
  volumeUp,
  volumeDown,
  enableAudio,
  disableAudio,
  get connectionState() {
    return connectionState.value;
  },
});
</script>

<template>
  <div
    ref="containerRef"
    class="vmaos-viewer"
    :class="{ 'vmaos-viewer--large': props.largeScreen }"
  >
    <!--
      只读遮罩：拦截 SDK 内部 MouseTouchControl 的 pointer 事件。
      注意：绝不能加 @click.stop —— 小屏卡片依赖点击冒泡到上层的 openLarge 放大。
    -->
    <div v-if="readonly" aria-hidden="true" class="vmaos-viewer__mask"></div>
    <!--
      旋转态输入遮罩：画面被 CSS 旋转后，SDK 自身的坐标换算会错位，
      改由此层按「未旋转局部坐标」注入触摸，保证点击/拖拽落点与画面一致。
      注意：绝不能加 @click.stop —— 与只读遮罩同理，避免阻断上层的放大点击。
    -->
    <div
      v-if="rotationInputEnabled"
      class="vmaos-viewer__rotation-input"
      @pointercancel="handleRotationPointerUp"
      @pointerdown="handleRotationPointerDown"
      @pointermove="handleRotationPointerMove"
      @pointerup="handleRotationPointerUp"
      @wheel.prevent="handleRotationWheel"
    ></div>
    <!-- 快照模式：首帧静态画面，RTC 已断开 -->
    <img
      v-if="snapshotSrc"
      alt=""
      class="vmaos-viewer__snapshot"
      :src="snapshotSrc"
    />
    <aside
      v-if="clipboardVisible"
      :aria-label="t('scrcpy.cloudClipboardLabel')"
      class="vmaos-viewer__clipboard"
      @click.stop
      @pointerdown.stop
      @pointerup.stop
    >
      <p class="vmaos-viewer__clipboard-message" role="status">
        {{ clipboardMessage }}
      </p>
      <div class="vmaos-viewer__clipboard-actions">
        <button type="button" @click="handleCopyCloudClipboard">
          {{ t('scrcpy.copyToLocal') }}
        </button>
        <button type="button" @click="clipboardExpanded = !clipboardExpanded">
          {{
            clipboardExpanded
              ? t('scrcpy.clipboardCollapse')
              : t('scrcpy.clipboardExpand')
          }}
        </button>
        <button type="button" @click="closeCloudClipboard">
          {{ t('scrcpy.close') }}
        </button>
      </div>
      <textarea
        v-if="clipboardExpanded"
        class="vmaos-viewer__clipboard-text"
        :value="clipboardText"
        readonly
        rows="3"
      ></textarea>
    </aside>
    <div
      v-if="connectionState === 'loading' || connectionState === 'reconnecting'"
      class="loading-container"
    >
      <div class="loading-spinner"></div>
      <div class="loading-text">{{ t('scrcpy.connectingDevice') }}</div>
    </div>
    <div
      v-else-if="connectionState === 'error'"
      class="loading-container"
    >
      <div class="loading-text">{{ t('scrcpy.loadFailed') }}</div>
    </div>
  </div>
</template>

<style scoped>
.vmaos-viewer {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
  background: #000;
}

.vmaos-viewer__mask {
  position: absolute;
  z-index: 10;
  inset: 0;
  cursor: not-allowed;
  background: transparent;
  /* 拦截所有 pointer，使 SDK 内部 MouseTouchControl 不会收到事件 */
  pointer-events: auto;
}

/* 旋转态输入层：低于 loading（5），避免连接中误触设备 */
.vmaos-viewer__rotation-input {
  position: absolute;
  z-index: 4;
  inset: 0;
  background: transparent;
  pointer-events: auto;
  /* 交给 pointer 事件处理，禁用浏览器默认手势（滚动 / 缩放） */
  touch-action: none;
}

.vmaos-viewer__snapshot {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  /* 与容器比例一致，contain 兜底避免拉伸变形 */
  object-fit: contain;
}

/* Vmaos 复用 ADB 的 loading-container / loading-spinner / loading-text 结构，
 * 但所有样式必须在本组件 scoped 内重新声明 —— 因为 ADB 的样式是 scoped 的，
 * data-v 属性隔离导致跨组件无法命中 */
.loading-container {
  position: absolute;
  inset: 0;
  z-index: 5;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 0;
  /* 小卡默认：与 ADB / Scrcpy 占位蒙版对齐 */
  background: #C6C6C6;
}

/* 大屏模式：背景切黑，与 ADB 大卡一致 */
.vmaos-viewer--large .loading-container {
  background: #000;
}

.loading-spinner {
  flex-shrink: 0;
  width: 28px;
  height: 28px;
  margin: 0 auto 10px;
  border: 2px solid rgb(64 158 255 / 35%);
  border-top-color: #409eff;
  border-radius: 50%;
  animation: webadb-spin 0.85s linear infinite;
}

.loading-text {
  width: 100%;
  font-size: 12px;
  line-height: 1.2;
  font-weight: 400;
  text-align: center;
  /* 小卡默认：与 ADB .scrcpy_box_embedded:not(.scrcpy_box_embedded_large) 对齐 */
  color: #6f7684;
}

/* 大屏模式：文字切半透明白 */
.vmaos-viewer--large .loading-text {
  line-height: 1.4;
  color: rgb(255 255 255 / 55%);
}

@keyframes webadb-spin {
  to {
    transform: rotate(360deg);
  }
}

.vmaos-viewer__clipboard {
  position: absolute;
  top: 8px;
  left: 50%;
  z-index: 30;
  box-sizing: border-box;
  width: min(320px, calc(100% - 16px));
  padding: 10px;
  border: 1px solid #ffe58f;
  border-radius: 8px;
  background: #fffbe6;
  color: #262626;
  font-size: 12px;
  transform: translateX(-50%);
}

.vmaos-viewer__clipboard-message {
  margin: 0 0 8px;
}

.vmaos-viewer__clipboard-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;

  button {
    padding: 3px 8px;
    border: 1px solid #d9d9d9;
    border-radius: 4px;
    background: #fff;
    color: #262626;
    cursor: pointer;
    font: inherit;
  }
}

.vmaos-viewer__clipboard-text {
  box-sizing: border-box;
  width: 100%;
  max-height: 120px;
  padding: 6px;
  margin-top: 8px;
  border: 1px solid #d9d9d9;
  border-radius: 4px;
  font:
    12px/1.5 Menlo,
    Consolas,
    monospace;
  resize: vertical;
}
</style>
