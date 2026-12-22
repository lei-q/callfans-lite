<script setup>
import {
  computed,
  getCurrentInstance,
  markRaw,
  onActivated,
  onBeforeUnmount,
  onMounted,
  ref,
  toRef,
  watch,
} from 'vue';
import { useI18n } from 'vue-i18n';

import { useUserStore } from '@vben/stores';

import {
  Float32PcmPlayer,
  Float32PlanerPcmPlayer,
  Int16PcmPlayer,
} from '@yume-chan/pcm-player';
import {
  AndroidKeyCode,
  AndroidKeyEventAction,
  AndroidMotionEventAction,
  h264ParseConfiguration,
  h265ParseConfiguration,
  ScrcpyAudioCodec,
  ScrcpyPointerId,
  ScrcpyVideoCodecId,
} from '@yume-chan/scrcpy';
import {
  BitmapVideoFrameRenderer,
  WebCodecsVideoDecoder,
} from '@yume-chan/scrcpy-decoder-webcodecs';
import { WritableStream } from '@yume-chan/stream-extra';
import axios from 'axios';
import { ElMessage } from 'element-plus';

import { openErrorSolve } from '#/components/AiSolve/error-solve-bus';

import FileManagerDrawer from '#/components/WebAdb/FileManagerDrawer.vue';
import RenderContainer from '#/components/WebAdb/RenderContainer/index.vue';
import {
  MOUSE_EVENT_BUTTON_TO_ANDROID_BUTTON,
  useScrcpyDevice,
} from '#/components/WebAdb/useScrcpyDevice';
import {
  extractAvcDecoderConfigFromFrame,
  wsHeartbeat,
  wsScreenshot,
  wsSetClipboard,
} from '#/components/WebAdb/utils/utils.js';
import { useScrcpyStore } from '#/store/scrcpy';
import { checkDevicePowerStatus } from '#/utils/device-power-status';
import {
  consumeDeviceAutoUrl,
  PENDING_AUTO_URL_EVENT,
  PENDING_AUTO_URL_STORAGE_KEY,
} from '#/utils/pending-auto-url';
import {
  AacDecodeStream,
  OpusDecodeStream,
} from '#/utils/scrcpy/audio-decode-stream.js';
import { trailingThrottle } from '#/utils/throttle';
import { clamp } from '#/utils/webadb';

import { isAdbConnectFailure, isRecoverableError } from './protocol';
import {
  adjustPositionForRotation,
  base64ToUint8Array,
  buildContainerStyle,
  calcDisplayWidth,
  isConfigurationData,
  parseAudioStreamPacket,
  parseVideoStreamPacket,
  preventEventDefaults,
  safeDisposeDecoderInstance,
  sendWsMessage,
  setRendererStyle,
} from './utils/helpers.js';

// Props
const props = defineProps({
  device: {
    type: Object,
    default: () => ({}),
    required: true,
  },
  embedded: {
    type: Boolean,
    default: false,
  },
  largeScreen: {
    type: Boolean,
    default: false,
  },
  autoGoUrl: {
    type: Boolean,
    default: false,
  },
  realTimeScrcpy: {
    type: Boolean,
    default: true,
  },
});
// Emit
const emit = defineEmits([
  'connection-state',
  'messageSent',
  'aspect-ratio-change',
  'spectatingChange',
]);

/** 网络检测（autoGoUrl）投屏连上后自动打开的地址 */
const AUTO_GO_URL = 'https://ping0.cc/';
const userStore = useUserStore();
// 国际化
const { t } = useI18n();

const scrcpyStore = useScrcpyStore();

// 实例
const vm = getCurrentInstance();
const renderRef = ref(null);

// 状态（全部从 data 转为 ref / reactive）
const connectionState = ref('disconnected');
/**
 * power-status 实时电源状态（OFFLINE / STOPPING / STARTING / ONLINE）。
 * deviceStatus 可能是过期缓存，这里单独保存后端实时值用于加载态文案；
 * 接口异常降级时重置为空串，UI 回退到原有 deviceStatus 逻辑。
 */
const powerUiState = ref('');
/** power-status 开机超时（powerState=STARTING 且 overtime=true） */
const powerOvertime = ref(false);
/** status 接口请求失败（进入 catch），需提示用户强制刷新设备 */
const statusFetchFailed = ref(false);
/**
 * ADB 链路建立失败（0x07 返回 ECONNREFUSED 等）。
 * 属于终态：展示「ADB连接失败」并停止自动重试，重连不会自愈。
 */
const adbConnectFailed = ref(false);
const lastKeyframe = ref(0n);
const width = ref(0);
const height = ref(0);
const decoder = ref(null);
const rotation = ref(0);
const aspectRatio = ref(null);
const deviceRealWidth = ref(0);
const deviceRealHeight = ref(0);
const openInput = ref(false);
const containerStyle = ref({});
const windowHeight = ref(window.innerHeight);
const windowWidth = ref(window.innerWidth);
const lastClipboardContent = ref('');
const isDestroyed = ref(false);
const messageQueue = ref([]);
const videoRenderer = ref(null);
const isSnapshot = ref(false);
let snapshotFrameRendered = false; // 跟踪截图帧是否已成功渲染
const metadata = ref({ codec: ScrcpyVideoCodecId.H264 });
const videoStream = ref(null);
const videoStreamController = ref(null);
const videoStreamClosed = ref(false);
const wsReconnectTimer = ref(null);
const isStreamActive = ref(false);
const isDecoderReady = ref(false);
const abortController = new AbortController();
/**
 * scrcpy HTTP 接口响应超时。
 * 后端网关兜底为 120s，但浏览器 HTTP/1.1 每个同源仅 6 个 TCP 连接槽，
 * 且这些槽与业务 API 共用；若请求挂满 120s，整页请求都会被阻塞在队列里。
 * 故前端取 15s：该接口正常耗时在秒级以内，超时即认为链路不健康，
 * 直接结束本次建连（按业务要求不自动重试）。
 */
const SCRCPY_HTTP_TIMEOUT = 15_000;
/** 当前 pending 的 scrcpy HTTP 请求控制器，新请求会抢占旧请求 */
let scrcpyHttpAbort = null;
const audioPlayer = ref(null);
const audioCodec = ref('RAW');
const audioStream = ref(null);
const audioStreamController = ref(null);
const audioStreamClosed = ref(false);
const httpPath = ref('');
const deviceSocket = ref(null);
const deviceInfo = ref({});
// 从 props 派生 realTimeScrcpy，控制是否实时推流（false=快照模式：首关键帧后断开 WS）
const realTimeScrcpy = toRef(props, 'realTimeScrcpy');
let decoderConfigured = false;
let receivedKeyframe = false;
const occupyInfo = ref({});
/**
 * 幽灵账户旁观态：设备被正常账户占用时画面照常播放、操作照常可用。
 * 与 connectedTrue 的区别：
 *   connectedTrue —— 遮罩态，未建连，需双击抢占；
 *   spectating    —— 共存态，已建连，可正常观看与操作（是否操作由操作者决定）。
 * 本组件不负责表现：这里只把状态通过 spectating-change 上报给外壳组件 ScrcpyAll，
 * 由外壳在 .gy-drag-modal 上点亮橙黄跑马灯。
 */
const spectating = ref({ active: false, userName: '' });

/** 幽灵账户用户名，需与服务端 TRAPDOOR_USERNAME 保持一致 */
const TRAPDOOR_USERNAME = 'trapdoor';
const currentUserName = () => userStore.userInfo?.nickName || '';
const isTrapdoorUser = (userName) =>
  userName?.trim()?.toLowerCase() === TRAPDOOR_USERNAME;

// useScrcpyDevice
const scrcpyDeviceHelpers = useScrcpyDevice(toRef(props, 'device'), emit, {
  getDeviceClient: () => vm?.proxy?.deviceClient,
  getDeviceSocket: () => deviceSocket.value,
  // 清理后台后回桌面：走本组件的按键通道（WS 0x12），不依赖 scrcpy controller
  injectHomeKey: () =>
    executeKeyAction({
      action: AndroidKeyEventAction.Down,
      isVirtualBtn: true,
      keyCode: AndroidKeyCode.AndroidHome,
      metaState: 0,
      repeat: 0,
    }),
});

// 计算属性
const classes = computed(() => ({
  video: {
    transformOrigin: 'center center',
    touchAction: 'none',
  },
}));

// 监听
watch(
  () => connectionState.value,
  (val) => {
    emit('connection-state', val);
  },
  { immediate: true },
);

watch(
  () => props.device?.deviceStatus,
  (newStatus, oldStatus) => {
    if (newStatus !== oldStatus) {
      checkDeviceStatus();
    }
  },
);

