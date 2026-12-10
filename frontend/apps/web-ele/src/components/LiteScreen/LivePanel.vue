<script setup lang="ts">
/**
 * 设备直播（Lite 设备右侧栏 / 大屏「更多」菜单共用）。
 *
 * 链路：本机 OBS → 本机内置流媒体服务（RTMP 收流）→ 设备用 `dg av write` 把画面拉进摄像头/麦克风；
 * 这里通过后端转发的 HTTP-FLV（WebSocket）预览这一路流。
 *
 * 只读边界：预览/状态是只读的；开始/停止直播、安装/升级 AV 插件都会向设备写指令，
 * 所以一律先弹「确认指令」对话框，把 adb 目标、指令和参数完整展示给用户，确认后才调用后端。
 */
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';
import flvjs from 'flv.js';

import obs1Image from '#/assets/image/OBS1.jpg';
import obs2Image from '#/assets/image/OBS2.jpg';
import obs3Image from '#/assets/image/OBS3.jpg';

import { toolsGet, toolsPost } from './tools-api';

const props = withDefaults(
  defineProps<{
    deviceId: number | string;
    modelValue?: boolean;
    /** 设备展示名，用在标题和确认对话框里 */
    title?: string;
  }>(),
  { modelValue: false, title: '' },
);
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>();

interface LiveServer {
  error?: string;
  flvPort?: number;
  host?: string;
  ready: boolean;
  rtmpBase?: string;
  rtmpPort?: number;
}
interface LiveDevice {
  available: boolean;
  error?: string;
  target?: string;
}
interface LiveStatus {
  commands: Record<string, string>;
  device: LiveDevice;
  obs: { key?: string; server?: string };
  publishing: boolean;
  pushing: boolean;
  server: LiveServer;
  streamKey: string;
}

const open = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v),
});

const status = ref<LiveStatus | null>(null);
const streamKey = ref('');
const busy = ref(false);
const loading = ref(false);
const videoRef = ref<HTMLVideoElement | null>(null);
const frameRef = ref<HTMLElement | null>(null);
const fullscreen = ref(false);
const obsTabs = computed(() => [
  {
    key: '1',
    label: $t('fileManager.drawer.OBSAddressConfig'),
    url: obs1Image,
  },
  { key: '2', label: $t('fileManager.drawer.OBSQualityConfig'), url: obs2Image },
  { key: '3', label: $t('fileManager.drawer.OBSAudioConfig'), url: obs3Image },
]);
const obsImages = computed(() => obsTabs.value.map((t) => t.url));

/** 确认对话框：要下发给设备的写操作 */
const confirmState = ref<null | {
  command: string;
  intro: string;
  run: () => Promise<void>;
  target: string;
  title: string;
}>(null);
const confirmOpen = ref(false);
const confirmBusy = ref(false);

let player: any = null;
let pollTimer: ReturnType<typeof setInterval> | null = null;
let tickTimer: ReturnType<typeof setInterval> | null = null;

/** 没绑定设备的账号设备 ID 是占位符 '-'，不能拿去请求直播接口 */
const validId = computed(() => /^\d+$/.test(String(props.deviceId ?? '')));
const deviceReady = computed(() => !!status.value?.device.available);
const serverReady = computed(() => !!status.value?.server.ready);
const pushing = computed(() => !!status.value?.pushing);
const publishing = computed(() => !!status.value?.publishing);
const keyValid = computed(() => /^[A-Za-z0-9_-]{1,64}$/.test(streamKey.value));
const canStart = computed(
  () => serverReady.value && deviceReady.value && !pushing.value && keyValid.value,
);
const canStop = computed(
  () => deviceReady.value && (pushing.value || publishing.value),
);
const deviceName = computed(() => props.title || String(props.deviceId ?? ''));
const target = computed(() => status.value?.device.target || '');

// ---------------------------------------------------------------- 开播计时

const seconds = ref(0);
const elapsed = computed(() => {
  const m = Math.floor(seconds.value / 60);
  const s = seconds.value % 60;
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
});
function startTick() {
  stopTick();
  tickTimer = setInterval(() => (seconds.value += 1), 1000);
}
function stopTick() {
  if (tickTimer) clearInterval(tickTimer);
  tickTimer = null;
}
watch(pushing, (v) => {
  if (v) {
    startTick();
  } else {
    stopTick();
    seconds.value = 0;
  }
});

