<script lang="ts" setup>
/**
 * Lite 设备投屏小窗（云机以外的设备）。两种模式：
 *  - 实时流（放大后，或列表上的「实时投屏」打开时）：设备端 scrcpy 编码 H.264 → WebSocket → WebCodecs 解码到 canvas，
 *    触摸/按键走同一条 WebSocket 直接注入设备，延迟几十毫秒、30 帧/秒；
 *  - 截图（默认，省设备和带宽）：后端 adb 截图轮询（约 2 帧/秒），操作走 adb input。
 * 实时流启动失败（设备不支持、数量达上限等）时自动退回截图并提示原因。
 */
import { computed, nextTick, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue';

import { useAccessStore } from '@vben/stores';

import { ElMessage, useZIndex } from 'element-plus';
import ElFocusTrap from 'element-plus/es/components/focus-trap/index.mjs';

import { emitErrorSolve, openErrorSolve } from '#/components/AiSolve/error-solve-bus';
import SimulateCameraQrWithLogo from '#/components/Scrcpy/WebAdb/components/SimulateCameraQrWithLogo.vue';

import DeviceUpload from './DeviceUpload.vue';
import { toolsPost } from './tools-api';
import { powerAction, type PowerOp } from './power';
import DeviceTools from './DeviceTools.vue';

import { LiteStreamClient, webCodecsSupported } from './stream-client';

const props = withDefaults(
  defineProps<{
    device: Record<string, any>;
    widthLarge?: number | string;
    /** 列表上的「实时投屏」开关：打开时小窗也用实时流 */
    realtime?: boolean;
    widthSmall?: number | string;
    /** 挂载后在设备浏览器里自动打开这个地址一次（网络检测用） */
    autoUrl?: string;
    /** 只读共享设备：只允许看投屏/截图，禁止输入控制 */
    readonly?: boolean;
    /** 一挂载就打开大窗，且不显示小卡片（给账号页、调度中心等「点设备弹出大屏」的入口用） */
    startLarge?: boolean;
    /** 内嵌模式：大窗放进指定容器而不是 fixed 浮在页面右侧（矩阵总览详情栏用，避免遮挡设备卡片） */
    embedded?: boolean;
    teleportTo?: string;
  }>(),
  { widthLarge: 360, widthSmall: 134, realtime: false, autoUrl: '', startLarge: false, embedded: false, teleportTo: 'body' },
);
const largeTeleportTarget = computed(() => (props.embedded ? props.teleportTo || 'body' : 'body'));
const emit = defineEmits<{ (e: 'large-close'): void }>();

const accessStore = useAccessStore();
const deviceId = computed(() => props.device.deviceId ?? props.device.id);
const title = computed(() => {
  const d = { ...props.device._slot, ...props.device } as Record<string, any>;
  const dev = d.device ?? {};
  return (
    d.deviceAliases || dev.deviceAliases || d.deviceIp || dev.deviceIp || d.ip ||
    d.phoneModel || d.deviceCode || String(deviceId.value)
  );
});
// 本机 USB 真机的状态由后端实时同步，离线就不取画面；ARM 服务器上的设备状态是导入的快照（Lite 不再同步），不据此拦截，直接尝试连接
const isLocalUsb = computed(() => String(props.device.chipCode || props.device._slot?.chipCode || '').toUpperCase() === 'USB');
const isShared = computed(() => !!(props.device.shared || props.device._slot?.shared));
const isReadonly = computed(() => !!(props.readonly || props.device.readonly || props.device._slot?.readonly));
// 没绑定设备的账号设备 ID 是占位符 '-'：不能拿它去请求截图/投屏接口（会 400 并在后端刷 ERROR）
const validId = computed(() => /^\d+$/.test(String(deviceId.value ?? '')));
const online = computed(
  () => validId.value && (!(isLocalUsb.value || isShared.value) || String(props.device.deviceStatus ?? 'ONLINE').toUpperCase() === 'ONLINE'),
);

/** 大窗：浮在页面右侧的独立面板（不再把小窗在列表里拉长）；屏幕区域按可用高度自适应 */
const large = ref(!!props.startLarge);
// 大窗 Teleport 到 body：抽屉/对话框里点「放大」时抽屉层级在 2000+，固定 1990 会被抽屉盖住看不到。
// 每次打开时取 Element Plus 的全局递增层级，既能盖住当前抽屉，后续打开的消息/对话框仍在它上方。
const { nextZIndex } = useZIndex();
const largeZ = ref(0);
const hostRef = ref<HTMLElement | null>(null); // 大窗里放屏幕的位置
const hostEl = ref<HTMLElement | null>(null); // 屏幕当前所在位置：null = 小窗里
const width = computed(() => Number(props.widthSmall));
const imgSrc = ref('');
const nativeW = ref(0);
const nativeH = ref(0);
const error = ref('');
const streamIssue = ref('');
const fps = ref(0);
const imgRef = ref<HTMLImageElement | null>(null);
const rootRef = ref<HTMLElement | null>(null);
const text = ref('');

// ---- 实时流 ----
const KEYCODES: Record<string, number> = { BACK: 4, HOME: 3, RECENTS: 187, POWER: 26, VOLUME_UP: 24, VOLUME_DOWN: 25 };
/** 电脑键盘上的编辑键 → Android 键码（名字同时是后端 /input 接口认的按键名） */
const EDIT_KEYS: Record<string, [string, number]> = {
  ArrowDown: ['DPAD_DOWN', 20], ArrowLeft: ['DPAD_LEFT', 21], ArrowRight: ['DPAD_RIGHT', 22], ArrowUp: ['DPAD_UP', 19],
  Backspace: ['DEL', 67], Delete: ['FORWARD_DEL', 112], End: ['MOVE_END', 123], Enter: ['ENTER', 66], Home: ['MOVE_HOME', 122],
  PageDown: ['PAGE_DOWN', 93], PageUp: ['PAGE_UP', 92], Tab: ['TAB', 61],
};
const canvasRef = ref<HTMLCanvasElement | null>(null);
const streamState = ref<'connecting' | 'failed' | 'live' | 'off'>('off');
const streamFailed = ref(false); // 失败后保持截图模式，直到用户重新放大
const isVisible = ref(true);
const docHidden = ref(typeof document === 'undefined' ? false : document.hidden);
const streaming = computed(() => streamState.value === 'live');
const wantStream = computed(
  () =>
    webCodecsSupported() && !streamFailed.value && online.value && (isVisible.value || large.value) && !docHidden.value &&
    (large.value || props.realtime),
);
// 大窗按屏幕像素密度选：高分屏（Mac Retina 等）直接用设备原生分辨率（最高 1920），否则 1280；小窗 480/15fps
const streamProfile = computed(() => (large.value ? { fps: 30, size: (window.devicePixelRatio || 1) >= 1.5 ? 1920 : 1280 } : { fps: 15, size: 480 }));
let client: LiteStreamClient | null = null;
let streamGen = 0;
let retry = 0;
let lastProjectionNotify = '';

async function startStream() {
  stopStream();
  if (!validId.value) return;
  const gen = ++streamGen;
  const c = canvasRef.value;
  if (!c) return;
  const prof = streamProfile.value;
  client = new LiteStreamClient({
    canvas: c,
    getTicket: async () => {
      const r = await fetch(`${base()}/stream-ticket?size=${prof.size}&fps=${prof.fps}`, { headers: authHeaders(), method: 'POST' });
      const j = await r.json().catch(() => ({}));
      if (!r.ok || j.code !== 200) throw new Error(j.msg || '无法开始实时投屏');
      return j;
    },
    onFps: (n) => { if (gen === streamGen) fps.value = n; },
    onSize: (w, h) => { if (gen === streamGen) { nativeW.value = w; nativeH.value = h; } },
    onState: (state, message) => {
      if (gen !== streamGen) return;
      if (state === 'live') {
        streamState.value = 'live';
        error.value = '';
        streamIssue.value = '';
        lastProjectionNotify = '';
        retry = 0;
      } else if (state === 'connecting') {
        streamState.value = 'connecting';
      } else if (state === 'failed') {
        streamState.value = 'off';
        streamFailed.value = true;
        const reason = message || '未知原因';
        streamIssue.value = `实时投屏失败：${reason}，已改用截图`;
        ElMessage.warning(`实时投屏不可用，已改用截图：${reason}`);
        notifyProjectionError(`实时投屏失败：${reason}`);
      } else {
        // 流被对端结束：还想看的话稍后自动重连几次
        streamState.value = 'off';
        if (wantStream.value && retry < 3) {
          retry += 1;
          setTimeout(() => { if (gen === streamGen && wantStream.value) void startStream(); }, 1000);
        }
      }
    },
  });
  void client.start();
}

function stopStream() {
  streamGen += 1;
  client?.stop();
  client = null;
  streamState.value = 'off';
}

watch([wantStream, streamProfile], () => {
  if (wantStream.value) void startStream();
  else stopStream();
});
watch(large, async (v) => {
  if (!v && props.startLarge) emit('large-close');
  if (!v) { dragX.value = 0; dragY.value = 0; }
  if (v) {
    largeZ.value = nextZIndex();
    streamFailed.value = false;
    await nextTick();                // 等大窗渲染出来，再把屏幕「搬」过去（画布不重建，画面不闪）
    hostEl.value = hostRef.value;
    focusCapture();
  } else {
    hostEl.value = null;
  }
}, { immediate: true });
const overlayRef = ref<HTMLElement | null>(null);
const uploadOpen = ref(false);
function openUpload() {
  if (isReadonly.value) {
    ElMessage.warning('该共享设备为只读，只能查看投屏');
    return;
  }
  if (isShared.value) {
    ElMessage.warning('共享设备仅支持查看、执行任务和投屏控制');
    return;
  }
  uploadOpen.value = true;
}
async function cardPower(op: PowerOp) {
  if (isReadonly.value) {
    ElMessage.warning('该共享设备为只读，只能查看投屏');
    return;
  }
  if (isShared.value) {
    ElMessage.warning('共享设备仅支持查看、执行任务和投屏控制');
    return;
  }
  await powerAction(deviceId.value, op, isLocalUsb.value, String(title.value));
}
/** 勾选设备：矩阵页的「执行任务」等批量操作读取 device.check（与云机卡片的勾选一致） */
function setCheck(v: unknown) {
  props.device.check = !!v;
}
/** 大窗拖动：按住标题栏移动（用 transform 平移，不改布局；松手后位置保留，关闭大窗时复位） */
const dragX = ref(0);
const dragY = ref(0);
let dragStart: null | { x: number; y: number; ox: number; oy: number; rect: DOMRect } = null;
function onHeadPointerDown(e: PointerEvent) {
  if (e.button !== 0 || (e.target as HTMLElement).closest('button')) return;
  const el = overlayRef.value;
  if (!el) return;
  dragStart = { x: e.clientX, y: e.clientY, ox: dragX.value, oy: dragY.value, rect: el.getBoundingClientRect() };
  (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
  e.preventDefault();
}
function onHeadPointerMove(e: PointerEvent) {
  if (!dragStart) return;
  const { rect } = dragStart;
  // 标题栏至少留一截在窗口里，避免拖丢
  const dx = Math.min(Math.max(e.clientX - dragStart.x, 80 - rect.right), window.innerWidth - 80 - rect.left);
  const dy = Math.min(Math.max(e.clientY - dragStart.y, -rect.top), window.innerHeight - 40 - rect.top);
  dragX.value = dragStart.ox + dx;
  dragY.value = dragStart.oy + dy;
}
function onHeadPointerUp() {
  dragStart = null;
}

// ---- 手机扫码观看 ----
const shareUrl = ref('');
const shareBusy = ref(false);
const shareControl = ref(true); // 允许手机操作设备
const shareErr = ref('');
async function openShare() {
  shareBusy.value = true;
  shareErr.value = '';
  try {
    const r = await fetch(`${base()}/share?control=${shareControl.value}`, { method: 'POST', headers: authHeaders() });
    const j = await r.json().catch(() => ({}));
    if (j.code !== 200) throw new Error(j.msg || '生成失败');
    shareUrl.value = j.url;
  } catch (error_: any) {
    shareErr.value = error_?.message || '生成失败';
    shareUrl.value = '';
  } finally {
    shareBusy.value = false;
  }
}
async function closeShare() {
  shareUrl.value = '';
  shareErr.value = '';
  await fetch('/social/lite/lan/stop', { method: 'POST', headers: authHeaders() }).catch(() => {});
  ElMessage.success('已关闭局域网共享，之前的二维码全部失效');
}
const winH = ref(typeof window === 'undefined' ? 900 : window.innerHeight);
const winW = ref(typeof window === 'undefined' ? 1440 : window.innerWidth);
const onResize = () => { winH.value = window.innerHeight; winW.value = window.innerWidth; };
/** 大窗宽度 = 屏幕宽（按可用高度和宽高比算）+ 侧栏 + 内边距；这样面板刚好包住内容，不会在两侧留大片空白 */
const NAV_H_LARGE = 44; // 大窗里底部导航条高度（px）
// 大窗比例只取「打开后第一次拿到的画面比例」：打开系统设置等界面时设备会横屏/比例突变，
// 窗口不能跟着变（会被撑大），横屏画面在窗口里等比缩放（object-fit: contain）显示
const lockedRatio = ref(0);
watch([nativeW, nativeH, large], () => {
  if (!large.value) { lockedRatio.value = 0; return; }
  if (!lockedRatio.value && nativeW.value && nativeH.value) lockedRatio.value = nativeW.value / nativeH.value;
}, { immediate: true });
const hostWidth = computed(() => {
  // 宽高比限制在合理范围，宽度再不超过浏览器窗口
  const raw = lockedRatio.value || 9 / 19.5;
  const ratio = Math.min(2.4, Math.max(0.3, raw));
  const screenH = winH.value - 64 - 20 - 26 - 36 - NAV_H_LARGE;
  const maxW = Math.max(200, winW.value - 132 - 14 - 28 - 32);
  return Math.max(200, Math.min(maxW, Math.floor(screenH * ratio)));
});
const largeWidth = computed(() => Math.max(380, hostWidth.value + 132 + 14 + 28));
/** 连接超过 4 秒还没出画面时，提示可能是首次使用在下载组件 */
const slowConnect = ref(false);
let slowTimer: ReturnType<typeof setTimeout> | undefined;
watch(streamState, (st) => {
  clearTimeout(slowTimer);
  slowConnect.value = false;
  if (st === 'connecting') slowTimer = setTimeout(() => { slowConnect.value = true; }, 4000);
});
const captureRef = ref<HTMLTextAreaElement | null>(null);
const focusCapture = () => captureRef.value?.focus({ preventScroll: true });
let composing = false;

/** 电脑键盘 → 设备：编辑键直接发键码；可打印字符和输入法选出来的文字由隐藏输入框收集后粘贴进设备 */
function onCaptureKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape') { large.value = false; return; }
  if (e.metaKey || e.ctrlKey) { onKeydown(e); return; } // Cmd/Ctrl+C、V 另有处理
  if (isReadonly.value) return;
  if (composing || e.isComposing || e.key === 'Process') return; // 输入法组词中：交给输入法，提交后再发
  const k = EDIT_KEYS[e.key];
  if (k) {
    e.preventDefault();
    if (streaming.value && client?.sendKey(k[1])) return;
    send({ type: 'key', key: k[0] });
  }
}

let typeBuf = '';
let typeBusy = false;
/** 文字按顺序发送；发送期间新敲的字符先攒起来，一起发，保证顺序且不会一个字符一个请求 */
async function flushTyped() {
  if (isReadonly.value) { typeBuf = ''; return; }
  if (typeBusy) return;
  typeBusy = true;
  try {
    while (typeBuf) {
      const chunk = typeBuf.slice(0, 1000);
      typeBuf = typeBuf.slice(chunk.length);
      if (streaming.value && client?.sendText(chunk)) { await new Promise((r) => setTimeout(r, 15)); continue; }
      const j = await clipboardCall({ method: 'POST', body: JSON.stringify({ text: chunk, paste: true }) });
      if (j.code !== 200) { ElMessage.warning(j.msg || '输入失败'); typeBuf = ''; }
    }
  } finally {
    typeBusy = false;
  }
}
function onCaptureInput(e: Event) {
  const el = e.target as HTMLTextAreaElement;
  if (composing || (e as InputEvent).isComposing) return;
  const t = el.value;
  el.value = '';
  if (!t) return;
  if (isReadonly.value) return;
  typeBuf += t;
  void flushTyped();
}
function onCompositionEnd(e: CompositionEvent) {
  composing = false;
  onCaptureInput(e as unknown as Event);
}
/** 点大窗里的按钮/空白后，把键盘焦点还给输入口（侧栏的文字框除外） */
function onOverlayClick(e: MouseEvent) {
  const t = e.target as HTMLElement;
  if (t?.tagName === 'TEXTAREA' || t?.tagName === 'INPUT') return;
  if (t?.closest?.('.dt')) return; // 侧栏的设备功能按钮会弹出对话框/抽屉，不要把焦点抢回键盘输入口
  setTimeout(focusCapture, 0);
}
function onOverlayKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape') { large.value = false; return; }
  if ((e.target as HTMLElement)?.tagName === 'TEXTAREA' && e.target !== captureRef.value) return; // 侧栏的文字框自己处理
  if (e.target !== captureRef.value) onKeydown(e);
}
const onVisibility = () => { docHidden.value = document.hidden; };