watch(
  () => props.device?.connIp,
  (nv, ov) => {
    if (!nv || nv === ov) return;
    httpPath.value = resolveHttpPath();
    checkDeviceStatus();
  },
);

// 将设备宽高比同步到父组件，父组件据此动态计算容器尺寸
watch(
  () => aspectRatio.value,
  (val) => {
    if (val && val > 0) {
      emit('aspect-ratio-change', val);
    }
  },
);

/**
 * 生成 scrcpy HTTP 请求配置：
 * - 15s 响应超时，避免长时间占用浏览器同源连接槽
 * - 组件卸载时随 abortController 自动中止，立刻释放连接
 * - 新请求抢占上一次仍 pending 的请求，避免重复重连叠加
 */
function createScrcpyHttpConfig() {
  scrcpyHttpAbort?.abort();
  const ac = new AbortController();
  scrcpyHttpAbort = ac;
  if (abortController.signal.aborted) {
    ac.abort();
  } else {
    abortController.signal.addEventListener('abort', () => ac.abort(), {
      once: true,
    });
  }
  return { signal: ac.signal, timeout: SCRCPY_HTTP_TIMEOUT };
}

/**
 * 建连代次（last-wins）。
 * 任何新的建连尝试都会递增它，使所有旧尝试作废。
 * 旧尝试在每个 await 点自检，发现已过期就立即退出，
 * 从而保证「以用户最后一次操作为准」。
 * （不能用 in-flight 锁吞掉新操作：setScrcpyHD 会先改 isScrcpyHD 再重连，
 * 新操作被吞会导致 UI 清晰度与实际流不一致，且无任何机制自愈。）
 */
let connectGeneration = 0;

/** 本轮建连尝试是否已被更新的尝试取代（或组件已卸载） */
function isStaleConnect(generation) {
  return (
    generation !== connectGeneration ||
    isDestroyed.value ||
    abortController.signal.aborted
  );
}

async function initWs(clarity = '', generation) {
  const gen = generation ?? ++connectGeneration;
  // 组件已卸载（或卸载中）、或本轮尝试已被新重连取代时不得再创建 WebSocket，
  // 否则会产生无人回收、且服务端仍认为设备被占用的僵尸连接
  if (isStaleConnect(gen)) return;
  // 新的建连尝试：清除上一轮「ADB连接失败」终态
  adbConnectFailed.value = false;
  try {
    // realTimeScrcpy=false → 仅首帧截图，不创建音频流
    const isSnapshot = realTimeScrcpy.value === false;

    createVideoStream();
    if (!isSnapshot) {
      createAudioStream();
    }
    await initializeDecoder({
      videoStream: { stream: videoStream.value, metadata: metadata.value },
    });
    // 解码器初始化期间可能已有新重连发起（如用户切清晰度），
    // 此时必须放弃本轮，否则两轮都会 new WebSocket 并互相覆盖 deviceSocket，留下孤儿连接
    if (isStaleConnect(gen)) return;

    if (deviceSocket.value) {
      deviceSocket.value.close();
      deviceSocket.value = null;
    }

    videoStreamClosed.value = false;
    isStreamActive.value = true;

    // 电源状态由 power-status 实时判定，缓存 deviceStatus 不再参与建连判断；
    // 仅保留 connIp 这一物理连接前置条件。
    if (props.device && !props.device.connIp) {
      return false;
    }
    const wsUrl = httpPath.value.replace(/^http(s)?:\/\//, (_, s) =>
      s ? 'wss://' : 'ws://',
    );
    const socket = new WebSocket(wsUrl);
    socket.binaryType = 'arraybuffer';
    // open/close/error 统一用 abortController.signal 注册，卸载时一次性摘除。
    // （此前 open/close 用 addEventListener 注册，而卸载只做了 onxxx = null，
    // 根本摘不掉 addEventListener 注册的监听器，导致卸载后回调仍会执行。）
    // message 仍用属性赋值：能通过 onmessage = null 摘除，且内部已有 isDestroyed 守卫。
    const wsListenerOpts = { signal: abortController.signal };
    socket.addEventListener(
      'open',
      (e) => handleSocketOpen(e, clarity),
      wsListenerOpts,
    );
    socket.onmessage = (e) => {
      if (isDestroyed.value || !isStreamActive.value) return;
      if (e.data instanceof ArrayBuffer) {
        const buffer = new Uint8Array(e.data);
        const messageType = buffer[0];
        switch (messageType) {
          case 0x02: {
            wsDeviceInfo(buffer, socket);
            break;
          }
          case 0x03: {
            wsVideoStream(buffer, socket);
            break;
          }
          case 0x04: {
            wsAudioStream(buffer, socket);
            break;
          }
          case 0x05: {
            wsStreamEnd(buffer, socket);
            break;
          }
          case 0x07: {
            wsErrorLog(buffer, socket);
            break;
          }
          case 0x14: {
            wsShell(buffer, socket);
            break;
          }
          case 0x15: {
            wsScreenshot(buffer, socket, {
              deviceInfo: deviceInfo.value,
              deviceRealWidth: deviceRealWidth.value,
              deviceRealHeight: deviceRealHeight.value,
              height: height.value,
              width: width.value,
            });
            break;
          }
          case 0x17: {
            wsHeartbeat(buffer, socket);
            break;
          }
          case 0x18: {
            wsSetClipboard(buffer, socket);
            break;
          }
          case 0x19: {
            wsOccupancy(buffer);
            break;
          }
        }
      }
    };
    socket.addEventListener('close', handleSocketClose, wsListenerOpts);
    socket.addEventListener('error', handleSocketError, wsListenerOpts);
    deviceSocket.value = socket;
    scrcpyStore.setDeviceSocket(props.device, socket);
  } catch (error) {
    console.error('[WebSocketStream] 建连初始化失败:', error);
    // 构造 WS / 初始化解码器失败时不会触发 close 事件，
    // 必须在这里落到明确终态，否则界面会一直停在 loading
    if (!isDestroyed.value) {
      connectionState.value = 'error';
      statusFetchFailed.value = true;
    }
  }
}

async function handleSocketOpen(e, clarity = '') {
  try {
    isSnapshot.value = realTimeScrcpy.value === false;
    snapshotFrameRendered = false;
    if (!deviceSocket.value) return;
    flushMessageQueue();
    clearWsReconnectTimer();
    // const connectDataStr = props.device?.serial
    const connectData = {
      serial: props.device?.serial,
      userName: userStore.userInfo?.nickName || '',
      clarity,
    };
    // 将对象转为 JSON 字符串
    const connectDataStr = JSON.stringify(connectData);
    const connectDataBuffer = new TextEncoder().encode(connectDataStr);
    const connectMessage = new Uint8Array(connectDataBuffer.length + 1);
    connectMessage[0] = 0x01;
    connectMessage.set(connectDataBuffer, 1);
    if (deviceSocket.value.readyState === WebSocket.OPEN) {
      try {
        deviceSocket.value.send(connectMessage);
      } catch (error) {
        console.error(`[WebSocketStream] 发送消息失败:`, error);
      }
    }
    // 已下发 0x01：开始等待首帧，超时未出画则主动查一次 power-status
    // （截图模式不参与：它本身有独立的短超时与错误态）
    if (!isSnapshot.value) armConnectWatchdog();
  } catch (error) {
    console.error(`[WebSocketStream] 连接打开处理失败:`, error);
  }
}