// ---------------------------------------------------------------- 状态轮询

async function refresh() {
  if (!validId.value) return;
  try {
    // 带上当前填写的推流码：后端据此生成「开始直播」指令，确认框里展示的就是真正要执行的指令
    const r = await toolsGet<LiveStatus>(
      props.deviceId,
      '/live/status',
      streamKey.value ? { key: streamKey.value } : {},
    );
    if (r.code === 200 && r.data) {
      const first = !status.value;
      status.value = r.data;
      // 首次打开用后端给的默认推流码；之后保留用户输入
      if (first || !streamKey.value) streamKey.value = r.data.streamKey;
    } else if (loading.value) {
      ElMessage.error(r.msg || $t('live.statusFailed'));
    }
  } catch (error: any) {
    if (loading.value) ElMessage.error(error?.message || $t('live.statusFailed'));
  }
  syncPlayer();
}

function startPolling() {
  stopPolling();
  pollTimer = setInterval(refresh, 3000);
  void refresh();
}
function stopPolling() {
  if (pollTimer) clearInterval(pollTimer);
  pollTimer = null;
}

// ---------------------------------------------------------------- 预览播放（只读）

function destroyPlayer() {
  if (!player) return;
  const p = player;
  player = null;
  try {
    p.pause?.();
    p.unload?.();
    p.detachMediaElement?.();
    p.destroy?.();
  } catch {
    // 播放器已经销毁
  }
}

/** 有流就放，没流就停；flv.js 走 WebSocket（后端把内置流媒体服务的 HTTP-FLV 转过来）。 */
async function syncPlayer() {
  if (!open.value) return;
  if (!publishing.value) {
    destroyPlayer();
    return;
  }
  if (player) return;
  if (!flvjs.isSupported()) {
    ElMessage.error($t('live.previewUnsupported'));
    return;
  }
  const r = await toolsGet<{ path: string }>(props.deviceId, '/live/preview', {
    key: streamKey.value,
  });
  if (r.code !== 200 || !r.data?.path) return;
  await nextTick();
  const el = videoRef.value;
  if (!el || player) return;
  const ws = `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}${r.data.path}`;
  player = (flvjs as any).createPlayer(
    { isLive: true, type: 'flv', url: ws },
    {
      enableStashBuffer: false,
      fixAudioTimestampGap: false,
      lazyLoad: false,
      stashInitialSize: 128,
    },
  );
  player.on((flvjs as any).Events.ERROR, () => destroyPlayer());
  player.attachMediaElement(el);
  player.load();
  player.play().catch(() => {
    // 自动播放被拦时用户点一下播放按钮；没有声音不影响预览
  });
}

/** 预览全屏（只放大画面，不动设备）。 */
async function toggleFullscreen() {
  const el = frameRef.value;
  if (!el) return;
  try {
    if (document.fullscreenElement) {
      await document.exitFullscreen();
    } else {
      await el.requestFullscreen();
    }
  } catch {
    // 全屏被拒时保持原样
  }
}
function onFullscreenChange() {
  fullscreen.value = document.fullscreenElement === frameRef.value;
}

// ---------------------------------------------------------------- 设备写操作（先确认）

function askConfirm(opts: {
  command: string;
  intro: string;
  run: () => Promise<void>;
  title: string;
}) {
  if (!status.value?.device.target) {
    ElMessage.warning(
      $t('live.deviceUnavailable', {
        msg: status.value?.device.error || '-',
      }),
    );
    return;
  }
  confirmState.value = { ...opts, target: status.value.device.target };
  confirmOpen.value = true;
}

async function runConfirm() {
  if (!confirmState.value) return;
  confirmBusy.value = true;
  try {
    await confirmState.value.run();
    confirmOpen.value = false;
  } finally {
    confirmBusy.value = false;
  }
}

function confirmIntro() {
  return $t('live.confirmIntro', { device: deviceName.value });
}

async function startLive() {
  // 用当前输入框里的推流码拼指令（后端 start 也是用这个码），确认框展示的必须和真正下发的一致
  const base = status.value?.server.rtmpBase;
  const command = base
    ? `dg av write -v ${base}/${streamKey.value}`
    : status.value?.commands?.start;
  if (!command) return;
  askConfirm({
    command,
    intro: confirmIntro(),
    title: $t('live.start'),
    run: async () => {
      busy.value = true;
      try {
        const r = await toolsPost(props.deviceId, '/live/start', {
          streamKey: streamKey.value,
        });
        const data: any = r.data;
        if (r.code === 200 && data?.success) {
          ElMessage.success(data.message || $t('live.startOk'));
        } else {
          ElMessage.error(data?.message || $t('live.startFail', { msg: r.msg }));
        }
        await refresh();
      } finally {
        busy.value = false;
      }
    },
  });
}