let stopped = false;
let visible = true;
let observer: IntersectionObserver | undefined;
let lastUrl = '';
let wake: (() => void) | null = null;

const sleep = (ms: number) =>
  new Promise<void>((resolve) => {
    const t = setTimeout(() => {
      wake = null;
      resolve();
    }, ms);
    wake = () => {
      clearTimeout(t);
      wake = null;
      resolve();
    };
  });

function authHeaders(): Record<string, string> {
  const t = accessStore.accessToken;
  return t ? { Authorization: t.startsWith('Bearer ') ? t : `Bearer ${t}` } : {};
}

const base = () => `/social/lite/device/${deviceId.value}`;

function currentPagePath() {
  try {
    const hash = window.location.hash || '';
    if (hash) return hash.replace(/^#/, '').split('?')[0] || '/';
    return window.location.pathname || '/';
  } catch {
    return '';
  }
}

function projectionContext(message: string) {
  const d = props.device as Record<string, any>;
  return {
    apiPath: `${base()}/stream-ticket`,
    message,
    method: 'POST',
    pagePath: currentPagePath(),
    pageTitle: typeof document === 'undefined' ? '' : document.title,
    params: {
      deviceId: deviceId.value,
      deviceIp: d.deviceIp || d.ip,
      deviceName: String(title.value),
      mode: large.value ? 'large' : 'small',
      online: online.value,
      serial: d.deviceCode || d.serial,
      streamFailed: streamFailed.value,
      streamState: streamState.value,
    },
    time: new Date().toISOString(),
  };
}

function notifyProjectionError(message: string) {
  if (!message || message === lastProjectionNotify) return;
  lastProjectionNotify = message;
  emitErrorSolve(projectionContext(message));
}

function askAiRecoverProjection(message?: string) {
  const msg =
    message ||
    streamIssue.value ||
    (error.value ? `画面获取失败：${error.value}` : '') ||
    (online.value ? '投屏画面异常，需要恢复' : '设备离线，无法投屏');
  lastProjectionNotify = msg;
  if (!openErrorSolve(projectionContext(msg))) {
    ElMessage.warning('AI 异常处理入口尚未就绪，请稍后重试');
  }
}

async function loop() {
  let frames = 0;
  let windowStart = Date.now();
  while (!stopped) {
    if (!visible || document.hidden || !online.value || streamState.value === 'live' || streamState.value === 'connecting') {
      await sleep(600);
      continue;
    }
    try {
      const reqW = large.value ? 720 : Math.min(1080, Math.round(width.value * 2));
      const r = await fetch(`${base()}/screen?w=${reqW}&q=62&_=${Date.now()}`, { headers: authHeaders() });
      if (r.ok && (r.headers.get('content-type') || '').startsWith('image/')) {
        const blob = await r.blob();
        const url = URL.createObjectURL(blob);
        imgSrc.value = url;
        if (lastUrl) URL.revokeObjectURL(lastUrl);
        lastUrl = url;
        nativeW.value = Number(r.headers.get('x-screen-width')) || nativeW.value;
        nativeH.value = Number(r.headers.get('x-screen-height')) || nativeH.value;
        if (error.value) lastProjectionNotify = '';
        error.value = '';
        frames += 1;
        const now = Date.now();
        if (now - windowStart >= 2000) {
          fps.value = Math.round((frames * 1000) / (now - windowStart) * 10) / 10;
          frames = 0;
          windowStart = now;
        }
        await sleep(40);
      } else {
        // 业务错误：409 + JSON；登录过期时后端返回 200 + body.code=401（由全局拦截器处理，这里只提示）
        let msg = '画面获取失败';
        try {
          const j = await r.json();
          msg = j.msg || j.data || msg;
        } catch { /* 不是 JSON */ }
        error.value = String(msg);
        notifyProjectionError(`截图获取失败：${String(msg)}`);
        await sleep(2000);
      }
    } catch (error_: any) {
      error.value = '连接本机服务失败';
      notifyProjectionError('投屏画面获取失败：连接本机服务失败');
      await sleep(2000);
    }
  }
}

// ---- 操作 ----
let queue: Promise<unknown> = Promise.resolve();
function send(body: Record<string, any>) {
  if (isReadonly.value) {
    ElMessage.warning('该共享设备为只读，只能查看投屏');
    return;
  }
  queue = queue.then(async () => {
    try {
      const r = await fetch(`${base()}/input`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', ...authHeaders() },
        body: JSON.stringify(body),
      });
      const j = await r.json().catch(() => ({}));
      if (!r.ok || (j.code && j.code !== 200)) ElMessage.warning(j.msg || '操作失败');
    } catch {
      ElMessage.warning('操作失败：无法连接本机服务');
    }
    wake?.(); // 操作之后立刻取下一帧
  });
}