function handleSocketClose(e) {
  // console.log(`[WebSocketStream] 连接关闭: code=${e.code}, reason=${e.reason}`);
  clearConnectWatchdog();

  // ADB 连接失败已由 0x07 明确定性（含主动 close 产生的 1000），
  // 保持错误态并停止重试，不再走通用断连重连
  if (adbConnectFailed.value) {
    connectionState.value = 'error';
    return true;
  }

  if ([4000, 4001, 4002].includes(e.code)) {
    const reason = JSON.parse(e.reason);
    occupyInfo.value = reason;
    connectionState.value = 'connectedTrue';
    return true;
  }

  // 截图模式正常关闭（code 1000）：保持画面静态显示，释放解码器
  if (isSnapshot.value && e.code === 1000) {
    if (decoder.value) {
      safeDisposeDecoderInstance(decoder.value);
      decoder.value = null;
    }
    isStreamActive.value = false;
    if (!snapshotFrameRendered) {
      console.warn('[WebSocketStream] 关闭前未能接收有效帧');
      connectionState.value = 'error';
    }
    return;
  }

  // 截图模式异常关闭：标记错误，不重连
  if (isSnapshot.value && [1006, 1011].includes(e.code)) {
    console.error(`[WebSocketStream] 截图模式连接异常关闭: code=${e.code}`);
    connectionState.value = 'error';
    isStreamActive.value = false;
    return;
  }

  // ── 4009（DEVICE_OFFLINE）专用分支 ──
  // 后端 handleDeviceOffline 已确认 adb transport 终结，4009 就是权威结论，
  // 前端不再查 power-status，也不再循环重试——设备离线就是离线，
  // 只有用户手动刷新页面才能重连。
  if (e.code === 4009) {
    applyPowerStatus({
      decision: 'abort',
      overtime: false,
      item: { powerState: 'OFFLINE' },
      degraded: false,
    });
    void destroyClient();
    return;
  }

  // 通用断连 → 一律查询 power-status 后再决定动作。
  // 不能只对白名单关闭码生效：4005（ADB 连接失败）、4999（内部错误）、
  // 1005（无关闭码）等一旦漏掉，既不查接口也不重连，界面会永久停在 loading。
  // 服务端重试耗尽（exhausted=true）同样要重新查 power-status：
  //   OFFLINE/STOPPING → 展示「设备已离线」并停止；
  //   STARTING        → 等待开机完成后再查；
  //   ONLINE          → 继续重连（网络抖动/服务重启等场景自愈）。
  connectionState.value = 'disconnected';
  void scheduleWsReconnect();
}

function handleSocketError(e) {
  console.error(`[WebSocketStream] 连接错误:`, e);
  connectionState.value = 'error';
  // ADB 连接失败为终态，不自动重连
  if (adbConnectFailed.value) return;
  // 截图模式下不自动重连
  if (!isSnapshot.value) {
    scheduleWsReconnect();
  }
}

function clearWsReconnectTimer() {
  if (wsReconnectTimer.value) {
    clearTimeout(wsReconnectTimer.value);
    wsReconnectTimer.value = null;
  }
}

/**
 * 开机中延迟重新查一次 power-status（defer 分支用）。
 * 注意：OFFLINE / STOPPING 的 abort 分支**不再**自动复检，
 * 设备离线就是离线，只有用户手动刷新页面才能恢复。
 */
function schedulePowerRecheck(delay = 10_000) {
  clearWsReconnectTimer();
  wsReconnectTimer.value = setTimeout(() => {
    void getDevicesStatus();
  }, delay);
}

/**
 * 建连看门狗：WS 已打开并下发 0x01 后，若等待首帧超过阈值仍未出画，
 * 主动查一次 power-status。
 *
 * 背景：后端 SESSION_KEEPALIVE 开启时会在内部重试（2 轮 × 3 次，期间不关闭 WS），
 * 且当前前端未上报 protocolVersion=2，收不到 0x0A 阶段推送 —— 设备掉线/关机时
 * 前端拿不到任何异常信号，只能无限 loading，也不会去查 power-status。
 * 这里补一个一次性探测：离线 → 展示「设备已离线」并彻底停止；在线 → 继续等待。
 * 每个建连周期只探测一次，不会形成轮询。
 */
const CONNECT_WATCHDOG_MS = 10_000;
let connectWatchdogTimer = null;

function clearConnectWatchdog() {
  if (connectWatchdogTimer) {
    clearTimeout(connectWatchdogTimer);
    connectWatchdogTimer = null;
  }
}

function armConnectWatchdog() {
  clearConnectWatchdog();
  connectWatchdogTimer = setTimeout(() => {
    connectWatchdogTimer = null;
    if (isDestroyed.value || connectionState.value === 'connected') return;
    void probePowerWhileConnecting();
  }, CONNECT_WATCHDOG_MS);
}

async function probePowerWhileConnecting() {
  const powerResult = await checkDevicePowerStatus(props.device?.deviceId, {
    force: true,
  });
  if (isDestroyed.value || connectionState.value === 'connected') return;
  const powerAction = applyPowerStatus(powerResult);
  if (powerAction === 'abort') {
    // 设备已离线/关机中：清画面并停止一切自动重连
    await destroyClient();
    return;
  }
  if (powerAction === 'defer') {
    // 开机中：保持等待，10 秒后再查
    await destroyClient();
    schedulePowerRecheck(10_000);
  }
  // proceed：设备在线，后端仍在建连，继续等待其出画或关闭
}

/**
 * 应用 power-status 结果：同步加载态文案，并给出后续动作。
 *
 * - powerUiState 驱动 loading 文案：OFFLINE→设备已离线、STOPPING→关机中、
 *   STARTING→开机中（overtime 时→启动较慢，请稍候）、ONLINE→原有逻辑；
 * - 关机中/已关机 → 'abort'：调用方直接放弃建连/重连；
 * - 开机中 → 'defer'：不请求 /adb/device/status，10 秒后重新查 power-status；
 * - 在线/降级 → 'proceed'：执行原有建连流程。
 *
 * @returns 后续动作
 */
function applyPowerStatus(result) {
  const state = String(result.item?.powerState ?? '').toUpperCase();
  powerUiState.value = result.item ? state : '';
  powerOvertime.value = result.overtime;

  if (result.decision === 'abort') {
    console.warn(
      '[WebSocketStream] 电源状态为 STOPPING/OFFLINE（关机中/已关机），不触发建连',
      result.item,
    );
    // 离线是终态：清掉所有待触发的重连/探测定时器，
    // 避免遗留定时器稍后又查一次 power-status 或重建连
    clearWsReconnectTimer();
    clearConnectWatchdog();
    connectionState.value = 'disconnected';
    return 'abort';
  }
  if (result.decision === 'defer') {
    // 开机中：设备尚未就绪，不请求 adb 状态接口，保持 loading 并等待下一轮
    connectionState.value = 'loading';
    return 'defer';
  }
  return 'proceed';
}

async function scheduleWsReconnect() {
  if (isDestroyed.value) return;
  // ADB 链路失败是终态：重连不会自愈，停止自动重试（恢复靠手动刷新/重连）
  if (adbConnectFailed.value) return;
  // 截图模式下不自动重连
  if (isSnapshot.value) {
    return;
  }
  // 记录本轮代次：await 期间若已发起更新的重连，必须放弃，避免误拆新连接
  const gen = connectGeneration;

  // ── 前置：电源状态检查 ──
  // 接口异常自动降级为 proceed，避免阻塞原有重连主流程
  const powerResult = await checkDevicePowerStatus(props.device?.deviceId);
  if (isStaleConnect(gen)) return;
  // 关机中/已关机不触发重连；开机中延迟等待；在线/降级继续
  const powerAction = applyPowerStatus(powerResult);
  if (powerAction === 'abort') {
    // 设备离线/关机中：清画面（destroyClient 关解码器 + 清 canvas + 关 WS）
    // 并停止所有自动重连——只有用户手动刷新页面才能恢复
    void destroyClient();
    return;
  }
  if (powerAction === 'defer') {
    // 开机中：不请求 adb 状态接口，10 秒后再查一次 power-status
    void destroyClient();
    schedulePowerRecheck(10_000);
    return;
  }

  // connIp 是 adb socket 连接必需的物理网络信息，和电源状态无关；
  // 是否重连完全由 power-status 的 powerState 决定，不再参考缓存的 deviceStatus。
  const noConnIp =
    !!props.device &&
    (props.device.connIp === undefined ||
      props.device.connIp === null ||
      props.device.connIp === '');
  if (noConnIp) return;

  await destroyClient();
  clearWsReconnectTimer();
  // 断线后尽快重试建连，避免卡在「正在连接」约 1 分钟
  const delay = 2_000;
  wsReconnectTimer.value = setTimeout(() => {
    getDevicesStatus();
  }, delay);
}

function checkDeviceStatus() {
  // deviceStatus 只作为「列表状态可能变化」的触发信号，
  // 设备是否可连、是否已关机一律以 power-status 返回的 powerState 为准。
  getDevicesStatus();
}

function flushMessageQueue() {
  while (messageQueue.value.length > 0) {
    const message = messageQueue.value.shift();
    try {
      deviceSocket.value.send(message);
    } catch (error) {
      console.error(`[WebSocketStream] 发送队列消息失败:`, error);
    }
  }
}