async function stopLive() {
  const command = status.value?.commands?.stop;
  if (!command) return;
  askConfirm({
    command,
    intro: confirmIntro(),
    title: $t('live.stop'),
    run: async () => {
      busy.value = true;
      try {
        const r = await toolsPost(props.deviceId, '/live/stop', {});
        const data: any = r.data;
        if (r.code === 200 && data?.success) {
          ElMessage.success(data.message || $t('live.stopOk'));
        } else {
          ElMessage.error(data?.message || $t('live.stopFail', { msg: r.msg }));
        }
        await refresh();
      } finally {
        busy.value = false;
      }
    },
  });
}

async function avPlugin(op: 'install' | 'upgrade') {
  const command =
    status.value?.commands?.[op === 'install' ? 'installAv' : 'upgradeAv'];
  if (!command) return;
  askConfirm({
    command,
    intro: confirmIntro(),
    title: op === 'install' ? $t('live.avInstall') : $t('live.avUpgrade'),
    run: async () => {
      busy.value = true;
      try {
        const r = await toolsPost(props.deviceId, '/live/av', { op });
        const data: any = r.data;
        if (r.code === 200 && data?.success) {
          ElMessage.success(data.message || $t('live.avOk'));
        } else {
          ElMessage.error(data?.message || $t('live.avFail', { msg: r.msg }));
        }
        await refresh();
      } finally {
        busy.value = false;
      }
    },
  });
}

async function copy(text?: string) {
  if (!text) return;
  try {
    await navigator.clipboard.writeText(text);
    ElMessage.success($t('live.copied'));
  } catch {
    ElMessage.warning(text);
  }
}

// ---------------------------------------------------------------- 开关

watch(
  () => props.modelValue,
  async (v) => {
    if (v) {
      loading.value = true;
      status.value = null;
      streamKey.value = '';
      await refresh();
      loading.value = false;
      startPolling();
    } else {
      stopPolling();
      stopTick();
      destroyPlayer();
    }
  },
);

onMounted(() => {
  document.addEventListener('fullscreenchange', onFullscreenChange);
});

onBeforeUnmount(() => {
  stopPolling();
  stopTick();
  destroyPlayer();
  document.removeEventListener('fullscreenchange', onFullscreenChange);
});
</script>