let down: { t: number; x: number; y: number } | null = null;
let touching = false;
let moveRaf = 0;
let lastMove: { x: number; y: number } | null = null;

function toNative(e: PointerEvent) {
  const img = imgRef.value;
  if (!img || !nativeW.value) return null;
  const rect = img.getBoundingClientRect();
  // object-fit: contain：画面在元素里居中、等比缩放，点击坐标要扣掉两侧/上下的黑边
  const ar = nativeW.value / (nativeH.value || 1);
  let dw = rect.width, dh = rect.height, ox = 0, oy = 0;
  if (dw / dh > ar) { dw = dh * ar; ox = (rect.width - dw) / 2; } else { dh = dw / ar; oy = (rect.height - dh) / 2; }
  const x = ((e.clientX - rect.left - ox) / dw) * nativeW.value;
  const y = ((e.clientY - rect.top - oy) / dh) * nativeH.value;
  return {
    x: Math.max(0, Math.min(nativeW.value - 1, Math.round(x))),
    y: Math.max(0, Math.min(nativeH.value - 1, Math.round(y))),
    px: e.clientX,
    py: e.clientY,
  };
}
/** 实时流下的坐标：视频帧坐标系 */
function frameCoords(e: PointerEvent) {
  const c = canvasRef.value;
  if (!c || !client) return null;
  const r = c.getBoundingClientRect();
  return { x: ((e.clientX - r.left) / r.width) * client.frameW, y: ((e.clientY - r.top) / r.height) * client.frameH };
}