async function initializeDecoder(client) {
  try {
    let meta, videoPacketStream;
    if (typeof client.videoStream === 'object' && client.videoStream !== null) {
      videoPacketStream = client.videoStream.stream;
      meta = client.videoStream.metadata;
    } else {
      const { stream, metadata: m } = await client.videoStream;
      videoPacketStream = stream;
      meta = m;
    }

    const renderer = markRaw(new BitmapVideoFrameRenderer());
    decoder.value = markRaw(
      new WebCodecsVideoDecoder({
        codec: meta.codec,
        renderer,
        onError: (error) => {
          console.warn('⚠️ 解码器错误:', error.message);
        },
      }),
    );

    if (!renderRef.value) {
      console.error('❌ 渲染容器未找到');
      await safeDisposeDecoderInstance(decoder.value);
      decoder.value = null;
      return;
    }

    const existingCanvas = renderRef.value.$el.querySelector('canvas');
    if (existingCanvas) {
      renderRef.value.$el.replaceChild(renderer.canvas, existingCanvas);
    } else {
      renderRef.value.$el.append(renderer.canvas);
    }

    lastKeyframe.value = 0n;
    decoderConfigured = false;
    receivedKeyframe = false;

    let localDecoderConfigured = false;
    let localReceivedKeyframe = false;
    const handler = new TransformStream({
      transform: (packet, controller) => {
        try {
          if (packet.type === 'configuration') {
            handleConfiguration(packet.data, meta);
            localDecoderConfigured = true;
            decoderConfigured = true;
            controller.enqueue(packet);
            return;
          }
          if (!localDecoderConfigured) {
            return;
          }
          if (packet.keyframe) {
            localReceivedKeyframe = true;
            receivedKeyframe = true;
            snapshotFrameRendered = true;
            connectionState.value = 'connected';
            // 已出画：建连看门狗不再需要
            clearConnectWatchdog();
            // 截图模式：首帧渲染后主动关闭 WS，后端自动清理
            if (
              isSnapshot.value &&
              deviceSocket.value?.readyState === WebSocket.OPEN
            ) {
              setTimeout(
                () => deviceSocket.value?.close(1000, 'snapshot done'),
                200,
              );
            }
          }
          if (!localReceivedKeyframe) {
            console.warn(`[VideoDecoder] 等待关键帧，跳过非关键帧`);
            return;
          }
          controller.enqueue(packet);
        } catch (error) {
          console.warn('⚠️ 处理视频包时出错:', error.message);
        }
      },
    });

    if (videoPacketStream && typeof videoPacketStream.pipeTo === 'function') {
      videoPacketStream
        .pipeThrough(handler)
        .pipeTo(decoder.value.writable)
        .catch((error) => {
          if (isDestroyed.value || abortController.signal.aborted) return;
          if (
            error.name !== 'AbortError' &&
            !error.message.includes('locked') &&
            !error.message.includes('closed')
          ) {
            console.error('❌ 视频流处理错误:', error.message);
          }
        });
    } else {
      console.error('❌ videoPacketStream 无效或不可用');
    }
  } catch (error) {
    console.error('❌ 初始化解码器时出错:', error?.message ?? error);
    await safeDisposeDecoderInstance(decoder.value);
    decoder.value = null;
  }
}

function createVideoStream() {
  // 防御：重连时取消旧流，避免 ReadableStream 锁定导致新 pipe 失败
  if (videoStreamController.value) {
    try {
      videoStreamController.value.error(new Error('reconnect'));
    } catch {}
    videoStreamController.value = null;
  }
  videoStream.value = new ReadableStream({
    start(controller) {
      videoStreamController.value = controller;
    },
    cancel() {},
  });
}

function createAudioStream() {
  // 防御：重连时取消旧音频流
  if (audioStreamController.value) {
    try {
      audioStreamController.value.error(new Error('reconnect'));
    } catch {}
    audioStreamController.value = null;
  }
  audioStream.value = new ReadableStream({
    start(controller) {
      audioStreamController.value = controller;
    },
    cancel() {
      console.log('[AudioStream] 流被取消');
    },
  });
}

async function initializeAudio({ audioStream }) {
  try {
    // 防御：初始化前停止旧音频播放器，防止资源泄漏和双播
    if (audioPlayer.value) {
      try {
        await audioPlayer.value.stop();
      } catch {}
      audioPlayer.value = null;
    }

    let player = null;
    const optionValue = audioCodec.value.optionValue;
    switch (optionValue) {
      case ScrcpyAudioCodec.Aac.optionValue: {
        player = new Float32PlanerPcmPlayer(48_000, 2);
        audioStream.stream
          .pipeThrough(
            new AacDecodeStream({
              codec: audioStream.metadata.webCodecId,
              numberOfChannels: 2,
              sampleRate: 48_000,
            }),
          )
          .pipeTo(
            new WritableStream({
              write: (chunk) => {
                player.feed(chunk);
              },
            }),
          );
        break;
      }
      case ScrcpyAudioCodec.Opus.optionValue: {
        player = new Float32PcmPlayer(48_000, 2);
        audioStream.stream
          .pipeThrough(
            new OpusDecodeStream({
              codec: audioStream.metadata.webCodecId,
              numberOfChannels: 2,
              sampleRate: 48_000,
            }),
          )
          .pipeTo(
            new WritableStream({
              write: (chunk) => {
                player.feed(chunk);
              },
            }),
          );
        break;
      }
      case ScrcpyAudioCodec.Raw.optionValue: {
        player = new Int16PcmPlayer(48_000, 2);
        audioStream.stream.pipeTo(
          new WritableStream({
            write: (chunk) => {
              player.feed(
                new Int16Array(
                  chunk.data.buffer,
                  chunk.data.byteOffset,
                  chunk.data.byteLength / Int16Array.BYTES_PER_ELEMENT,
                ),
              );
            },
          }),
        );
        break;
      }
      default: {
        throw new Error(
          `Unsupported audio codec ${audioCodec.value.optionValue}`,
        );
      }
    }
    audioPlayer.value = player;
    if (player) await player.start();
  } catch (error) {
    console.log('[initializeAudio] 错误:', error);
  }
}

function handleWebSocketVideoPacket(packet) {
  if (
    isDestroyed.value ||
    !isStreamActive.value ||
    !videoStreamController.value ||
    videoStreamClosed.value
  ) {
    console.warn(`[VideoStream] 视频流控制器未初始化`);
    return;
  }
  try {
    const data = base64ToUint8Array(packet.data);
    const mediaPacket = {
      type: packet.type,
      keyframe: packet.keyframe,
      pts: packet.pts ? BigInt(packet.pts) : undefined,
      data,
    };
    videoStreamController.value.enqueue(mediaPacket);
  } catch (error) {
    console.error(`[VideoStream] 处理视频包失败:`, error);
    if (error.message.includes('closed')) {
      videoStreamClosed.value = true;
      isStreamActive.value = false;
    }
  }
}

async function handleWebSocketBinaryPacket(header, binaryData) {
  if (!decoder.value) {
    console.warn(`[VideoDecoder] 解码器未初始化`);
    return;
  }
  try {
    let data;
    if (binaryData instanceof Blob) {
      const arrayBuffer = await binaryData.arrayBuffer();
      data = new Uint8Array(arrayBuffer);
    } else if (binaryData instanceof ArrayBuffer) {
      data = new Uint8Array(binaryData);
    } else {
      console.error(`[VideoDecoder] 未知的二进制数据类型:`, binaryData);
      return;
    }
    if (
      header.type === 'configuration' ||
      (data.length > 0 && isConfigurationData(data))
    ) {
      handleConfiguration(data, metadata.value);
    } else {
      if (decoderConfigured) decoder.value.decode(data);
      else console.warn(`[VideoDecoder] 解码器未配置，等待配置包`);
    }
  } catch (error) {
    console.error(`[VideoDecoder] 处理二进制视频包失败:`, error);
  }
}

function handlePacket(packet, metadata) {
  if (
    isDestroyed.value ||
    !isStreamActive.value ||
    !decoder.value ||
    !decoderConfigured ||
    !receivedKeyframe
  )
    return;
  if (packet.type === 'configuration')
    handleConfiguration(packet.data, metadata);
  else {
    if (packet.keyframe) handleKeyframe(packet);
  }
}

function isDecoderConfigured() {
  return !!decoder.value;
}

function handleConfiguration(data, metadata) {
  try {
    let croppedHeight, croppedWidth;
    const codec = metadata.codec || ScrcpyVideoCodecId.H264;
    switch (codec) {
      case ScrcpyVideoCodecId.H264: {
        ({ croppedWidth, croppedHeight } = h264ParseConfiguration(data));
        break;
      }
      case ScrcpyVideoCodecId.H265: {
        ({ croppedWidth, croppedHeight } = h265ParseConfiguration(data));
        break;
      }
      default: {
        throw new Error('Unsupported codec');
      }
    }
    if (croppedWidth > 0 && croppedHeight > 0) {
      // 编解码器可能返回浮点数（H.264 帧裁剪计算中的精度误差），
      // 像素尺寸必须为整数，四舍五入取整
      width.value = Math.round(croppedWidth);
      height.value = Math.round(croppedHeight);
    } else {
      console.warn(
        `[Configuration] 解析到无效的视频尺寸: ${croppedWidth}x${croppedHeight}`,
      );
      width.value = 1080;
      height.value = 1920;
    }
    changeStyle();
  } catch (error) {
    console.error(`[Configuration] 解析配置失败:`, error);
    width.value = 1080;
    height.value = 1920;
    changeStyle();
  }
}