<template>
  <el-drawer
    v-model="open"
    append-to-body
    destroy-on-close
    direction="rtl"
    :with-header="false"
    size="600px"
    class="live-drawer"
  >
    <div class="live">
      <!-- 头部：直播标识 + 设备名 + adb 目标 -->
      <header class="live-head">
        <div class="live-head__mark">
          <svg aria-hidden="true" viewBox="0 0 24 24">
            <path
              d="M4.5 7.5a2 2 0 0 1 2-2h7a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2z"
            />
            <path d="m17.5 9.8 3-1.8v8l-3-1.8" />
          </svg>
        </div>
        <div class="live-head__meta">
          <h2>{{ $t('live.title') }}</h2>
          <p>
            {{ deviceName }}
            <span v-if="target" class="live-head__target">· {{ target }}</span>
          </p>
        </div>
        <button
          class="live-head__close"
          type="button"
          :aria-label="$t('live.close')"
          @click="open = false"
        >
          <svg aria-hidden="true" viewBox="0 0 24 24">
            <path d="m6 6 12 12M18 6 6 18" />
          </svg>
        </button>
      </header>

      <div v-loading="loading" class="live-body">
        <el-alert
          v-if="!validId"
          :closable="false"
          :title="$t('live.noDevice')"
          show-icon
          type="error"
        />
        <el-alert
          v-if="status && !serverReady"
          :closable="false"
          :title="
            $t('live.serverDisabled', {
              msg: status.server.error || $t('live.serverNotReady'),
            })
          "
          show-icon
          type="warning"
        />
        <el-alert
          v-if="status && !deviceReady"
          :closable="false"
          :title="
            $t('live.deviceUnavailable', {
              msg: status.device.error || '-',
            })
          "
          show-icon
          type="error"
        />

        <!-- 三个状态块：服务 / 设备 / 推流 -->
        <div class="live-stats">
          <div class="live-stat">
            <span
              class="live-dot"
              :class="serverReady ? 'live-dot--ok' : 'live-dot--off'"
            ></span>
            <div class="live-stat__text">
              <small>{{ $t('live.statusService') }}</small>
              <strong>{{
                serverReady ? $t('live.serverReady') : $t('live.serverNotReady')
              }}</strong>
            </div>
          </div>
          <div class="live-stat">
            <span
              class="live-dot"
              :class="deviceReady ? 'live-dot--ok' : 'live-dot--off'"
            ></span>
            <div class="live-stat__text">
              <small>{{ $t('live.statusDevice') }}</small>
              <strong>{{
                deviceReady ? $t('live.deviceLinked') : $t('live.deviceMissing')
              }}</strong>
            </div>
          </div>
          <div class="live-stat">
            <span
              class="live-dot"
              :class="pushing ? 'live-dot--live' : 'live-dot--off'"
            ></span>
            <div class="live-stat__text">
              <small>{{ $t('live.statusStream') }}</small>
              <strong>{{ pushing ? $t('live.onAir') : $t('live.offAir') }}</strong>
            </div>
          </div>
        </div>

        <!-- 画面：有流就播放，并盖 LIVE 角标 -->
        <section class="live-hero">
          <div ref="frameRef" class="live-hero__frame">
            <video
              v-show="publishing"
              ref="videoRef"
              autoplay
              class="live-video"
              controls
              muted
              playsinline
            ></video>
            <template v-if="publishing">
              <span class="live-badge">
                <i class="live-badge__dot"></i>
                LIVE<span v-if="pushing" class="live-badge__time">{{
                  elapsed
                }}</span>
              </span>
              <button
                class="live-hero__full"
                type="button"
                :title="$t('live.previewFullscreen')"
                @click="toggleFullscreen"
              >
                <svg aria-hidden="true" viewBox="0 0 24 24">
                  <path
                    :d="
                      fullscreen
                        ? 'M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5'
                        : 'M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5'
                    "
                  />
                </svg>
              </button>
            </template>
            <div v-if="!publishing" class="live-hero__empty">
              <div class="live-hero__empty-icon">
                <svg aria-hidden="true" viewBox="0 0 24 24">
                  <rect height="12" rx="2" width="18" x="3" y="6" />
                  <path d="m10 10 5 2-5 2z" />
                </svg>
              </div>
              <strong>{{ $t('live.previewEmptyTitle') }}</strong>
              <p>{{ $t('live.previewEmptyDesc') }}</p>
            </div>
          </div>
        </section>

        <!-- 主操作 -->
        <div class="live-cta">
          <button
            class="live-btn live-btn--primary"
            :disabled="!canStart"
            type="button"
            @click="startLive"
          >
            <svg aria-hidden="true" viewBox="0 0 24 24">
              <path d="M8 5.5v13l11-6.5z" />
            </svg>
            {{ $t('live.start') }}
          </button>
          <button
            class="live-btn live-btn--danger"
            :disabled="!canStop"
            type="button"
            @click="stopLive"
          >
            <svg aria-hidden="true" viewBox="0 0 24 24">
              <rect height="10" rx="1.5" width="10" x="7" y="7" />
            </svg>
            {{ $t('live.stop') }}
          </button>
        </div>

        <!-- 推流设置 -->
        <section class="live-card">
          <div class="live-card__head">
            <h3>{{ $t('live.streamCardTitle') }}</h3>
            <span class="live-card__hint">{{ $t('live.obsShort') }}</span>
          </div>
          <div class="live-field">
            <span class="live-field__label">{{ $t('live.pushServer') }}</span>
            <div class="live-field__value">
              <code class="live-code">{{
                status?.server.rtmpBase || '-'
              }}</code>
              <button
                class="live-icon-btn"
                :disabled="!serverReady"
                type="button"
                :title="$t('live.copy')"
                @click="copy(status?.server.rtmpBase)"
              >
                <svg aria-hidden="true" viewBox="0 0 24 24">
                  <rect height="11" rx="2" width="11" x="9" y="9" />
                  <path d="M5 15V6a2 2 0 0 1 2-2h9" />
                </svg>
              </button>
            </div>
          </div>
          <div class="live-field">
            <span class="live-field__label">{{ $t('live.streamKey') }}</span>
            <div class="live-field__value">
              <el-input
                v-model="streamKey"
                :disabled="pushing"
                maxlength="64"
                placeholder="callfans"
                size="small"
              />
              <button
                class="live-icon-btn"
                :disabled="!keyValid"
                type="button"
                :title="$t('live.copy')"
                @click="copy(streamKey)"
              >
                <svg aria-hidden="true" viewBox="0 0 24 24">
                  <rect height="11" rx="2" width="11" x="9" y="9" />
                  <path d="M5 15V6a2 2 0 0 1 2-2h9" />
                </svg>
              </button>
            </div>
          </div>
          <p class="live-note">{{ $t('live.obsTip') }}</p>
        </section>

        <!-- AV 插件 -->
        <section class="live-card live-card--split">
          <div class="live-card__main">
            <h3>{{ $t('live.pluginTitle') }}</h3>
            <p class="live-note">{{ $t('live.avTip') }}</p>
          </div>
          <div class="live-card__aside">
            <button
              class="live-chip"
              :disabled="!deviceReady"
              type="button"
              @click="avPlugin('install')"
            >
              {{ $t('live.avInstall') }}
            </button>
            <button
              class="live-chip"
              :disabled="!deviceReady"
              type="button"
              @click="avPlugin('upgrade')"
            >
              {{ $t('live.avUpgrade') }}
            </button>
          </div>
        </section>

        <!-- OBS 配置 -->
        <section class="live-card">
          <div class="live-card__head">
            <h3>{{ $t('live.obsTitle') }}</h3>
            <span class="live-card__hint">{{
              $t('live.obsClickToZoom')
            }}</span>
          </div>
          <div class="live-obs">
            <figure v-for="tab in obsTabs" :key="tab.key" class="live-obs__item">
              <el-image
                :alt="tab.label"
                fit="cover"
                :preview-src-list="obsImages"
                preview-teleported
                :src="tab.url"
              />
              <figcaption>{{ tab.label }}</figcaption>
            </figure>
          </div>
        </section>

        <p class="live-foot">
          <svg aria-hidden="true" viewBox="0 0 24 24">
            <circle cx="12" cy="12" r="9" />
            <path d="M12 11v5M12 7.6v.2" />
          </svg>
          {{ $t('live.readonlyTip') }}
        </p>
      </div>
    </div>

    <!-- 设备写操作确认：完整展示 adb 目标、指令与参数 -->
    <el-dialog
      v-model="confirmOpen"
      append-to-body
      class="live-confirm-dialog"
      :close-on-click-modal="false"
      :show-close="false"
      :title="confirmState?.title || $t('live.confirmTitle')"
      width="560px"
    >
      <div class="live-confirm">
        <div class="live-confirm__intro">
          <span class="live-confirm__warn">
            <svg aria-hidden="true" viewBox="0 0 24 24">
              <path d="M12 3.5 21 19H3z" />
              <path d="M12 9.5v4M12 16.6v.2" />
            </svg>
          </span>
          <p>{{ confirmState?.intro }}</p>
        </div>
        <div class="live-confirm__row">
          <span class="live-field__label">{{ $t('live.confirmTarget') }}</span>
          <code class="live-chip-code">{{ confirmState?.target }}</code>
        </div>
        <div class="live-confirm__term">
          <div class="live-confirm__term-bar">
            <span>adb shell</span>
            <button
              class="live-icon-btn live-icon-btn--dark"
              type="button"
              :title="$t('live.copyCommand')"
              @click="copy(confirmState?.command)"
            >
              <svg aria-hidden="true" viewBox="0 0 24 24">
                <rect height="11" rx="2" width="11" x="9" y="9" />
                <path d="M5 15V6a2 2 0 0 1 2-2h9" />
              </svg>
            </button>
          </div>
          <pre>{{ confirmState?.command }}</pre>
        </div>
        <p class="live-confirm__tip">{{ $t('live.confirmWarning') }}</p>
      </div>
      <template #footer>
        <button
          class="live-btn live-btn--ghost"
          type="button"
          @click="confirmOpen = false"
        >
          {{ $t('live.confirmCancel') }}
        </button>
        <button
          class="live-btn live-btn--primary live-btn--sm"
          :disabled="confirmBusy"
          type="button"
          @click="runConfirm"
        >
          {{ $t('live.confirmRun') }}
        </button>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<style scoped>