function onDown(e: PointerEvent) {
  if (isReadonly.value) {
    ElMessage.warning('该共享设备为只读，只能查看投屏');
    return;
  }
  if (large.value) setTimeout(focusCapture, 0); // 大窗：点击屏幕后键盘输入到设备（等本次点击事件处理完再聚焦，避免抢焦点）
  else rootRef.value?.focus({ preventScroll: true }); // 小窗：让 Cmd/Ctrl+C、V 快捷键生效
  if (streaming.value && client) {
    const p = frameCoords(e);
    if (!p) return;
    (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
    touching = true;
    client.sendTouch(0, p.x, p.y);
    return;
  }
  const p = toNative(e);
  if (!p) return;
  (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
  down = { t: Date.now(), x: p.px, y: p.py };
  (down as any).nx = p.x;
  (down as any).ny = p.y;
}
function onMove(e: PointerEvent) {
  if (!touching || !client) return;
  const p = frameCoords(e);
  if (!p) return;
  lastMove = p;
  // 移动事件合并到每个动画帧发一次，避免把 WebSocket 刷爆
  if (!moveRaf) {
    moveRaf = requestAnimationFrame(() => {
      moveRaf = 0;
      if (touching && lastMove) client?.sendTouch(2, lastMove.x, lastMove.y);
    });
  }
}
function onUp(e: PointerEvent) {
  if (touching && client) {
    touching = false;
    const p = frameCoords(e) ?? lastMove;
    if (p) client.sendTouch(1, p.x, p.y);
    return;
  }
  const d = down as any;
  down = null;
  const p = toNative(e);
  if (!d || !p) return;
  const dt = Date.now() - d.t;
  const dist = Math.hypot(p.px - d.x, p.py - d.y);
  if (dist < 8) {
    send(dt > 600 ? { type: 'longpress', x: d.nx, y: d.ny } : { type: 'tap', x: d.nx, y: d.ny });
  } else {
    send({ type: 'swipe', x: d.nx, y: d.ny, x2: p.x, y2: p.y, duration: Math.max(100, Math.min(1500, dt)) });
  }
}
function onCancel(e: PointerEvent) {
  if (touching && client) {
    touching = false;
    const p = frameCoords(e) ?? lastMove;
    if (p) client.sendTouch(1, p.x, p.y);
  }
  down = null;
}
function onWheel(e: WheelEvent) {
  if (isReadonly.value) return;
  if (!streaming.value || !client || !canvasRef.value) return;
  e.preventDefault();
  const r = canvasRef.value.getBoundingClientRect();
  client.sendScroll(((e.clientX - r.left) / r.width) * client.frameW, ((e.clientY - r.top) / r.height) * client.frameH, 0, -Math.max(-1, Math.min(1, e.deltaY / 100)));
}
const key = (k: string) => {
  if (isReadonly.value) {
    ElMessage.warning('该共享设备为只读，只能查看投屏');
    return;
  }
  if (streaming.value && client && KEYCODES[k] !== undefined && client.sendKey(KEYCODES[k])) return;
  send({ type: 'key', key: k });
};

// ---- 剪贴板：设备 → 本机（复制）、本机 → 设备（粘贴）----
async function clipboardCall(init?: RequestInit) {
  const r = await fetch(`${base()}/clipboard`, {
    ...init,
    headers: { 'Content-Type': 'application/json', ...authHeaders() },
  });
  return r.json().catch(() => ({ code: r.status, msg: '服务返回了无法识别的内容' }));
}

/** 把手机剪贴板里的文字复制到本机剪贴板 */
async function copyFromDevice() {
  try {
    const j = await clipboardCall();
    if (j.code !== 200) return void ElMessage.warning(j.msg || '读取手机剪贴板失败');
    if (!j.text) return void ElMessage.info('手机剪贴板是空的（先在手机里选中文字并点「复制」）');
    await navigator.clipboard.writeText(j.text);
    ElMessage.success(`已复制到本机剪贴板（${j.text.length} 个字符）`);
  } catch (error_: any) {
    ElMessage.warning(`复制失败：${error_?.message || error_}`);
  }
}

/** 把本机剪贴板里的文字放进手机剪贴板，并在手机当前输入框粘贴 */
async function pasteToDevice(explicit?: string) {
  if (isReadonly.value) {
    ElMessage.warning('该共享设备为只读，只能查看投屏');
    return;
  }
  try {
    const t = explicit ?? (await navigator.clipboard.readText());
    if (!t) return void ElMessage.info('本机剪贴板是空的');
    const j = await clipboardCall({ method: 'POST', body: JSON.stringify({ text: t, paste: true }) });
    if (j.code !== 200) return void ElMessage.warning(j.msg || '粘贴失败');
    ElMessage.success('已粘贴到手机（请先点选手机上的输入框）');
    wake?.();
  } catch (error_: any) {
    ElMessage.warning(`粘贴失败：${error_?.message || error_}`);
  }
}

/** 点选小窗后，Cmd/Ctrl+C 从手机复制，Cmd/Ctrl+V 粘贴到手机 */
function onKeydown(e: KeyboardEvent) {
  if (!(e.metaKey || e.ctrlKey) || (e.target as HTMLElement)?.tagName === 'INPUT') return;
  if (e.key === 'c' || e.key === 'C') {
    e.preventDefault();
    void copyFromDevice();
  } else if (e.key === 'v' || e.key === 'V') {
    e.preventDefault();
    void pasteToDevice();
  }
}

/** 文字输入：走剪贴板粘贴，支持中文、空格和任意字符；手机端剪贴板服务不可用时，纯英文数字再退回 adb input */
async function sendText() {
  if (isReadonly.value) {
    ElMessage.warning('该共享设备为只读，只能查看投屏');
    return;
  }
  const t = text.value;
  if (!t) return;
  const j = await clipboardCall({ method: 'POST', body: JSON.stringify({ text: t, paste: true }) });
  if (j.code === 200) {
    text.value = '';
    wake?.();
    return;
  }
  if (/^[\w .,@-]+$/.test(t)) {
    send({ type: 'text', text: t });
    text.value = '';
    return;
  }
  ElMessage.warning(j.msg || '发送失败');
}

onMounted(() => {
  if (props.startLarge) { hostEl.value = null; void nextTick(() => { hostEl.value = hostRef.value; focusCapture(); }); }
  if (props.autoUrl) {
    toolsPost(deviceId.value, '/action', { op: 'go_url', url: props.autoUrl }).catch(() => {});
  }
  if (rootRef.value && 'IntersectionObserver' in window) {
    observer = new IntersectionObserver((entries) => {
      visible = entries.some((en) => en.isIntersecting);
      isVisible.value = visible;
      if (visible) wake?.();
    });
    observer.observe(rootRef.value);
  }
  document.addEventListener('visibilitychange', onVisibility);
  window.addEventListener('resize', onResize);
  loop();
  if (wantStream.value) void startStream();
});
// 页面被 KeepAlive 缓存（切到别的菜单）时组件不会卸载，传送到 body 的大窗、抽屉会一直留在别的页面上：离开页面就收起
onDeactivated(() => {
  large.value = false;
  uploadOpen.value = false;
});
onBeforeUnmount(() => {
  stopped = true;
  stopStream();
  clearTimeout(slowTimer);
  document.removeEventListener('visibilitychange', onVisibility);
  window.removeEventListener('resize', onResize);
  wake?.();
  observer?.disconnect();
  if (lastUrl) URL.revokeObjectURL(lastUrl);
});
</script>

<template>
  <!-- 小窗（矩阵列表里的卡片）。放大后屏幕被「搬」到下面的大窗里，这里只留一个占位 -->
  <div ref="rootRef" class="lite-screen" :class="{ 'lite-screen--ghost': startLarge }" tabindex="0" :style="{ width: `${width}px` }" @keydown="onKeydown">
    <div class="lite-screen__head">
      <el-checkbox class="lite-screen__check" :model-value="!!device.check" @click.stop @update:model-value="setCheck" />
      <span class="lite-screen__dot" :class="{ on: online && !error }" />
      <span class="lite-screen__title" :title="String(title)">{{ title }}</span>
      <div class="lite-screen__acts">
        <el-dropdown trigger="click" @command="cardPower">
          <button class="lite-screen__btn" type="button" title="电源：开机 / 重启 / 关机" aria-label="电源菜单">电源</button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="POWER_ON">开机</el-dropdown-item>
              <el-dropdown-item command="RESTART">重启</el-dropdown-item>
              <el-dropdown-item command="SHUTDOWN">关机</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <button class="lite-screen__btn" type="button" title="在大窗口中操作" @click="large = true">放大</button>
      </div>
    </div>

    <Teleport :to="hostEl || 'body'" :disabled="!hostEl">
      <!-- 手机外框：屏幕 + 底部导航条（返回 / 主页 / 最近任务），和真实手机一样在屏幕正下方 -->
      <div class="lite-phone" :class="{ 'is-large': !!hostEl }">
        <div
          class="lite-screen__view"
          :class="{ 'is-large': !!hostEl }"
          :style="hostEl ? undefined : { aspectRatio: nativeW && nativeH ? `${nativeW} / ${nativeH}` : '9 / 19.5' }"
          @pointerdown="onDown"
          @pointermove="onMove"
          @pointerup="onUp"
          @pointercancel="onCancel"
          @wheel="onWheel"
        >
          <canvas v-show="streaming" ref="canvasRef" />
          <img v-if="imgSrc" v-show="!streaming" ref="imgRef" :src="imgSrc" draggable="false" alt="" />
          <div v-if="!online" class="lite-screen__msg">
            <span>{{ validId ? '设备离线' : '未绑定设备' }}</span>
            <button
              v-if="validId"
              class="lite-screen__ai"
              type="button"
              @pointerdown.stop
              @click.stop="askAiRecoverProjection('设备离线，无法投屏')"
            >
              AI 帮助恢复
            </button>
          </div>
          <div v-else-if="error && !streaming" class="lite-screen__msg">
            <span>{{ error }}</span>
            <button
              class="lite-screen__ai"
              type="button"
              @pointerdown.stop
              @click.stop="askAiRecoverProjection()"
            >
              AI 帮助恢复
            </button>
          </div>
          <div v-else-if="!imgSrc && !streaming" class="lite-screen__msg">
            {{ streamState === 'connecting' ? '正在建立实时画面…' : '正在获取画面…' }}
          </div>
        </div>
        <nav class="lite-nav" aria-label="导航键">
          <button type="button" aria-label="返回" title="返回" @click="key('BACK')">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M16 5 7 12l9 7z" /></svg>
          </button>
          <button type="button" aria-label="主页" title="主页" @click="key('HOME')">
            <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="6.2" /></svg>
          </button>
          <button type="button" aria-label="最近任务" title="最近任务" @click="key('RECENTS')">
            <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="6" y="6" width="12" height="12" rx="2.6" /></svg>
          </button>
        </nav>
      </div>
    </Teleport>

    <div v-if="large" class="lite-screen__placeholder">
      <span>已在大窗口中打开</span>
      <button type="button" @click="large = false">收起</button>
    </div>
  </div>

  <!-- 大窗：独立面板，不遮挡设备列表，不挡操作；Esc 或右上角关闭 -->
  <Teleport :to="largeTeleportTarget">
    <ElFocusTrap
      v-if="large"
      :trapped="large && !props.embedded"
      :focus-trap-el="overlayRef ?? undefined"
      :focus-start-el="captureRef ?? 'first'"
      loop
      @release-requested="large = false"
    >
    <section
      ref="overlayRef"
      class="lite-large"
      :class="{ 'lite-large--embedded': props.embedded }"
      tabindex="-1"
      role="dialog"
      :style="{ width: `${largeWidth}px`, zIndex: largeZ || undefined, transform: dragX || dragY ? `translate(${dragX}px, ${dragY}px)` : undefined }"
      :aria-label="`${title} 大屏操作`"
      @keydown="onOverlayKeydown"
      @click="onOverlayClick"
    >
      <header
        class="lite-large__head"
        title="按住拖动可移动窗口"
        @pointerdown="onHeadPointerDown"
        @pointermove="onHeadPointerMove"
        @pointerup="onHeadPointerUp"
        @pointercancel="onHeadPointerUp"
      >
        <span class="lite-screen__dot" :class="{ on: online && !error }" />
        <strong class="lite-large__title" :title="String(title)">{{ title }}</strong>
        <span class="lite-large__chip" :class="{ live: streaming }">
          <template v-if="streaming">实时 · {{ fps || '—' }} 帧/秒</template>
          <template v-else-if="streamState === 'connecting'">正在建立实时画面…</template>
          <template v-else>截图 · {{ fps || '—' }} 帧/秒</template>
        </span>
        <button class="lite-large__close" type="button" aria-label="关闭大窗口" title="关闭（Esc）" @click="large = false">✕</button>
      </header>
      <p v-if="slowConnect && streamState === 'connecting'" class="lite-large__hint">
        首次使用实时画面需要下载并推送一个小组件（约 90KB），可能要等几十秒；期间先显示截图。
      </p>
      <div v-if="streamIssue || error" class="lite-large__recover">
        <span>{{ streamIssue || error }}</span>
        <button type="button" @click="askAiRecoverProjection()">AI 帮助恢复</button>
      </div>

      <!-- 键盘输入的接收口：点击屏幕后聚焦在这里，用户在电脑上敲的字（含输入法里的中文）由它收集后送进设备 -->
      <textarea
        ref="captureRef"
        class="lite-large__capture"
        aria-label="键盘输入到设备"
        autocomplete="off"
        autocapitalize="off"
        spellcheck="false"
        @keydown="onCaptureKeydown"
        @input="onCaptureInput"
        @compositionstart="composing = true"
        @compositionend="onCompositionEnd"
      />
      <div class="lite-large__body">
        <div
          ref="hostRef"
          class="lite-large__screen"
          :style="{ width: `${hostWidth}px` }"
        />
        <aside class="lite-large__side">
          <div class="lite-large__group">
            <button
              type="button"
              title="投屏黑屏/卡死/断开/失败时，让 CallFans AI 诊断并恢复投屏"
              @click="askAiRecoverProjection()"
            >
              AI 帮助恢复投屏
            </button>
          </div>
          <div class="lite-large__group">
            <span class="lite-large__label">按键</span>
            <button type="button" title="电源键（亮屏/息屏）" @click="key('POWER')">电源</button>
            <button type="button" @click="key('VOLUME_UP')">音量 +</button>
            <button type="button" @click="key('VOLUME_DOWN')">音量 −</button>
          </div>
          <div class="lite-large__group">
            <span class="lite-large__label">剪贴板</span>
            <button type="button" title="把手机剪贴板里的文字复制到本机（Cmd/Ctrl+C）" @click="copyFromDevice">复制手机内容</button>
            <button type="button" title="把本机剪贴板里的文字粘贴到手机（Cmd/Ctrl+V）" @click="pasteToDevice()">粘贴到手机</button>
          </div>
          <DeviceTools :device-id="deviceId" :local="isLocalUsb" :shared="isShared" :readonly="isReadonly" :title="String(title)" @upload="openUpload" />
          <div class="lite-large__group">
            <span class="lite-large__label">手机观看</span>
            <button type="button" :disabled="shareBusy" @click="openShare">手机扫码观看</button>
            <p v-if="shareErr" class="lite-large__err">{{ shareErr }}</p>
          </div>
          <p class="lite-large__tip">点击屏幕后，可直接用键盘输入（支持中文输入法）；退格、回车、方向键也会发给设备。</p>
          <form class="lite-large__group lite-large__text" @submit.prevent="sendText">
            <span class="lite-large__label">输入文字</span>
            <textarea v-model="text" rows="3" maxlength="200" :disabled="isReadonly" placeholder="支持中文，点选手机输入框后发送" @keydown.enter.exact.prevent="sendText" />
            <button type="submit" :disabled="isReadonly">发送到手机</button>
          </form>
        </aside>
      </div>
      <div v-if="shareUrl" class="lite-share" role="dialog" aria-label="手机扫码观看">
        <strong>用手机扫码，查看{{ shareControl ? '并操作' : '' }}这台设备</strong>
        <SimulateCameraQrWithLogo :qr-code-data="shareUrl" :width="190" :height="190" />
        <label class="lite-share__opt">
          <input v-model="shareControl" type="checkbox" @change="openShare" />
          允许手机操作设备（点击、滑动、返回/主页/任务键）
        </label>
        <p>手机需要和这台电脑连在<b>同一个 Wi-Fi</b>。{{ shareControl ? '扫码的人可以操作这台设备，请只给信任的人。' : '仅观看，不能操作。' }}链接 1 小时后失效。链接是 HTTPS（自签证书）：手机首次打开会提示「证书不受信任」，请点「高级 → 继续访问」（iPhone：显示详细信息 → 访问此网站）。信任后用硬件解码，画面更清晰；若浏览器仍不支持，自动改用软解或截图。</p>
        <code>{{ shareUrl }}</code>
        <div class="lite-share__btns">
          <button type="button" @click="shareUrl = ''">完成</button>
          <button type="button" @click="closeShare">关闭共享</button>
        </div>
      </div>
    </section>
    </ElFocusTrap>
  </Teleport>
  <DeviceUpload v-model="uploadOpen" :device-id="deviceId" :title="`${title} · 文件上传`" />
</template>

<style scoped>
/* ---------- 小窗 ---------- */
.lite-screen {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 6px;
  border: 1px solid var(--el-border-color-light, #e4e7ed);
  border-radius: 8px;
  background: var(--el-bg-color, #fff);
  user-select: none;
}
.lite-screen__head {
  flex-wrap: wrap;
  display: flex;
  align-items: center;
  gap: 6px;
  min-height: 22px;
  font-size: 12px;
}
.lite-screen__dot {
  flex: none;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #9ca3af;
}
.lite-screen__dot.on {
  background: #22c55e;
}
.lite-screen__check {
  flex: none;
  height: auto;
  margin-right: 0;
}
.lite-screen__check :deep(.el-checkbox__inner) {
  width: 14px;
  height: 14px;
}
.lite-screen__title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.lite-phone {
  display: flex;
  flex-direction: column;
  width: 100%;
  overflow: hidden;
  border-radius: 8px;
  background: #0b0b0c;
  box-shadow: 0 0 0 1px rgb(0 0 0 / 22%);
}
.lite-phone.is-large {
  height: 100%;
  border-radius: 14px;
  box-shadow: 0 0 0 1px rgb(0 0 0 / 28%), 0 10px 32px rgb(0 0 0 / 26%);
}
/* 底部导航条：三键导航，和真实安卓手机一样（◁ ○ □） */
.lite-nav {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: space-evenly;
  height: 26px;
  background: #0b0b0c;
}
.lite-phone.is-large .lite-nav {
  height: 44px;
}
.lite-screen .lite-nav button,
.lite-phone .lite-nav button {
  display: grid;
  place-items: center;
  width: 34px;
  height: 100%;
  padding: 0;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: #d9dce4;
  cursor: pointer;
}
.lite-phone.is-large .lite-nav button {
  width: 64px;
}
.lite-nav button svg {
  width: 16px;
  height: 16px;
  fill: currentcolor;
}
.lite-nav button svg circle,
.lite-nav button svg rect {
  fill: none;
  stroke: currentcolor;
  stroke-width: 2.2;
}
.lite-phone.is-large .lite-nav button svg {
  width: 22px;
  height: 22px;
}
.lite-phone .lite-nav button:hover {
  background: rgb(255 255 255 / 12%);
  color: #fff;
  border-color: transparent;
}
.lite-phone .lite-nav button:active {
  background: rgb(255 255 255 / 22%);
}
.lite-phone .lite-nav button:focus-visible {
  outline: 2px solid #8ab4ff;
  outline-offset: -2px;
}
.lite-screen__view {
  position: relative;
  width: 100%;
  overflow: hidden;
  border-radius: 0;
  background: #111;
  touch-action: none;
  cursor: pointer;
}
.lite-screen__view img,
.lite-screen__view canvas {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
  pointer-events: none;
}
.lite-screen__view.is-large {
  /* 大窗里：占满手机外框里除导航条以外的高度 */
  flex: 1;
  min-height: 0;
  width: 100%;
}
.lite-screen__msg {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  padding: 8px;
  color: #cbd5e1;
  font-size: 12px;
  text-align: center;
  background: rgb(0 0 0 / 55%);
}
.lite-screen__msg {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
}
.lite-screen__ai {
  border-color: #409eff !important;
  color: #409eff !important;
}
.lite-large__recover {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 10px;
  border-radius: 8px;
  background: rgb(245 158 11 / 14%);
  color: #92400e;
  font-size: 12px;
  line-height: 1.5;
}
.lite-screen__placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  aspect-ratio: 9 / 19.5;
  border: 1px dashed var(--el-border-color, #dcdfe6);
  border-radius: 6px;
  color: var(--el-text-color-secondary, #909399);
  font-size: 12px;
  text-align: center;
}
.lite-screen__btn {
  flex: 1;
  white-space: nowrap;
}
.lite-screen__acts {
  display: flex;
  gap: 4px;
  width: 100%;
}
.lite-screen__acts :deep(.el-dropdown) {
  display: flex;
  flex: 1;
}
.lite-screen__acts .lite-screen__btn {
  width: 100%;
}
.lite-screen button,
.lite-large button {
  padding: 3px 8px;
  border: 1px solid var(--el-border-color, #dcdfe6);
  border-radius: 6px;
  background: var(--el-fill-color-blank, #fff);
  color: var(--el-text-color-primary, #303133);
  font-size: 12px;
  cursor: pointer;
}
.lite-screen button:hover,
.lite-large button:hover {
  border-color: var(--el-color-primary, #409eff);
  color: var(--el-color-primary, #409eff);
}
.lite-screen button:focus-visible,
.lite-large button:focus-visible,
.lite-large textarea:focus-visible {
  outline: 2px solid var(--el-color-primary, #409eff);
  outline-offset: 1px;
}

/* 只开大窗的入口：小卡片不占位、不可见 */
.lite-screen--ghost {
  position: fixed;
  width: 0 !important;
  height: 0;
  overflow: hidden;
  pointer-events: none;
  opacity: 0;
}

/* ---------- 大窗 ---------- */
.lite-large {
  position: fixed;
  top: 64px;
  right: 20px;
  bottom: 20px;
  /* 必须低于 Element Plus 弹层（起始 2000）：否则「打开网址」等对话框/输入框会被大窗盖住，输入不了 */
  z-index: 1990;
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-width: calc(100vw - 40px);
  padding: 12px 14px 14px;
  border: 1px solid rgb(255 255 255 / 55%);
  border-radius: 16px;
  background: color-mix(in srgb, var(--el-bg-color, #fff) 97%, #eef2ff);
  box-shadow: 0 18px 60px rgb(30 41 90 / 28%);
  /* 不用 backdrop-filter：面板里有 30 帧/秒刷新的视频，毛玻璃每帧都要重新合成，会拖慢操作 */
  user-select: none;
  outline: none;
}
.lite-large__head {
  cursor: move;
  touch-action: none;
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 28px;
}
.lite-large__title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  font-size: 14px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.lite-large__chip {
  flex: none;
  padding: 2px 10px;
  border-radius: 999px;
  background: var(--el-fill-color, #f0f2f5);
  color: var(--el-text-color-secondary, #606266);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.lite-large__chip.live {
  background: rgb(34 197 94 / 16%);
  color: #15803d;
}
.lite-large button.lite-large__close {
  flex: none;
  width: 28px;
  height: 28px;
  padding: 0;
  border-color: transparent;
  background: transparent;
  font-size: 14px;
  line-height: 1;
}
.lite-large__hint {
  margin: 0;
  padding: 6px 10px;
  border-radius: 8px;
  background: rgb(245 158 11 / 14%);
  color: #92400e;
  font-size: 12px;
  line-height: 1.5;
}
.lite-large__body {
  display: flex;
  flex: 1;
  gap: 14px;
  min-height: 0;
}
.lite-large__screen {
  /* 高度撑满面板，宽度按屏幕宽高比算出来，面板因此刚好包住屏幕和侧栏 */
  flex: none;
  height: 100%;
  min-height: 0;
}
.lite-large__side {
  display: flex;
  flex: none;
  flex-direction: column;
  gap: 14px;
  width: 132px;
  overflow-y: auto;
}
.lite-large__group {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.lite-large__label {
  color: var(--el-text-color-secondary, #909399);
  font-size: 12px;
}
.lite-large__group button {
  padding: 7px 8px;
  text-align: center;
}
.lite-large__text textarea {
  width: 100%;
  box-sizing: border-box;
  padding: 6px 8px;
  border: 1px solid var(--el-border-color, #dcdfe6);
  border-radius: 6px;
  background: var(--el-fill-color-blank, #fff);
  color: var(--el-text-color-primary, #303133);
  font: inherit;
  font-size: 12px;
  resize: none;
  user-select: text;
}
.lite-large__capture {
  /* 隐藏的输入口：不可见，但必须可聚焦（输入法的候选框会跟着它的位置，所以放在屏幕区域内） */
  position: absolute;
  top: 60px;
  left: 24px;
  width: 1px;
  height: 1px;
  padding: 0;
  border: 0;
  opacity: 0;
  resize: none;
  pointer-events: none;
}
.lite-large__tip {
  margin: 0;
  color: var(--el-text-color-secondary, #909399);
  font-size: 11px;
  line-height: 1.5;
}
.lite-large__err { margin: 0; color: #b91c1c; font-size: 11px; line-height: 1.5; }
.lite-share {
  position: absolute;
  inset: 0;
  z-index: 5;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 20px;
  border-radius: 16px;
  background: color-mix(in srgb, var(--el-bg-color, #fff) 94%, transparent);
  text-align: center;
  user-select: text;
}
.lite-share p { margin: 0; max-width: 320px; color: var(--el-text-color-secondary, #606266); font-size: 12px; line-height: 1.6; }
.lite-share code { max-width: 320px; font-size: 11px; word-break: break-all; color: var(--el-text-color-secondary, #909399); }
.lite-share__btns { display: flex; gap: 8px; }
.lite-share__opt { display: flex; align-items: center; gap: 6px; font-size: 12px; cursor: pointer; }
/* 内嵌模式：放在矩阵总览详情栏里，不再 fixed 浮层遮挡左侧设备卡片 */
.lite-large--embedded {
  position: relative !important;
  inset: auto !important;
  z-index: 1 !important;
  width: 100% !important;
  max-width: 100%;
  max-height: none;
  padding: 8px;
  gap: 8px;
  overflow: visible;
  border: 1px solid var(--el-border-color-lighter, #ebeef5);
  border-radius: var(--el-border-radius-base, 8px);
  background: var(--el-fill-color-lighter, #fafafa);
  box-shadow: none;
  animation: none;
  user-select: auto;
}
.lite-large--embedded .lite-large__head {
  cursor: default;
}
.lite-large--embedded .lite-large__body {
  flex-direction: column;
  align-items: center;
  gap: 8px;
}
.lite-large--embedded .lite-large__screen {
  width: 100% !important;
  max-width: 280px;
  height: auto;
}
.lite-large--embedded .lite-phone.is-large {
  width: 100%;
  height: auto;
}
.lite-large--embedded .lite-screen__view.is-large {
  flex: none;
  width: 100%;
  min-height: 0;
  aspect-ratio: 9 / 19.5;
}
.lite-large--embedded .lite-large__side {
  flex-direction: row;
  flex-wrap: wrap;
  gap: 8px;
  width: 100%;
  overflow: visible;
}
.lite-large--embedded .lite-large__group {
  flex: 1 1 120px;
}
.lite-large--embedded .lite-large__tip {
  flex-basis: 100%;
}
@media (max-width: 900px) {
  .lite-large__side {
    display: none;
  }
  .lite-large--embedded .lite-large__side {
    display: flex;
  }
}
@media (prefers-reduced-motion: no-preference) {
  .lite-large {
    animation: lite-large-in 160ms ease-out;
  }
}
@keyframes lite-large-in {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
}
</style>