function handleKeyframe(packet) {
  if (lastKeyframe.value) {
    const interval = Math.floor(Number(packet.pts - lastKeyframe.value) / 1000);
  }
  lastKeyframe.value = packet.pts;
}

function changeStyle() {
  if (width.value <= 0 || height.value <= 0) {
    console.warn(
      `[Style] 宽高未初始化，无法调整样式: ${width.value}x${height.value}`,
    );
    return;
  }
  // 每次宽高变化时重新计算宽高比
  aspectRatio.value = width.value / height.value;
  const [calcWidth, calcHeight] = swapWidthHeight(width.value, height.value);
  const renderer =
    videoRenderer.value || (decoder.value && decoder.value.renderer);
  if (renderer && renderer.canvas)
    setRendererStyle(renderer.canvas, calcWidth, calcHeight);
  containerStyle.value = buildContainerStyle(
    rotation.value,
    width.value,
    height.value,
    calcWidth,
    calcHeight,
  );
}

function handleResize() {
  windowHeight.value = window.innerHeight;
  windowWidth.value = window.innerWidth;
  if (width.value > 0 && height.value > 0) changeStyle();
}

function swapWidthHeight(widthVal, heightVal) {
  // 根据当前分辨率动态计算宽高比（竖屏 9:16 / 横屏 16:9 自动适配）
  const maxH = windowHeight.value - 145;
  return [calcDisplayWidth(aspectRatio.value, maxH), maxH];
}

function clientPositionToDevicePosition(clientX, clientY) {
  const canvas = decoder.value?.renderer?.canvas;
  if (!canvas) {
    if (!renderRef.value) return { x: 0, y: 0 };
    const viewRect = renderRef.value.$el.getBoundingClientRect();
    const pointerViewX = clamp((clientX - viewRect.x) / viewRect.width, 0, 1);
    const pointerViewY = clamp((clientY - viewRect.y) / viewRect.height, 0, 1);
    const adjusted = adjustPositionForRotation(
      pointerViewX,
      pointerViewY,
      rotation.value,
    );
    return { x: adjusted.x * width.value, y: adjusted.y * height.value };
  }
  const rect = canvas.getBoundingClientRect();
  const px = clamp((clientX - rect.x) / rect.width, 0, 1);
  const py = clamp((clientY - rect.y) / rect.height, 0, 1);
  const adjusted = adjustPositionForRotation(px, py, rotation.value);
  return {
    x: clamp(adjusted.x * width.value, 0, width.value - 1),
    y: clamp(adjusted.y * height.value, 0, height.value - 1),
  };
}

function sendBinaryMessage(messageType, params) {
  sendWsMessage(
    deviceSocket.value,
    messageType,
    params,
    (payload) => emit('messageSent', payload),
    props.device?.deviceIp,
  );
}

async function handleWheel(event) {
  preventEventDefaults(event);
  const { x, y } = clientPositionToDevicePosition(event.clientX, event.clientY);
  sendBinaryMessage(0x11, {
    pointerX: x,
    pointerY: y,
    videoWidth: width.value,
    videoHeight: height.value,
    scrollX: -event.deltaX / 100,
    scrollY: -event.deltaY / 100,
    buttons: 0,
  });
}

async function executeTouchAction(action, event) {
  const { x, y } = clientPositionToDevicePosition(event.clientX, event.clientY);
  sendBinaryMessage(0x10, {
    action,
    pointerId: ScrcpyPointerId.Finger,
    videoWidth: width.value,
    videoHeight: height.value,
    pointerX: x,
    pointerY: y,
    pressure: event.buttons === 0 ? 0 : 1,
    actionButton:
      MOUSE_EVENT_BUTTON_TO_ANDROID_BUTTON[event.button] ||
      MOUSE_EVENT_BUTTON_TO_ANDROID_BUTTON[0],
    buttons: event.buttons,
  });
}

function calculateSyncPosition(event, targetSize, targetRotation) {
  if (!renderRef.value) return null;
  const rect = renderRef.value.$el.getBoundingClientRect();
  const rx = clamp((event.clientX - rect.x) / rect.width, 0, 1);
  const ry = clamp((event.clientY - rect.y) / rect.height, 0, 1);
  const adjusted = adjustPositionForRotation(rx, ry, targetRotation);
  return {
    x: adjusted.x * targetSize.width,
    y: adjusted.y * targetSize.height,
  };
}

function handlePointerEnter() {
  openKeyInput('open');
}

async function handlePointerDown(event) {
  let pasteVal = '';
  if (navigator?.clipboard?.readText) {
    try {
      pasteVal = await navigator.clipboard.readText();
    } catch {}
  }
  if (pasteVal?.length && pasteVal !== lastClipboardContent.value) {
    sendBinaryMessage(0x13, { sequence: '1', paste: true, content: pasteVal });
    lastClipboardContent.value = pasteVal;
  }
  preventEventDefaults(event);
  await executeTouchAction(AndroidMotionEventAction.Down, event);
}

const handlePointerMove = trailingThrottle(async (event) => {
  preventEventDefaults(event);
  let action;
  if (event.buttons === 0) action = AndroidMotionEventAction.HoverMove;
  else {
    action = AndroidMotionEventAction.Move;
    await executeTouchAction(action, event);
  }
}, 5);

async function handlePointerUp(event) {
  preventEventDefaults(event);
  await executeTouchAction(AndroidMotionEventAction.Up, event);
}

async function handlePointerLeave(event) {
  openKeyInput('close');
  preventEventDefaults(event);
  try {
    if (deviceSocket.value?.readyState === WebSocket.OPEN) {
      deviceSocket.value.send(new Uint8Array([0x18]));
    }
  } catch {}
}

function handleContextMenu(event) {
  preventEventDefaults(event);
}

function openKeyInput(type) {
  openInput.value = type === 'open';
  window.removeEventListener('keydown', handleKeyEvent);
  window.removeEventListener('keyup', handleKeyEvent);
  if (openInput.value) {
    window.addEventListener('keydown', handleKeyEvent);
    window.addEventListener('keyup', handleKeyEvent);
  }
}

async function handleKeyEvent(e, code = null) {
  if (code) await handleKeyCode(e, code);
  else if (openInput.value) await handleKeyCode(e);
}

async function executeKeyAction(keyParams) {
  const { action, keyCode, repeat, metaState, isVirtualBtn } = keyParams;
  sendBinaryMessage(0x12, { action, keyCode, repeat, metaState });
  if (isVirtualBtn && action === AndroidKeyEventAction.Down) {
    sendBinaryMessage(0x12, {
      action: AndroidKeyEventAction.Up,
      keyCode,
      repeat: 0,
      metaState,
    });
  }
}

async function handleKeyCode(e, code = null) {
  // Ctrl/Meta(⌘) 键本身不下发给设备，仅作为修饰键体现在 metaState 中
  if (
    e &&
    (e.code === 'ControlLeft' ||
      e.code === 'ControlRight' ||
      e.code === 'MetaLeft' ||
      e.code === 'MetaRight')
  ) {
    return;
  }
  // macOS 使用 ⌘(Meta) 作为主修饰键，需视同 Windows 的 Ctrl，
  // 映射为 Android 的 META_CTRL(0x1000)，否则设备无法识别 Ctrl+C/V 复制粘贴
  const hasCmdLike = e && (e.ctrlKey || e.metaKey);
  if (hasCmdLike) {
    e.preventDefault();
    e.stopPropagation();
  }
  const action = e
    ? e.type === 'keydown'
      ? AndroidKeyEventAction.Down
      : AndroidKeyEventAction.Up
    : AndroidKeyEventAction.Down;
  const keyRepeat = e ? (e.repeat ? 1 : 0) : 0;
  const isVirtualBtn = !e;
  let metaState = 0;
  if (hasCmdLike) metaState |= 0x10_00;
  if (e?.shiftKey) metaState |= 0x01;
  if (e?.altKey) metaState |= 0x02;
  const finalKeyCode = code || (e ? AndroidKeyCode[e.code] : null);
  await executeKeyAction({
    action,
    keyCode: finalKeyCode,
    repeat: keyRepeat,
    metaState,
    isVirtualBtn,
  });
}