/* 抽屉自带内边距，自己排版就关掉 */
.live-drawer :deep(.el-drawer__body) {
  padding: 0;
}

/* 整体：极光主题下的浅色卡片语言——细描边、柔和底色、靛蓝主色 */
.live {
  display: flex;
  flex-direction: column;
  height: 100%;
  color: var(--el-text-color-primary, #0f172a);
}

/* ---------------- 头部 ---------------- */
.live-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 20px 24px 18px;
  border-bottom: 1px solid var(--el-border-color-lighter, #eef0f3);
}
.live-head__mark {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: 12px;
  background: linear-gradient(135deg, #4f46e5, #7c3aed);
  box-shadow: 0 6px 16px rgb(79 70 229 / 24%);
}
.live-head__mark svg {
  width: 22px;
  height: 22px;
  fill: none;
  stroke: #fff;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 1.8;
}
.live-head__meta {
  flex: 1;
  min-width: 0;
}
.live-head__meta h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  letter-spacing: 0.2px;
}
.live-head__meta p {
  overflow: hidden;
  margin: 2px 0 0;
  color: var(--el-text-color-secondary, #64748b);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.live-head__target {
  color: var(--el-text-color-secondary, #94a3b8);
}
.live-head__close {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border: 0;
  border-radius: 9px;
  background: transparent;
  color: var(--el-text-color-secondary, #64748b);
  cursor: pointer;
  transition: background 0.15s ease;
}
.live-head__close:hover {
  background: var(--el-fill-color-light, #f1f5f9);
}
.live-head__close svg {
  width: 18px;
  height: 18px;
  fill: none;
  stroke: currentcolor;
  stroke-linecap: round;
  stroke-width: 1.8;
}

/* ---------------- 内容 ---------------- */
.live-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 16px;
  padding: 20px 24px 28px;
  overflow-y: auto;
}

/* 状态三块 */
.live-stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}
.live-stat {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 14px;
  border: 1px solid var(--el-border-color-lighter, #eef0f3);
  border-radius: 12px;
  background: var(--el-bg-color, #fff);
}
.live-dot {
  flex: none;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #cbd5e1;
}
.live-dot--ok {
  background: #10b981;
  box-shadow: 0 0 0 3px rgb(16 185 129 / 16%);
}
.live-dot--live {
  background: #ef4444;
  box-shadow: 0 0 0 3px rgb(239 68 68 / 18%);
  animation: live-pulse 1.6s ease-in-out infinite;
}
.live-dot--off {
  background: #cbd5e1;
}
@keyframes live-pulse {
  0%,
  100% {
    box-shadow: 0 0 0 3px rgb(239 68 68 / 12%);
  }
  50% {
    box-shadow: 0 0 0 5px rgb(239 68 68 / 22%);
  }
}
.live-stat__text {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}
.live-stat__text small {
  color: var(--el-text-color-secondary, #94a3b8);
  font-size: 11px;
}
.live-stat__text strong {
  overflow: hidden;
  font-size: 13px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 预览 */
.live-hero__frame {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  width: 100%;
  aspect-ratio: 16 / 9;
  border: 1px solid rgb(15 23 42 / 8%);
  border-radius: 14px;
  background:
    radial-gradient(circle at 30% 20%, rgb(124 58 237 / 10%), transparent 45%),
    #0b1220;
}
.live-video {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
  background: #000;
}
.live-badge {
  position: absolute;
  top: 12px;
  left: 12px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border-radius: 999px;
  background: rgb(12 18 28 / 72%);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.8px;
  backdrop-filter: blur(6px);
}
.live-badge__dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #ef4444;
  animation: live-blink 1.4s ease-in-out infinite;
}
.live-badge__time {
  color: rgb(255 255 255 / 76%);
  font-variant-numeric: tabular-nums;
  font-weight: 500;
  letter-spacing: 0.4px;
}
@keyframes live-blink {
  0%,
  100% {
    opacity: 1;
  }
  50% {
    opacity: 0.35;
  }
}
.live-hero__full {
  position: absolute;
  top: 10px;
  right: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border: 0;
  border-radius: 9px;
  background: rgb(12 18 28 / 65%);
  color: #fff;
  cursor: pointer;
  opacity: 0;
  transition: opacity 0.15s ease;
}
.live-hero__frame:hover .live-hero__full {
  opacity: 1;
}
.live-hero__full svg {
  width: 16px;
  height: 16px;
  fill: none;
  stroke: currentcolor;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 1.9;
}
.live-hero__empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 24px;
  color: rgb(226 232 240 / 82%);
  text-align: center;
}
.live-hero__empty-icon {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 46px;
  height: 46px;
  margin-bottom: 4px;
  border: 1px solid rgb(148 163 184 / 24%);
  border-radius: 14px;
  background: rgb(148 163 184 / 8%);
}
.live-hero__empty-icon svg {
  width: 22px;
  height: 22px;
  fill: none;
  stroke: currentcolor;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 1.7;
}
.live-hero__empty strong {
  font-size: 13px;
  font-weight: 600;
}
.live-hero__empty p {
  margin: 0;
  color: rgb(148 163 184 / 85%);
  font-size: 12px;
}

/* 主操作按钮 */
.live-cta {
  display: grid;
  grid-template-columns: 1.4fr 1fr;
  gap: 10px;
}
.live-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 44px;
  padding: 0 18px;
  border: 1px solid transparent;
  border-radius: 11px;
  background: transparent;
  color: var(--el-text-color-primary, #0f172a);
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition:
    filter 0.15s ease,
    background 0.15s ease,
    border-color 0.15s ease,
    transform 0.1s ease;
}
.live-btn svg {
  width: 17px;
  height: 17px;
  fill: currentcolor;
  stroke: currentcolor;
  stroke-linecap: round;
  stroke-linejoin: round;
}
.live-btn:active:not(:disabled) {
  transform: translateY(1px);
}
.live-btn:disabled {
  cursor: not-allowed;
  filter: saturate(0.6);
  opacity: 0.45;
}
.live-btn--primary {
  background: linear-gradient(135deg, #4f46e5, #7c3aed);
  color: #fff;
  box-shadow: 0 8px 20px rgb(79 70 229 / 22%);
}
.live-btn--primary:hover:not(:disabled) {
  filter: brightness(1.05);
}
.live-btn--danger {
  border-color: rgb(239 68 68 / 32%);
  background: rgb(239 68 68 / 6%);
  color: #dc2626;
}
.live-btn--danger:hover:not(:disabled) {
  background: rgb(239 68 68 / 12%);
}
.live-btn--ghost {
  height: 38px;
  padding: 0 16px;
  border-color: var(--el-border-color, #e2e8f0);
  background: transparent;
  color: var(--el-text-color-regular, #475569);
  font-weight: 500;
}
.live-btn--ghost:hover {
  background: var(--el-fill-color-light, #f8fafc);
}
.live-btn--sm {
  height: 38px;
  padding: 0 18px;
  font-size: 13px;
}

/* 卡片 */
.live-card {
  padding: 16px;
  border: 1px solid var(--el-border-color-lighter, #eef0f3);
  border-radius: 14px;
  background: var(--el-bg-color, #fff);
}
.live-card__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.live-card__head h3,
.live-card h3 {
  margin: 0;
  font-size: 13px;
  font-weight: 600;
}
.live-card__hint {
  color: var(--el-text-color-secondary, #94a3b8);
  font-size: 11px;
}
.live-card--split {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.live-card__main {
  min-width: 0;
}
.live-card__aside {
  display: flex;
  flex: none;
  gap: 8px;
}
.live-field {
  display: grid;
  grid-template-columns: 92px minmax(0, 1fr);
  align-items: center;
  gap: 12px;
  margin-bottom: 10px;
}
.live-field__label {
  color: var(--el-text-color-secondary, #64748b);
  font-size: 12px;
}
.live-field__value {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}
.live-code {
  overflow: hidden;
  flex: 1;
  padding: 7px 10px;
  border: 1px solid var(--el-border-color-lighter, #eef0f3);
  border-radius: 8px;
  background: var(--el-fill-color-light, #f8fafc);
  color: var(--el-text-color-regular, #334155);
  font-family: ui-monospace, sfmono-regular, menlo, monospace;
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.live-icon-btn {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border: 1px solid var(--el-border-color-lighter, #eef0f3);
  border-radius: 8px;
  background: var(--el-bg-color, #fff);
  color: var(--el-text-color-secondary, #64748b);
  cursor: pointer;
  transition: background 0.15s ease;
}
.live-icon-btn:hover:not(:disabled) {
  background: var(--el-fill-color-light, #f1f5f9);
  color: var(--brand, #4f46e5);
}
.live-icon-btn:disabled {
  cursor: not-allowed;
  opacity: 0.4;
}
.live-icon-btn svg {
  width: 15px;
  height: 15px;
  fill: none;
  stroke: currentcolor;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 1.7;
}
.live-icon-btn--dark {
  border-color: rgb(148 163 184 / 22%);
  background: transparent;
  color: #cbd5e1;
}
.live-icon-btn--dark:hover {
  background: rgb(148 163 184 / 14%);
  color: #fff;
}
.live-note {
  margin: 8px 0 0;
  color: var(--el-text-color-secondary, #94a3b8);
  font-size: 12px;
  line-height: 1.7;
}
.live-chip {
  height: 32px;
  padding: 0 14px;
  border: 1px solid var(--el-border-color-lighter, #e2e8f0);
  border-radius: 999px;
  background: transparent;
  color: var(--el-text-color-regular, #334155);
  font-size: 12px;
  cursor: pointer;
  transition:
    background 0.15s ease,
    border-color 0.15s ease;
}
.live-chip:hover:not(:disabled) {
  border-color: rgb(79 70 229 / 45%);
  background: rgb(79 70 229 / 6%);
  color: var(--brand, #4f46e5);
}
.live-chip:disabled {
  cursor: not-allowed;
  opacity: 0.45;
}

/* OBS 配置缩略图 */
.live-obs {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}
.live-obs__item {
  margin: 0;
  overflow: hidden;
  border: 1px solid var(--el-border-color-lighter, #eef0f3);
  border-radius: 10px;
  background: var(--el-fill-color-light, #f8fafc);
}
.live-obs__item :deep(.el-image) {
  display: block;
  width: 100%;
  aspect-ratio: 4 / 3;
}
.live-obs__item figcaption {
  padding: 7px 9px;
  color: var(--el-text-color-secondary, #64748b);
  font-size: 11px;
  white-space: nowrap;
  text-overflow: ellipsis;
  overflow: hidden;
}

/* 底部只读提示 */
.live-foot {
  display: flex;
  gap: 6px;
  align-items: flex-start;
  margin: 2px 0 0;
  color: var(--el-text-color-secondary, #94a3b8);
  font-size: 11px;
  line-height: 1.7;
}
.live-foot svg {
  flex: none;
  width: 13px;
  height: 13px;
  margin-top: 2px;
  fill: none;
  stroke: currentcolor;
  stroke-linecap: round;
  stroke-width: 1.7;
}

/* ---------------- 确认弹窗 ---------------- */
.live-confirm {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.live-confirm__intro {
  display: flex;
  gap: 10px;
  align-items: flex-start;
  padding: 12px 14px;
  border-radius: 10px;
  background: rgb(245 158 11 / 8%);
}
.live-confirm__intro p {
  margin: 0;
  color: var(--el-text-color-regular, #475569);
  font-size: 13px;
  line-height: 1.7;
}
.live-confirm__warn {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  border-radius: 7px;
  background: rgb(245 158 11 / 16%);
  color: #b45309;
}
.live-confirm__warn svg {
  width: 14px;
  height: 14px;
  fill: none;
  stroke: currentcolor;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 1.8;
}
.live-confirm__row {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
}
.live-chip-code {
  padding: 4px 10px;
  border-radius: 999px;
  background: var(--el-fill-color-light, #f1f5f9);
  color: var(--el-text-color-regular, #334155);
  font-family: ui-monospace, sfmono-regular, menlo, monospace;
  font-size: 12px;
}
.live-confirm__term {
  overflow: hidden;
  border-radius: 11px;
  background: #0b1220;
}
.live-confirm__term-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 12px;
  border-bottom: 1px solid rgb(148 163 184 / 12%);
  color: #94a3b8;
  font-family: ui-monospace, sfmono-regular, menlo, monospace;
  font-size: 11px;
}
.live-confirm__term pre {
  margin: 0;
  padding: 14px;
  color: #6ee7b7;
  font-family: ui-monospace, sfmono-regular, menlo, monospace;
  font-size: 12.5px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-all;
}
.live-confirm__tip {
  margin: 0;
  color: var(--el-text-color-secondary, #94a3b8);
  font-size: 12px;
}
</style>