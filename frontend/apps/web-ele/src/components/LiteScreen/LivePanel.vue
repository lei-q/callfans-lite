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
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue';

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
    /** 设备展示名，用在确认对话框里 */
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
const obsTab = ref('1');
const obsTabs = computed(() => [
  {
    key: '1',
    label: $t('fileManager.drawer.OBSAddressConfig'),
    url: obs1Image,
  },
  { key: '2', label: $t('fileManager.drawer.OBSQualityConfig'), url: obs2Image },
  { key: '3', label: $t('fileManager.drawer.OBSAudioConfig'), url: obs3Image },
]);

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
  return $t('live.confirmIntro', { device: props.title || props.deviceId });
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
          ElMessage.error(
            data?.message || $t('live.startFail', { msg: r.msg }),
          );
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
  const command = status.value?.commands?.[op === 'install' ? 'installAv' : 'upgradeAv'];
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
      destroyPlayer();
    }
  },
);

onBeforeUnmount(() => {
  stopPolling();
  destroyPlayer();
});
</script>

<template>
  <el-drawer
    v-model="open"
    append-to-body
    destroy-on-close
    direction="rtl"
    :title="$t('live.title')"
    size="560px"
  >
    <div v-loading="loading" class="live-panel">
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

      <div class="live-status">
        <span class="live-label">{{ $t('live.server') }}</span>
        <el-tag :type="serverReady ? 'success' : 'info'" size="small">
          {{ serverReady ? $t('live.serverReady') : $t('live.serverNotReady') }}
        </el-tag>
        <!-- 这里表示「设备是不是在直播」（已下发过推流指令）；预览区另按流是否真的存在来显示 -->
        <el-tag
          class="live-status-tag"
          :type="pushing ? 'danger' : 'info'"
          effect="dark"
          size="small"
        >
          {{ pushing ? $t('live.liveOn') : $t('live.liveOff') }}
        </el-tag>
        <span v-if="serverReady" class="live-muted">
          {{ status?.server.rtmpBase }}
        </span>
      </div>

      <el-form label-width="120px" @submit.prevent>
        <el-form-item :label="$t('live.pushServer')">
          <el-input :model-value="status?.server.rtmpBase || ''" readonly>
            <template #append>
              <el-button
                :disabled="!serverReady"
                @click="copy(status?.server.rtmpBase)"
              >
                {{ $t('live.copy') }}
              </el-button>
            </template>
          </el-input>
        </el-form-item>
        <el-form-item :label="$t('live.streamKey')">
          <el-input
            v-model="streamKey"
            :disabled="pushing"
            maxlength="64"
            placeholder="callfans"
          />
        </el-form-item>
      </el-form>
      <p class="live-tip">{{ $t('live.obsTip') }}</p>

      <div class="live-preview">
        <div class="live-preview-head">
          <span class="live-label">{{ $t('live.preview') }}</span>
          <el-tag
            :type="publishing ? 'danger' : 'info'"
            effect="plain"
            size="small"
          >
            {{ publishing ? $t('live.liveOn') : $t('live.liveOff') }}
          </el-tag>
        </div>
        <video
          v-show="publishing"
          ref="videoRef"
          autoplay
          class="live-video"
          controls
          muted
          playsinline
        ></video>
        <div v-if="!publishing" class="live-empty">
          {{ $t('live.previewWaiting') }}
        </div>
      </div>

      <div class="live-actions">
        <el-button
          :disabled="!canStart"
          :loading="busy"
          type="primary"
          @click="startLive"
        >
          {{ $t('live.start') }}
        </el-button>
        <el-button
          :disabled="!canStop"
          :loading="busy"
          type="danger"
          @click="stopLive"
        >
          {{ $t('live.stop') }}
        </el-button>
      </div>
      <div class="live-actions live-actions--sub">
        <el-button :disabled="!deviceReady" size="small" @click="avPlugin('install')">
          {{ $t('live.avInstall') }}
        </el-button>
        <el-button :disabled="!deviceReady" size="small" @click="avPlugin('upgrade')">
          {{ $t('live.avUpgrade') }}
        </el-button>
      </div>
      <p class="live-tip">{{ $t('live.avTip') }}</p>
      <p class="live-tip live-tip--warn">{{ $t('live.readonlyTip') }}</p>

      <el-collapse>
        <el-collapse-item :title="$t('fileManager.drawer.OBSConfig')" name="obs">
          <el-tabs v-model="obsTab">
            <el-tab-pane
              v-for="tab in obsTabs"
              :key="tab.key"
              :label="tab.label"
              :name="tab.key"
            >
              <img :alt="tab.label" class="live-obs-img" :src="tab.url" />
            </el-tab-pane>
          </el-tabs>
        </el-collapse-item>
      </el-collapse>
    </div>

    <!-- 设备写操作确认：完整展示 adb 目标、指令与参数 -->
    <el-dialog
      v-model="confirmOpen"
      append-to-body
      :close-on-click-modal="false"
      :title="confirmState?.title || $t('live.confirmTitle')"
      width="540px"
    >
      <p class="live-confirm-intro">{{ confirmState?.intro }}</p>
      <div class="live-confirm-row">
        <span class="live-label">{{ $t('live.confirmTarget') }}</span>
        <code>{{ confirmState?.target }}</code>
      </div>
      <div class="live-confirm-row live-confirm-row--col">
        <span class="live-label">{{ $t('live.confirmCommand') }}</span>
        <pre class="live-confirm-cmd">{{ confirmState?.command }}</pre>
      </div>
      <template #footer>
        <el-button @click="confirmOpen = false">
          {{ $t('live.confirmCancel') }}
        </el-button>
        <el-button
          :loading="confirmBusy"
          type="primary"
          @click="runConfirm"
        >
          {{ $t('live.confirmRun') }}
        </el-button>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<style scoped>
.live-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-bottom: 16px;
}
.live-status {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}
.live-status-tag {
  margin-left: 4px;
}
.live-label {
  flex: none;
  color: var(--el-text-color-regular, #606266);
  font-size: 13px;
}
.live-muted {
  color: var(--el-text-color-secondary, #909399);
  font-size: 12px;
}
.live-tip {
  margin: 0;
  color: var(--el-text-color-secondary, #909399);
  font-size: 12px;
  line-height: 1.7;
}
.live-tip--warn {
  color: #b88230;
}
.live-preview {
  border: 1px solid var(--el-border-color-light, #e4e7ed);
  border-radius: 6px;
  overflow: hidden;
  background: #000;
}
.live-preview-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px;
  background: var(--el-fill-color-light, #f5f7fa);
}
.live-video {
  display: block;
  width: 100%;
  max-height: 320px;
  background: #000;
}
.live-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 140px;
  color: #bfbfbf;
  font-size: 13px;
}
.live-actions {
  display: flex;
  gap: 10px;
}
.live-actions--sub {
  margin-top: -4px;
}
.live-obs-img {
  display: block;
  width: 100%;
  height: auto;
}
.live-confirm-intro {
  margin: 0 0 12px;
  color: var(--el-text-color-regular, #606266);
  font-size: 13px;
  line-height: 1.7;
}
.live-confirm-row {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 10px;
  font-size: 13px;
}
.live-confirm-row--col {
  flex-direction: column;
  gap: 6px;
}
.live-confirm-cmd {
  width: 100%;
  margin: 0;
  padding: 10px 12px;
  border-radius: 4px;
  background: var(--el-fill-color-light, #f5f7fa);
  color: #c7254e;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>