async function destroyClient() {
  try {
    connectionState.value = 'disconnected';
    clearConnectWatchdog();
    spectating.value = { active: false, userName: '' };
    emit('spectatingChange', false);
    openKeyInput('close');
    isDecoderReady.value = false;
    decoderConfigured = false;
    receivedKeyframe = false;
    if (decoder.value) {
      await safeDisposeDecoderInstance(decoder.value);
      decoder.value = null;
    }
    videoRenderer.value = null;
    // 关闭流控制器，防止重连时 ReadableStream 锁定
    if (videoStreamController.value) {
      try {
        videoStreamController.value.close();
      } catch {}
      videoStreamController.value = null;
    }
    if (audioStreamController.value) {
      try {
        audioStreamController.value.close();
      } catch {}
      audioStreamController.value = null;
    }
    if (deviceSocket.value) {
      scrcpyStore.setDeviceSocket(props.device, null);
      deviceSocket.value.close();
      deviceSocket.value = null;
    }
    if (renderRef.value?.$el) {
      while (renderRef.value.$el.firstChild) {
        renderRef.value.$el.firstChild.remove();
      }
    }
    width.value = 0;
    height.value = 0;
    deviceRealWidth.value = 0;
    deviceRealHeight.value = 0;
    rotation.value = 0;
    isSnapshot.value = false;
    snapshotFrameRendered = false;
    decoderConfigured = false;
    receivedKeyframe = false;
  } catch (error) {
    console.error('销毁 scrcpy 客户端资源时出错:', error);
  }
}

/** 重连采用 last-wins（见 connectGeneration），而不是用 in-flight 锁吞掉新操作 */
async function reconnect(clarity = '') {
  if (isDestroyed.value) return;
  // last-wins：递增代次即使上一轮重连作废，并抢占它仍在飞的 HTTP 请求；
  // 同时取消待执行的自动重连定时器（用户主动重连优先，失败后会重新 schedule）
  const gen = ++connectGeneration;
  scrcpyHttpAbort?.abort();
  clearWsReconnectTimer();
  // 用户主动重连：清除「ADB连接失败」终态，重新展示连接中
  adbConnectFailed.value = false;

  try {
    await destroyClient();
    if (isStaleConnect(gen)) return;
    await new Promise((r) => setTimeout(r, 500));
    if (isStaleConnect(gen)) return;
    await getDevicesStatus(clarity, gen);
  } catch (error) {
    if (axios.isCancel(error)) return;
    console.error('手动重连失败:', error);
  }
}

/**
 * 断开 WebSocket 并保留当前静态画面（类似截图效果）
 * - 关闭音频/视频流，停止音频播放
 * - 设置快照模式标记后关闭 WS（close handler 释放解码器但保留 canvas 内容）
 * - connectionState 保持不变，画面维持最后一帧静态显示
 */
async function switchToSnapshot() {
  clearWsReconnectTimer();

  // 标记为快照模式：close handler 将按快照逻辑处理（释放解码器，保持静态显示）
  isSnapshot.value = true;

  // 关闭视频流
  if (videoStreamController.value) {
    try {
      videoStreamController.value.close();
    } catch {}
    videoStreamController.value = null;
  }
  videoStreamClosed.value = true;

  // 关闭音频流
  if (audioStreamController.value) {
    try {
      audioStreamController.value.close();
    } catch {}
    audioStreamController.value = null;
  }
  audioStreamClosed.value = true;

  // 停止音频播放器
  if (audioPlayer.value) {
    try {
      await audioPlayer.value?.stop();
    } catch {}
    audioPlayer.value = null;
  }

  // 关闭视频/音频流控制器，防止重连时流锁定
  if (videoStreamController.value) {
    try {
      videoStreamController.value.close();
    } catch {}
    videoStreamController.value = null;
  }
  if (audioStreamController.value) {
    try {
      audioStreamController.value.close();
    } catch {}
    audioStreamController.value = null;
  }

  isStreamActive.value = false;

  // 关闭 WS（close handler 将处理解码器释放，保留 connectionState = 'connected'）
  if (deviceSocket.value?.readyState === WebSocket.OPEN) {
    deviceSocket.value.close(1000, 'switch to snapshot');
  } else {
    // WS 已关闭：直接释放解码器
    if (decoder.value) {
      await safeDisposeDecoderInstance(decoder.value);
      decoder.value = null;
    }
  }
}

function handlePressKey({ e, key }) {
  const code = AndroidKeyCode[key];
  if (code)
    executeKeyAction({
      action: AndroidKeyEventAction.Down,
      keyCode: code,
      repeat: 0,
      metaState: 0,
      isVirtualBtn: true,
    });
}

function wsShell(buffer) {
  const str = new TextDecoder().decode(buffer.slice(1));
  const data = JSON.parse(str);
  if (data.error)
    console.error(`[WebSocketStream] Shell命令执行失败:`, data.error);
}

function wsStreamEnd(buffer) {
  connectionState.value = 'disconnected';
  if (videoStreamController.value) videoStreamController.value.close();
  deviceSocket.value?.close();
  scheduleWsReconnect();
}

function wsErrorLog(buffer) {
  const str = new TextDecoder().decode(buffer.slice(1));
  const data = JSON.parse(str);
  console.error(`[WebSocketStream] 收到错误消息:`, data.error);
  // ADB 链路无法建立（如 ECONNREFUSED）：重连不会自愈，
  // 展示「ADB连接失败」并停掉所有自动重试（含看门狗/重连定时器）
  if (isAdbConnectFailure(data)) {
    adbConnectFailed.value = true;
    statusFetchFailed.value = false;
    connectionState.value = 'error';
    clearWsReconnectTimer();
    clearConnectWatchdog();
    try {
      deviceSocket.value?.close();
    } catch {}
    return;
  }
  // 服务端按 scope 区分错误级别：scope=request（截图/shell/剪贴板等单次请求失败）
  // 属于可恢复错误，只记录即可；此前不区分一律 close + 重连，
  // 会把一次无效点击放大成整条连接重建（还会触发 power-status 查询）。
  if (isRecoverableError(data)) return;
  deviceSocket.value?.close();
  connectionState.value = 'error';
  scheduleWsReconnect();
}

/**
 * 更新幽灵旁观态。仅幽灵账户消费：
 * 正常账户之间的互斥仍走 connectedTrue 遮罩 + 双击抢占，行为保持不变。
 * @param {string} [userName] 当前占用设备的正常账户名，空则熄灭提示
 */
function applyOccupancy(userName) {
  if (import.meta.env.DEV) {
    console.warn(
      `[spectating] 收到占用信息 user="${currentUserName()}" occupiedBy="${userName || ''}"`,
    );
  }
  if (!isTrapdoorUser(currentUserName())) return;
  spectating.value = { active: Boolean(userName), userName: userName || '' };
  // 上报外壳组件 ScrcpyAll：由它在手机机身 .gy-drag-modal 上点亮橙黄跑马灯
  emit('spectatingChange', spectating.value.active);
}

/**
 * 0x19 设备占用者变更推送。
 * 服务端只在正常账户进入/离开某设备时，向该设备上所有幽灵账户广播，
 * 用于点亮/熄灭旁观跑马灯，替代前端轮询 status 接口。
 */
function wsOccupancy(buffer) {
  try {
    const { occupiedBy } = JSON.parse(
      new TextDecoder().decode(buffer.slice(1)),
    );
    applyOccupancy(occupiedBy);
  } catch (error) {
    console.error('[WebSocketStream] 解析占用者变更失败:', error);
  }
}

async function wsDeviceInfo(buffer) {
  const str = new TextDecoder().decode(buffer.slice(1));
  const data = JSON.parse(str);
  deviceInfo.value = data;
  // 0x02 携带占用者快照：幽灵账户建连瞬间即可知道这台设备是否有人在操作
  if ('occupiedBy' in data) {
    applyOccupancy(data.occupiedBy);
  }
  // 截图模式下跳过音频初始化
  if (data.audioCodec && !isSnapshot.value) {
    audioCodec.value = data.audioCodec;
    await initializeAudio({
      audioStream: { stream: audioStream.value, metadata: data.audioCodec },
    });
  }

  // autoGoUrl：网络检测抽屉固定自动打开；此外网络配置「启用代理」后会标记设备，
  // 下次在任意页面打开该设备时也会自动访问一次网络检测地址
  if (props.autoGoUrl || consumeDeviceAutoUrl(props.device?.deviceIp)) {
    scrcpyDeviceHelpers.goUrl(AUTO_GO_URL);
  }
}

/** 启用代理后：同标签页广播 / 跨标签页 storage 触发，本页已连接的同设备立刻访问一次 */
function handlePendingAutoUrl(event) {
  // storage 事件只处理我们这个 key；同标签页自定义事件不带 key
  if (event?.type === 'storage' && event.key !== PENDING_AUTO_URL_STORAGE_KEY) {
    return;
  }
  if (deviceSocket.value?.readyState !== WebSocket.OPEN) return;
  if (!consumeDeviceAutoUrl(props.device?.deviceIp)) return;
  scrcpyDeviceHelpers.goUrl(AUTO_GO_URL);
}

function wsVideoStream(buffer) {
  if (
    isDestroyed.value ||
    !isStreamActive.value ||
    videoStreamClosed.value ||
    !videoStreamController.value
  )
    return;
  try {
    const parsed = parseVideoStreamPacket(buffer);
    if (!parsed) return;
    const { packetType, isKeyframe, pts, videoData } = parsed;
    const mediaPacket = {
      type: packetType === 2 ? 'configuration' : 'frame',
      keyframe: isKeyframe,
      pts,
      data: videoData,
    };

    // 截图模式 fallback：后端未发 configuration 包时，从首帧提取 SPS/PPS
    if (isSnapshot.value && !decoderConfigured && packetType !== 2) {
      try {
        const configData = extractAvcDecoderConfigFromFrame(videoData);
        videoStreamController.value.enqueue({
          type: 'configuration',
          keyframe: false,
          pts: 0n,
          data: configData,
        });
      } catch (error) {
        console.warn('[snapshot] 无法从帧数据提取 H.264 配置:', error.message);
      }
    }

    videoStreamController.value.enqueue(mediaPacket);
  } catch (error) {
    console.error(`[WebSocketStream] 处理视频数据包失败:`, error);
    if (error.message?.includes('closed') || error.name === 'TypeError') {
      videoStreamClosed.value = true;
      videoStreamController.value = null;
    }
  }
}

function wsAudioStream(buffer) {
  if (isDestroyed.value || !isStreamActive.value) return;
  try {
    const parsed = parseAudioStreamPacket(buffer);
    if (!parsed) return;
    const { packetType, pts, audioData } = parsed;
    const mediaPacket = {
      type: packetType === 2 ? 'configuration' : 'data',
      pts,
      data: audioData,
    };
    if (audioStreamController.value && !audioStreamClosed.value) {
      try {
        audioStreamController.value.enqueue(mediaPacket);
      } catch {
        audioStreamClosed.value = true;
        audioStreamController.value = null;
      }
    }
  } catch (error) {
    console.error(`[WebSocketStream] 处理音频数据包失败:`, error);
  }
}

function getDeviceStore() {
  return deviceSocket.value;
}

async function dblclick() {
  try {
    connectionState.value = 'loading';
    if (occupyInfo.value.action === 'timeout') {
      occupyInfo.value = {};
      getDevicesStatus();
    } else {
      occupyInfo.value = {};
      // 抢占同样属于建连：先过一遍电源状态，避免对关机中/离线设备发起连接
      const powerAction = applyPowerStatus(
        await checkDevicePowerStatus(props.device?.deviceId, { force: true }),
      );
      if (powerAction === 'abort') {
        // 设备离线/关机中：直接展示离线态，不发起抢占
        await destroyClient();
        return;
      }
      if (powerAction === 'defer') {
        schedulePowerRecheck(10_000);
        return;
      }
      await axios.post(
        `${httpPath.value}/adb/device/disconnect`,
        {
          serial: props.device.deviceIp,
          userName: userStore.userInfo?.nickName || '',
        },
        createScrcpyHttpConfig(),
      );
      if (isDestroyed.value) return;
      initWs();
    }
  } catch (error) {
    if (axios.isCancel(error)) return;
    console.log(error);
  }
}

async function getDevicesStatus(clarity = '', generation) {
  const gen = generation ?? ++connectGeneration;
  if (isStaleConnect(gen)) return;
  statusFetchFailed.value = false;

  // ── 前置：电源状态检查（首次挂载 / 手动重连 / watch 触发 共享入口）──
  // 接口异常自动降级为 proceed，避免阻塞原有重连主流程
  const powerResult = await checkDevicePowerStatus(props.device?.deviceId);
  // 前置检查是异步的：期间可能已卸载，或已有更新的建连尝试取代本轮，
  // 必须在做任何破坏性动作（destroyClient / 排定时器）之前退出
  if (isStaleConnect(gen)) return;
  // 关机中/已关机不建连（已在直播的话一并断开）；开机中延迟等待；在线/降级继续
  const powerAction = applyPowerStatus(powerResult);
  if (powerAction === 'abort') {
    // 设备离线/关机中：清画面 + 停止自动重连，等用户手动刷新
    void destroyClient();
    return;
  }
  if (powerAction === 'defer') {
    // 开机中：不请求 /adb/device/status，10 秒后重新查 power-status
    schedulePowerRecheck(10_000);
    return;
  }

  try {
    if (!props.device.deviceIp) {
      connectionState.value = 'disconnected';
      return;
    }
    const res = await axios.post(
      `${httpPath.value}/adb/device/status`,
      { serial: props.device.deviceIp },
      createScrcpyHttpConfig(),
    );
    // await 期间组件可能已卸载（如 webAdbKey 变更触发重挂载），
    // 或已有新的重连取代本轮，两种情况都不得继续建连
    if (isStaleConnect(gen)) return;
    occupyInfo.value = res.data;
    if (res.data.connected) {
      // 幽灵账户不与正常账户争抢：照常下发 0x01 建连，仅点亮旁观提示。
      // 后续占用者的增减由服务端 0x19 主动推送，无需前端轮询（轮询会长期占用
      // 浏览器同源仅有的 6 个连接槽，并与瞬时重连互相抢占）。
      if (isTrapdoorUser(currentUserName())) {
        applyOccupancy(res.data.userName);
      } else {
        ElMessage.warning(t('scrcpy.deviceConnected'));
        connectionState.value = 'connectedTrue';
        return false;
      }
    }
    await initWs(clarity, gen);
  } catch (error) {
    // 组件卸载、或被更新的重连抢占 → 静默退出，不做任何状态变更
    if (axios.isCancel(error)) return;
    console.error('获取设备状态失败:', error);
    if (isStaleConnect(gen)) return;
    // 按业务要求：status 接口失败（含 15s 超时、网络中断、服务端错误）后不自动重连，
    // 仅置为 disconnected 终态；恢复靠刷新按钮 / 切大小屏 / 拨实时开关等外部触发
    statusFetchFailed.value = true;
    connectionState.value = 'disconnected';
  }
}

function resolveHttpPath() {
  const hostname =
    import.meta.env.MODE === 'development'
      ? 'test.callfansai.cn'
      : window.location.host;
  return props.device?.chipCode == 'AIBOX_L02'
    ? `https://${hostname}/${props.device.connIp}/3333`
    : `https://${hostname}/${hostname}/3333`;
}

onMounted(() => {
  const connIp = resolveHttpPath();
  // const ip =
  //   import.meta.env.MODE === 'development'
  //     ? 'http://192.168.9.32:3333'
  //     : connIp;
  httpPath.value = connIp;
  // httpPath.value = ip;
  // initWs();
  getDevicesStatus();
  window.addEventListener('resize', handleResize, {
    signal: abortController.signal,
  });
  // 启用代理后：同标签页广播 + 跨标签页 storage，本页已连接的同设备立刻访问一次
  window.addEventListener(PENDING_AUTO_URL_EVENT, handlePendingAutoUrl, {
    signal: abortController.signal,
  });
  window.addEventListener('storage', handlePendingAutoUrl, {
    signal: abortController.signal,
  });
});

/** KeepAlive 切回时：连接仍在则直接展示画面，避免「连接中」闪一下 */
onActivated(() => {
  if (isDestroyed.value) return;
  if (deviceSocket.value?.readyState === WebSocket.OPEN) {
    connectionState.value = 'connected';
  }
});

onBeforeUnmount(async () => {
  isDestroyed.value = true;
  isStreamActive.value = false;
  isDecoderReady.value = false;
  clearConnectWatchdog();
  abortController.abort();

  if (deviceSocket.value) {
    // open/close/error 监听器已随 abortController.abort() 全部摘除（见 initWs 的 wsListenerOpts），
    // 这里只需摘除属性式的 onmessage。
    deviceSocket.value.onmessage = null;
    // 无条件关闭：CONNECTING 状态的 socket 若不关闭，握手完成后会变成
    // 服务端仍认为「设备被占用」的孤儿连接，且引用已丢弃永远无法回收。
    // 对 CONNECTING 的 socket 调 close() 是合法的，会中止握手。
    try {
      deviceSocket.value.close(1000, 'component destroyed');
    } catch {}
    scrcpyStore.setDeviceSocket(props.device, null);
    deviceSocket.value = null;
  }

  if (videoStreamController.value) {
    try {
      videoStreamController.value?.close();
    } catch {}
    videoStreamController.value = null;
  }
  videoStreamClosed.value = true;

  if (audioStreamController.value) {
    try {
      audioStreamController.value?.close();
    } catch {}
    audioStreamController.value = null;
  }
  audioStreamClosed.value = true;

  if (audioPlayer.value) {
    try {
      await audioPlayer.value?.stop();
    } catch {}
    audioPlayer.value = null;
  }

  clearWsReconnectTimer();
  await destroyClient();
  openKeyInput('close');
});

async function canvasToPngBlob(canvas) {
  try {
    if (canvas instanceof HTMLCanvasElement) {
      return await new Promise((resolve) => {
        canvas.toBlob((blob) => resolve(blob), 'image/png');
      });
    }
    return await canvas.convertToBlob({ type: 'image/png' });
  } catch (error) {
    console.warn('[WebAdb] 画面转 PNG 失败:', error);
    return null;
  }
}

/**
 * 纯前端截取当前投屏画面。
 *
 * 优先取解码器最近一帧（原始分辨率），解码器已释放（快照模式/断流）时
 * 直接读取页面上的 canvas —— 快照模式会保留最后一帧，因此同样可截。
 */
async function captureScreenshot() {
  const currentDecoder = decoder.value;

  try {
    const snapshot = await currentDecoder?.snapshot?.();
    if (snapshot) return snapshot;
  } catch (error) {
    console.warn('[WebAdb] decoder.snapshot 失败，回退 canvas:', error);
  }

  const canvas =
    currentDecoder?.renderer?.canvas ??
    renderRef.value?.$el?.querySelector('canvas');

  if (!canvas || !canvas.width || !canvas.height) return null;
  return canvasToPngBlob(canvas);
}

/** 投屏/ADB/设备连接异常时打开的 AI 恢复入口 */
function askAiRecoverProjection(extra) {
  const d = props.device || {};
  const reason =
    extra ||
    (adbConnectFailed.value
      ? 'ADB 连接失败'
      : statusFetchFailed.value
        ? '设备状态获取失败/设备异常'
        : powerUiState.value === 'OFFLINE'
          ? '设备离线'
          : connectionState.value === 'error'
            ? '投屏连接错误'
            : '投屏画面异常');
  let pagePath = '';
  try {
    const hash = window.location.hash || '';
    pagePath = hash
      ? hash.replace(/^#/, '').split('?')[0] || '/'
      : window.location.pathname || '/';
  } catch {
    pagePath = '';
  }
  const opened = openErrorSolve({
    apiPath: `/device/${d.deviceId ?? ''}/projection`,
    message: `投屏异常：${reason}`,
    method: 'GET',
    pagePath,
    pageTitle: typeof document === 'undefined' ? '' : document.title,
    params: {
      adbConnectFailed: adbConnectFailed.value,
      chipCode: d.chipCode,
      connIp: d.connIp,
      connectionState: connectionState.value,
      deviceId: d.deviceId,
      deviceIp: d.deviceIp,
      powerState: powerUiState.value,
      serial: d.serial,
      statusFetchFailed: statusFetchFailed.value,
    },
    time: new Date().toISOString(),
  });
  if (!opened) ElMessage.warning('AI 异常处理入口尚未就绪，请稍后重试');
}

defineExpose({
  reconnect,
  switchToSnapshot,
  handlePressKey,
  executeKeyAction,
  connectionState,
  /** 群控：当前投屏的视频像素尺寸（用于把云机比例坐标还原成像素） */
  getVideoSize: () => ({ height: height.value, width: width.value }),
  /** 群控：按 ADB 协议下发一条输入（复用本机 socket 与消息构造） */
  sendGroupMessage: (messageType, params) =>
    sendBinaryMessage(messageType, params),
  openApp: scrcpyDeviceHelpers.openApp,
  rotateFn: scrcpyDeviceHelpers.rotateFn,
  /** 纯前端截取当前投屏画面（返回 PNG Blob，不触发下载） */
  captureScreenshot,
  screenshotToAlbum: scrcpyDeviceHelpers.screenshotToAlbum,
  /** 长截图：唤起系统截图 UI（KEYCODE_SYSRQ），由用户手动截取 */
  longScreenshot: scrcpyDeviceHelpers.longScreenshot,
  restoreResolution: scrcpyDeviceHelpers.restoreResolution,
  setSizeFn: scrcpyDeviceHelpers.setSizeFn,
  /** 清理后台任务（与底部控制条「清理」对应） */
  clearTasks: scrcpyDeviceHelpers.clearTasks,
  openSetting: scrcpyDeviceHelpers.openSetting,
  volumeFn: scrcpyDeviceHelpers.volumeFn,
  goUrl: scrcpyDeviceHelpers.goUrl,
});
</script>

<template>
  <div
    class="scrcpy_box"
    :class="{
      scrcpy_box_embedded: embedded,
      scrcpy_box_embedded_large: embedded && largeScreen,
      'scrcpy_box_embedded_h-full': aspectRatio < 1,
    }"
  >
    <div
      v-if="connectionState !== 'connected'"
      class="loading-container"
      :class="{ 'loading-container--large': largeScreen }"
    >
      <template v-if="connectionState === 'connectedTrue'">
        <div class="status-container" @click.stop @dblclick.stop="dblclick">
          <template v-if="occupyInfo.action == 'timeout'">
            <div class="status-icon timeout">⏰</div>
            <div class="status-text">{{ t('scrcpy.deviceTimeout') }}</div>
            <div class="status-action">
              {{ t('scrcpy.doubleClickToReconnect') }}
            </div>
          </template>
          <template v-else>
            <div class="status-icon occupied">👤</div>
            <div class="status-text">
              {{ occupyInfo.userName }} <br />
              {{ t('scrcpy.userIsUsing') }}
            </div>
            <div class="status-action">
              {{ t('scrcpy.doubleClickToOccupy') }}
            </div>
          </template>
        </div>
      </template>
      <template v-else>
        <div
          class="loading-spinner"
          v-show="
            !statusFetchFailed &&
            !adbConnectFailed &&
            powerUiState !== 'OFFLINE' &&
            powerUiState !== 'STOPPING'
          "
        ></div>
        <div class="loading-text">
          <!-- 优先级：实时电源状态 → 必填字段 → 连接失败 → 连接中 -->
          <template v-if="powerUiState === 'OFFLINE'">
            {{ t('scrcpy.deviceOffline') }}
          </template>
          <template v-else-if="powerUiState === 'STOPPING'">
            {{ t('scrcpy.poweringOff') }}
          </template>
          <template v-else-if="powerUiState === 'STARTING'">
            {{
              powerOvertime
                ? t('scrcpy.poweringOvertime')
                : t('scrcpy.poweringOn')
            }}
          </template>
          <template v-else-if="device && !device.deviceIp">
            {{ t('scrcpy.noDeviceIp') }}
          </template>
          <template v-else-if="device && !device.connIp">
            {{ t('scrcpy.noConnIp') }}
          </template>
          <template v-else-if="adbConnectFailed">
            {{ t('scrcpy.adbConnectFailed') }}
          </template>
          <template v-else-if="statusFetchFailed">
            {{ t('scrcpy.deviceAbnormal') }}<br />
            {{ t('scrcpy.forceRefresh') }}
          </template>
          <template v-else>
            {{ t('scrcpy.connectingDevice') }}
          </template>
        </div>
        <button
          v-if="
            adbConnectFailed ||
            statusFetchFailed ||
            connectionState === 'error' ||
            powerUiState === 'OFFLINE'
          "
          type="button"
          style="
            margin-top: 10px;
            padding: 4px 12px;
            border: 1px solid #409eff;
            border-radius: 6px;
            background: #fff;
            color: #409eff;
            font-size: 12px;
            cursor: pointer;
          "
          @click.stop="askAiRecoverProjection()"
        >
          AI 帮助恢复
        </button>
      </template>
    </div>

    <FileManagerDrawer v-if="!embedded" :device="device" />

    <RenderContainer
      ref="renderRef"
      :classes="classes"
      :container-style="containerStyle"
      @pointerdown="handlePointerDown"
      @pointermove="handlePointerMove"
      @pointerup="handlePointerUp"
      @pointercancel="handlePointerUp"
      @contextmenu="handleContextMenu"
      @wheel="handleWheel"
      @pointerenter="handlePointerEnter"
      @pointerleave="handlePointerLeave"
    />
  </div>
</template>

<style lang="scss" scoped>
@use './css/index.scss';
</style>
