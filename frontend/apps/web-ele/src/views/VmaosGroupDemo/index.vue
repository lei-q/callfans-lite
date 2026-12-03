<script setup lang="ts">
import type { ControlledSdk } from './controlled-sdk';

import type { GroupBundle, GroupFollowerTicket } from '#/utils/group-ticket';

import {
  computed,
  onBeforeUnmount,
  onMounted,
  ref,
  shallowRef,
  watch,
} from 'vue';

import {
  ChannelDataType,
  ControlGroupClient,
  InputData,
  TouchData,
  WebRtcSdk,
} from '@vmaos/webrtc-sdk';
import { ElMessage } from 'element-plus';

import {
  postDeviceCloudConnectionTicketApi,
  postDeviceCloudScreenshotTokenApi,
} from '#/api/core/cloud';
import FollowerPreview from '#/components/GroupFollower/Preview.vue';
import { copyTextToLocal } from '#/utils/cloud-clipboard';
import { extractCloudPreviews } from '#/utils/cloud-preview';
import { normalizeGroupBundle } from '#/utils/group-ticket';

import { createControlledSdk } from './controlled-sdk';

type FollowerState = 'failure' | 'idle' | 'pending' | 'ready';
type MainStatus = 'error' | 'idle' | 'loading' | 'ready';

interface FollowerView extends GroupFollowerTicket {
  state: FollowerState;
}

const GROUP_TICKET_PLACEHOLDER =
  '粘贴 group-connection-ticket 响应 JSON，例如：\n{"code":200,"data":{"main":{"phoneCode":"P1","ticket":{"signalServerUrl":"wss://...","roomId":"...","token":"...","turnServerUris":["turn:..."],"expiresAt":"..."}},"followerGroups":[{"signalServerUrl":"wss://...","members":[{"phoneCode":"P2","ticket":{"signalServerUrl":"wss://...","roomId":"...","token":"...","expiresAt":"..."}}]}]}}';

const stageRef = ref<HTMLElement | null>(null);
const sdkRef = shallowRef<ControlledSdk | null>(null);
let clients: ControlGroupClient[] = [];

// 模式：manual（手动粘贴，无需登录） | backend（后端取票据，需要登录）
const mode = ref<'backend' | 'manual'>('manual');

// ── 手动票据 ──
const rawTicketText = ref('');
const manualError = ref('');
const manualBundle = ref<GroupBundle | null>(null);

// ── 后端取票 ──
const mainDeviceId = ref('');
const followerIdsText = ref('');
const durationMs = ref(300_000);
const fetching = ref(false);
const fetchedBundle = ref<GroupBundle | null>(null);

// ── 连接状态 ──
const activeBundle = ref<GroupBundle | null>(null);
const mainStatus = ref<MainStatus>('idle');
const mainError = ref('');
const syncing = ref(true);
const followers = ref<FollowerView[]>([]);
const logs = ref<string[]>([]);
const testText = ref('');
const previewError = ref('');
const switchingDeviceId = ref('');

// ── 云机剪贴板（cloud → 本机） ──
const clipboardVisible = ref(false);
const clipboardText = ref('');
const clipboardExpanded = ref(false);
const clipboardMessage = ref('');

let previewTimer: ReturnType<typeof setTimeout> | undefined;
let previewGeneration = 0;
let previewGrantStarted = 0;

const bundleForDisplay = computed(() =>
  mode.value === 'manual' ? manualBundle.value : fetchedBundle.value,
);
const readyFollowers = computed(
  () => followers.value.filter((item) => item.state === 'ready').length,
);

const MAIN_STATUS_LABEL: Record<MainStatus, string> = {
  error: '连接失败',
  idle: '未连接',
  loading: '连接中',
  ready: '已连接',
};

const FOLLOWER_STATE_LABEL: Record<FollowerState, string> = {
  failure: '连接失败',
  idle: '未同步',
  pending: '连接中',
  ready: '就绪',
};

watch(rawTicketText, () => {
  manualError.value = '';
  manualBundle.value = null;
  if (!rawTicketText.value.trim()) return;
  try {
    manualBundle.value = normalizeGroupBundle(JSON.parse(rawTicketText.value));
  } catch (error) {
    manualError.value =
      error instanceof Error ? error.message : '群控票据解析失败';
  }
});

function log(message: string) {
  const time = new Date().toLocaleTimeString();
  logs.value.unshift(`[${time}] ${message}`);
  if (logs.value.length > 80) logs.value.pop();
}

function toMessage(raw: unknown): string {
  if (raw instanceof Error) return raw.message;
  if (raw && typeof raw === 'object' && 'message' in raw) {
    const message = (raw as { message?: unknown }).message;
    if (typeof message === 'string' && message.trim()) return message;
  }
  return '未知错误';
}

function parseIds(text: string): string[] {
  return text
    .split(/[\s,，;；]+/)
    .map((item) => item.trim())
    .filter(Boolean);
}

async function fetchGroupBundle(ids: string[]): Promise<GroupBundle> {
  const response = await postDeviceCloudConnectionTicketApi(
    [...new Set(ids)],
    Math.min(300_000, Math.max(5000, Number(durationMs.value) || 300_000)),
  );
  return normalizeGroupBundle(response);
}

async function handleFetchTicket() {
  const ids = [
    mainDeviceId.value.trim(),
    ...parseIds(followerIdsText.value),
  ].filter(Boolean);
  if (ids.length < 2) {
    ElMessage.warning('至少填写 1 台主控 + 1 台从控');
    return;
  }
  fetching.value = true;
  try {
    fetchedBundle.value = await fetchGroupBundle(ids);
    log(
      `票据获取成功：主控 ${fetchedBundle.value.main.phoneCode}，从控 ${fetchedBundle.value.followers.length} 台`,
    );
  } catch (error) {
    const message = toMessage(error);
    ElMessage.error(message);
    log(`票据获取失败：${message}`);
  } finally {
    fetching.value = false;
  }
}

function setFollowerState(list: GroupFollowerTicket[], state: FollowerState) {
  const roomIds = new Set(list.map((item) => item.roomId));
  followers.value = followers.value.map((item) =>
    roomIds.has(item.roomId) ? { ...item, state } : item,
  );
}

function stopFollowers() {
  for (const client of clients) {
    try {
      client.stop();
      client.removeAllListeners();
    } catch (error) {
      console.warn('[VmaosGroupDemo] 从控客户端停止失败：', error);
    }
  }
  clients = [];
  followers.value = followers.value.map((item) => ({
    ...item,
    state: 'idle',
  }));
}

function startFollowers(bundle: GroupBundle) {
  stopFollowers();
  followers.value = bundle.followers.map((item) => ({
    ...item,
    state: syncing.value ? 'pending' : 'idle',
  }));
  if (!syncing.value) return;

  const groups = new Map<string, GroupFollowerTicket[]>();
  for (const follower of bundle.followers) {
    const list = groups.get(follower.signalServerUrl) ?? [];
    list.push(follower);
    groups.set(follower.signalServerUrl, list);
  }
  if (groups.size === 0) {
    log('群控票据中没有从控，无法验证同步');
    return;
  }

  for (const [signalServerUrl, list] of groups) {
    try {
      const client = new ControlGroupClient({
        signalServerUrl,
        roomTokens: Object.fromEntries(
          list.map((item) => [item.roomId, item.token]),
        ),
      });
      client.on('ready', () => {
        setFollowerState(list, 'ready');
        log(
          `从控房间就绪：${list.map((item) => item.phoneCode).join('、')}（${signalServerUrl}）`,
        );
      });
      client.on('failure', () => {
        setFollowerState(list, 'failure');
        log(`从控房间连接失败：${signalServerUrl}`);
      });
      clients.push(client);
      client.start();
    } catch (error) {
      setFollowerState(list, 'failure');
      log(`从控客户端创建失败：${toMessage(error)}`);
    }
  }
}

function stopPreviews() {
  previewGeneration += 1;
  if (previewTimer) {
    clearTimeout(previewTimer);
    previewTimer = undefined;
  }
  previewError.value = '';
  followers.value = followers.value.map((item) => ({
    ...item,
    previewUrl: undefined,
  }));
}

async function grantPreviews(force = false) {
  const bundle = activeBundle.value;
  if (!bundle) return;

  const deviceIds = [
    ...new Set(
      bundle.followers
        .map((item) => item.deviceId)
        .filter((id): id is string => !!id),
    ),
  ];
  if (deviceIds.length === 0) {
    previewError.value = '票据缺少从控 deviceId，无法申请截图凭证';
    log(`截图预览跳过：${previewError.value}`);
    return;
  }
  if (!force && Date.now() - previewGrantStarted < 5000) return;

  const mine = ++previewGeneration;
  previewGrantStarted = Date.now();
  try {
    const response = await postDeviceCloudScreenshotTokenApi(
      deviceIds,
      1_200_000,
    );
    if (mine !== previewGeneration) return;

    const previews = extractCloudPreviews(response);
    const byDevice = new Map<string, string>();
    const byPhone = new Map<string, string>();
    for (const item of previews) {
      if (item.deviceId) byDevice.set(item.deviceId, item.previewUrl);
      if (item.phoneCode) byPhone.set(item.phoneCode, item.previewUrl);
    }
    followers.value = followers.value.map((item) => ({
      ...item,
      previewUrl:
        (item.deviceId ? byDevice.get(item.deviceId) : undefined) ??
        byPhone.get(item.phoneCode) ??
        item.previewUrl,
    }));

    previewError.value = '';
    log(`已获取 ${previews.length} 台从控预览地址`);
    if (previewTimer) clearTimeout(previewTimer);
    // 截图授权 20 分钟，19 分钟时主动续期
    previewTimer = setTimeout(() => void grantPreviews(true), 19 * 60 * 1000);
  } catch (error) {
    if (mine !== previewGeneration) return;
    previewError.value = toMessage(error);
    log(`截图凭证获取失败：${previewError.value}`);
  }
}

function requestPreviewRenewal() {
  if (!activeBundle.value) return;
  void grantPreviews(false);
}

async function receiveCloudClipboard(text: string) {
  if (!text) return;
  const copied = await copyTextToLocal(text);
  if (copied) {
    clipboardVisible.value = false;
    clipboardMessage.value = '';
    log('云机剪贴板已同步到本机');
    return;
  }
  clipboardText.value = text;
  clipboardExpanded.value = false;
  clipboardMessage.value = '云机文字待复制';
  clipboardVisible.value = true;
  log('云机剪贴板自动复制失败，请点击“复制到本机”');
}

async function handleCopyCloudClipboard() {
  const copied = await copyTextToLocal(clipboardText.value);
  clipboardMessage.value = copied
    ? '已复制到本机'
    : '复制失败，请查看文字后手工复制';
}

function closeCloudClipboard() {
  clipboardVisible.value = false;
  clipboardText.value = '';
  clipboardExpanded.value = false;
  clipboardMessage.value = '';
}

function forwardToFollowers(type: ChannelDataType, data: unknown) {
  if (!syncing.value || clients.length === 0) return;
  let sent = 0;
  for (const client of clients) {
    try {
      if (client.sendData(type, data)) sent += 1;
    } catch (error) {
      console.warn('[VmaosGroupDemo] 从控下发失败：', error);
    }
  }
  const action = (data as null | { action?: number })?.action;
  // 拖动过程(ACTION_MOVE=2)不刷日志，避免淹没其它事件
  if (type !== ChannelDataType.ClickData || action !== 2) {
    log(`同步 ${type} → ${sent}/${clients.length} 个从控房间`);
  }
}

function startMain(bundle: GroupBundle) {
  const stage = stageRef.value;
  if (!stage) return;

  mainStatus.value = 'loading';
  mainError.value = '';

  const sdk = createControlledSdk(
    {
      connectConfig: bundle.mainConnectConfig,
      mountedElement: stage,
      onCloudClipboard: receiveCloudClipboard,
    },
    forwardToFollowers,
  );

  sdk.on(WebRtcSdk.EVENTS.CONNECTED, () => {
    if (sdkRef.value !== sdk) return;
    mainStatus.value = 'ready';
    log('主控已连接');
  });
  sdk.on(WebRtcSdk.EVENTS.ERROR, (raw: unknown) => {
    if (sdkRef.value !== sdk) return;
    mainStatus.value = 'error';
    mainError.value = toMessage(raw);
    log(`主控错误：${mainError.value}`);
  });
  sdk.on(WebRtcSdk.EVENTS.STOP_CONNECT, () => {
    if (sdkRef.value !== sdk) return;
    mainStatus.value = 'idle';
    log('主控连接已断开');
  });

  sdkRef.value = sdk;
  sdk.init();

  const video = stage.querySelector('video');
  if (video) video.muted = true;
}

function stopAll() {
  stopPreviews();
  stopFollowers();
  const sdk = sdkRef.value;
  sdkRef.value = null;
  if (sdk) {
    try {
      sdk.destroy();
    } catch (error) {
      console.warn('[VmaosGroupDemo] 主控销毁失败：', error);
    }
  }
  mainStatus.value = 'idle';
  mainError.value = '';
  activeBundle.value = null;
}

function connectBundle(bundle: GroupBundle) {
  stopAll();
  activeBundle.value = bundle;
  startMain(bundle);
  startFollowers(bundle);
  void grantPreviews(true);
}

function handleConnect() {
  const bundle = bundleForDisplay.value;
  if (!bundle) {
    ElMessage.warning(
      mode.value === 'manual'
        ? '请先粘贴有效的群控票据 JSON'
        : '请先获取群控票据',
    );
    return;
  }
  connectBundle(bundle);
  log(
    `开始群控：主控 ${bundle.main.phoneCode}，从控 ${bundle.followers.length} 台`,
  );
}

async function switchPrimary(target: FollowerView) {
  const bundle = activeBundle.value;
  const mainId = bundle?.main.deviceId;
  if (mode.value !== 'backend') {
    ElMessage.warning('手动票据无法切换主控，请重新获取群控票据');
    return;
  }
  if (!bundle || !mainId || !target.deviceId) {
    ElMessage.warning('当前票据缺少 deviceId，无法切换主控');
    return;
  }
  if (fetching.value || switchingDeviceId.value) return;

  const others = followers.value
    .map((item) => item.deviceId)
    .filter(
      (id): id is string => !!id && id !== target.deviceId && id !== mainId,
    );
  // 新主控放第一位，原主控降为从控；旧票据一次性，必须重新申请
  const ids = [target.deviceId, mainId, ...others];
  mainDeviceId.value = ids[0]!;
  followerIdsText.value = ids.slice(1).join('\n');

  switchingDeviceId.value = target.deviceId;
  log(`切换主控：${target.phoneCode}，重新申请凭证`);
  try {
    const next = await fetchGroupBundle(ids);
    fetchedBundle.value = next;
    connectBundle(next);
    log(
      `已切换主控：${next.main.phoneCode}，重新授权从控 ${next.followers.length} 台`,
    );
  } catch (error) {
    const message = toMessage(error);
    ElMessage.error(message);
    log(`切换主控失败：${message}`);
  } finally {
    switchingDeviceId.value = '';
  }
}

function canSwitchFollower(item: FollowerView): boolean {
  return (
    mode.value === 'backend' &&
    !!item.deviceId &&
    !!activeBundle.value?.main.deviceId
  );
}

function handleDisconnect() {
  stopAll();
  followers.value = [];
  log('已断开群控');
}

function handleSyncChange() {
  if (syncing.value) {
    if (activeBundle.value) startFollowers(activeBundle.value);
  } else {
    stopFollowers();
    log('已关闭同步，从控通道已断开');
  }
}

function sendTestClick() {
  if (clients.length === 0) {
    ElMessage.warning('从控通道未就绪');
    return;
  }
  for (const client of clients) {
    client.sendData(
      ChannelDataType.ClickData,
      new TouchData(0, 0, 0.5, 0.5, 0),
    );
    client.sendData(
      ChannelDataType.ClickData,
      new TouchData(1, 0, 0.5, 0.5, 80),
    );
  }
  log(`测试点击已下发到 ${clients.length} 个从控房间`);
}

function sendTestText() {
  const value = testText.value.trim();
  if (!value) return;
  if (clients.length === 0) {
    ElMessage.warning('从控通道未就绪');
    return;
  }
  for (const client of clients) {
    client.sendData(ChannelDataType.ActionChinese, new InputData(value));
  }
  log(`测试文本已下发到 ${clients.length} 个从控房间：${value}`);
  testText.value = '';
}

onMounted(() => {
  document.title = 'VMAOS WebRTC 群控验证';
});

onBeforeUnmount(() => {
  stopAll();
});
</script>

<template>
  <div class="group-demo">
    <header class="group-demo__header">
      <h1>VMAOS WebRTC 群控验证</h1>
      <p class="group-demo__hint">
        主控播放器接收操作，并把点击/滑动/键盘/中文输入同步到从控房间；从控画面通过
        screenshot-token 的 previewUrl 轮询实时截图。
      </p>
    </header>

    <div class="group-demo__tabs">
      <button
        class="group-demo__tab"
        :class="{ active: mode === 'manual' }"
        @click="mode = 'manual'"
      >
        手动粘贴群控票据
      </button>
      <button
        class="group-demo__tab"
        :class="{ active: mode === 'backend' }"
        @click="mode = 'backend'"
      >
        后端取票据（需要登录）
      </button>
    </div>

    <section class="group-demo__panel">
      <div v-if="mode === 'manual'" class="group-demo__manual">
        <textarea
          v-model="rawTicketText"
          class="group-demo__textarea"
          :placeholder="GROUP_TICKET_PLACEHOLDER"
        ></textarea>
        <p v-if="manualError" class="group-demo__error">{{ manualError }}</p>
        <p v-else-if="manualBundle" class="group-demo__ok">
          票据有效：主控 {{ manualBundle.main.phoneCode }}，从控
          {{ manualBundle.followers.length }} 台
        </p>
      </div>

      <template v-else>
        <label class="group-demo__label">
          主控设备 ID：
          <input
            v-model="mainDeviceId"
            type="text"
            inputmode="numeric"
            autocomplete="off"
            placeholder="第一台作为主控，例如 2117450746055131138"
          />
        </label>
        <label class="group-demo__label group-demo__label--block">
          从控设备 ID（换行/逗号分隔）：
          <textarea
            v-model="followerIdsText"
            class="group-demo__ids"
            placeholder="2117450746055131139&#10;2117450746055131140"
          ></textarea>
        </label>
        <label class="group-demo__label">
          票据有效期（毫秒）：
          <input
            v-model.number="durationMs"
            type="number"
            min="5000"
            max="300000"
          />
        </label>
        <div class="group-demo__controls">
          <button
            class="btn"
            type="button"
            :disabled="fetching"
            @click="handleFetchTicket"
          >
            {{ fetching ? '获取中…' : '获取群控票据' }}
          </button>
          <span v-if="fetchedBundle" class="group-demo__ok">
            已获取：主控 {{ fetchedBundle.main.phoneCode }}，从控
            {{ fetchedBundle.followers.length }} 台
          </span>
        </div>
      </template>

      <div class="group-demo__controls">
        <button
          class="btn btn-primary"
          type="button"
          :disabled="!bundleForDisplay"
          @click="handleConnect"
        >
          连接群控
        </button>
        <button class="btn" type="button" @click="handleDisconnect">
          断开
        </button>
        <label class="group-demo__switch">
          <input v-model="syncing" type="checkbox" @change="handleSyncChange" />
          同步操作到从控
        </label>
      </div>
    </section>

    <section class="group-demo__workspace">
      <div class="group-demo__stage-wrap">
        <div ref="stageRef" class="group-demo__stage"></div>
        <div v-if="!sdkRef" class="group-demo__empty">
          {{
            mode === 'manual' ? '请粘贴有效的群控票据 JSON' : '请先获取群控票据'
          }}
        </div>
      </div>

      <aside class="group-demo__side">
        <div class="group-demo__status">
          <span>
            主控：<b>{{ MAIN_STATUS_LABEL[mainStatus] }}</b>
          </span>
          <span>
            从控就绪：<b>{{ readyFollowers }} / {{ followers.length }}</b>
          </span>
          <span v-if="mainError" class="group-demo__error">{{
            mainError
          }}</span>
          <span v-if="previewError" class="group-demo__error">
            预览：{{ previewError }}
          </span>
        </div>

        <div class="group-demo__actions">
          <button class="btn" type="button" @click="sdkRef?.goBack()">
            返回
          </button>
          <button class="btn" type="button" @click="sdkRef?.goHome()">
            主页
          </button>
          <button class="btn" type="button" @click="sdkRef?.goTask()">
            最近任务
          </button>
          <button class="btn" type="button" @click="sendTestClick">
            测试点击中心
          </button>
          <button
            class="btn"
            type="button"
            :disabled="!activeBundle"
            @click="grantPreviews(true)"
          >
            重新获取预览
          </button>
          <div class="group-demo__text-row">
            <input
              v-model="testText"
              type="text"
              placeholder="同步测试文本"
              @keyup.enter="sendTestText"
            />
            <button class="btn" type="button" @click="sendTestText">
              发送文本
            </button>
          </div>
        </div>

        <pre class="group-demo__log">{{ logs.join('\n') || '暂无事件' }}</pre>
      </aside>
    </section>

    <section class="group-demo__followers">
      <article
        v-for="item in followers"
        :key="item.roomId"
        class="group-demo__follower"
      >
        <header>
          <strong>{{ item.phoneCode }}</strong>
          <span class="badge" :class="`badge--${item.state}`">
            {{ FOLLOWER_STATE_LABEL[item.state] }}
          </span>
          <button
            v-if="canSwitchFollower(item)"
            class="group-demo__switch"
            type="button"
            :disabled="fetching || !!switchingDeviceId"
            @click="switchPrimary(item)"
          >
            {{ switchingDeviceId === item.deviceId ? '切换中…' : '设为主控' }}
          </button>
        </header>
        <FollowerPreview
          :alt="`从控 ${item.phoneCode}`"
          :url="item.previewUrl"
          @renew="requestPreviewRenewal"
        />
        <p class="group-demo__meta">
          {{ item.signalServerUrl }} · {{ item.roomId }}
        </p>
      </article>
      <p v-if="followers.length === 0" class="group-demo__empty-text">
        连接群控后展示从控列表与通道状态
      </p>
    </section>

    <aside v-if="clipboardVisible" class="clipboard-panel">
      <p class="clipboard-panel__message" role="status">
        {{ clipboardMessage }}
      </p>
      <div class="clipboard-panel__actions">
        <button class="btn" type="button" @click="handleCopyCloudClipboard">
          复制到本机
        </button>
        <button
          class="btn"
          type="button"
          @click="clipboardExpanded = !clipboardExpanded"
        >
          {{ clipboardExpanded ? '收起文字' : '查看文字' }}
        </button>
        <button class="btn" type="button" @click="closeCloudClipboard">
          关闭
        </button>
      </div>
      <textarea
        v-if="clipboardExpanded"
        class="clipboard-panel__text"
        :value="clipboardText"
        readonly
        rows="4"
      ></textarea>
    </aside>
  </div>
</template>

<style scoped>
.group-demo {
  min-height: 100vh;
  padding: 16px;
  background: #14161b;
  color: #e6e8eb;
  font-family: Inter, system-ui, sans-serif;
}

@media (min-width: 768px) {
  .group-demo {
    padding: 24px;
  }
}

.group-demo__header h1 {
  margin: 0 0 4px;
  font-size: 20px;
  font-weight: 600;
}

.group-demo__hint {
  margin: 0 0 8px;
  font-size: 13px;
  color: #8b8f98;
}

.group-demo__tabs {
  display: flex;
  gap: 4px;
  margin: 8px 0 12px;
}

.group-demo__tab {
  padding: 6px 14px;
  border: 1px solid #2d3139;
  border-radius: 6px;
  background: transparent;
  color: #8b8f98;
  cursor: pointer;
  font: inherit;
  font-size: 13px;

  &.active {
    background: #2a3b7a;
    border-color: #3d7aff;
    color: #fff;
  }
}

.group-demo__panel {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 16px;
  align-items: flex-start;
  padding: 14px 16px;
  margin-bottom: 16px;
  border-radius: 8px;
  background: #1f2228;
}

.group-demo__manual {
  display: flex;
  flex-direction: column;
  gap: 6px;
  flex: 1 1 100%;
}

.group-demo__textarea,
.group-demo__ids {
  width: 100%;
  min-height: 120px;
  padding: 10px 12px;
  border: 1px solid #2d3139;
  border-radius: 6px;
  background: #14161b;
  color: #c8cdd5;
  font:
    12px/1.5 Menlo,
    Consolas,
    monospace;
  resize: vertical;
}

.group-demo__ids {
  min-height: 72px;
}

.group-demo__error {
  margin: 0;
  font-size: 12px;
  color: #ff6b6b;
}

.group-demo__ok {
  margin: 0;
  font-size: 12px;
  color: #5ee6a3;
}

.group-demo__label {
  display: inline-flex;
  gap: 8px;
  align-items: center;
  font-size: 14px;

  input {
    min-width: 220px;
    padding: 6px 10px;
    border: 1px solid #2d3139;
    border-radius: 4px;
    background: #14161b;
    color: inherit;
    font: inherit;
  }
}

.group-demo__label--block {
  flex: 1 1 100%;
  align-items: flex-start;
}

.group-demo__controls {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  flex: 1 1 100%;
}

.group-demo__switch {
  display: inline-flex;
  gap: 6px;
  align-items: center;
  font-size: 13px;
  color: #8b8f98;
}

.btn {
  padding: 6px 16px;
  border: none;
  border-radius: 4px;
  background: #2d3139;
  color: #e6e8eb;
  cursor: pointer;
  font: inherit;

  &:disabled {
    opacity: 0.45;
    cursor: not-allowed;
  }
}

.btn-primary {
  background: #3d7aff;
  color: #fff;

  &:disabled {
    background: #3b3f47;
    cursor: not-allowed;
  }
}

.group-demo__workspace {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1fr) 320px;
  margin-bottom: 16px;
}

@media (max-width: 1023px) {
  .group-demo__workspace {
    grid-template-columns: minmax(0, 1fr);
  }
}

.group-demo__stage-wrap {
  position: relative;
  width: 100%;
  height: 66vh;
  min-height: 380px;
  border-radius: 8px;
  overflow: hidden;
  background: #000;
}

.group-demo__stage {
  width: 100%;
  height: 100%;
}

.group-demo__empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #5a5f6a;
  pointer-events: none;
}

.group-demo__side {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
  border-radius: 8px;
  background: #1f2228;
}

.group-demo__status {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  font-size: 13px;
  color: #8b8f98;

  b {
    color: #e6e8eb;
  }
}

.group-demo__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.group-demo__text-row {
  display: flex;
  gap: 8px;
  flex: 1 1 100%;

  input {
    flex: 1;
    min-width: 0;
    padding: 6px 10px;
    border: 1px solid #2d3139;
    border-radius: 4px;
    background: #14161b;
    color: inherit;
    font: inherit;
  }
}

.group-demo__log {
  flex: 1;
  min-height: 140px;
  max-height: 260px;
  padding: 8px 10px;
  margin: 0;
  overflow: auto;
  border-radius: 6px;
  background: #14161b;
  color: #8b8f98;
  font:
    11px/1.5 Menlo,
    Consolas,
    monospace;
  white-space: pre-wrap;
  word-break: break-all;
}

.group-demo__followers {
  display: grid;
  gap: 12px;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
}

.group-demo__follower {
  padding: 10px 12px;
  border: 1px solid #2d3139;
  border-radius: 8px;
  background: #1f2228;

  header {
    display: flex;
    align-items: center;
    gap: 6px;
    margin-bottom: 8px;
    font-size: 13px;
  }
}

.group-demo__switch {
  margin-left: auto;
  padding: 3px 8px;
  border: 1px solid #4a5568;
  border-radius: 4px;
  background: #262b33;
  color: #c8cdd5;
  cursor: pointer;
  font: inherit;
  font-size: 11px;

  &:disabled {
    cursor: not-allowed;
    opacity: 0.5;
  }
}

.badge {
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11px;
  background: #3b3f47;
  color: #c8cdd5;

  &.badge--ready {
    background: #1d5138;
    color: #5ee6a3;
  }

  &.badge--pending {
    background: #4a3b1d;
    color: #ffd166;
  }

  &.badge--failure {
    background: #5a2323;
    color: #ff8a8a;
  }
}

.group-demo__meta {
  margin: 8px 0 0;
  font-size: 11px;
  color: #6f7480;
  word-break: break-all;
}

.group-demo__empty-text {
  margin: 0;
  font-size: 13px;
  color: #5a5f6a;
}

.clipboard-panel {
  position: fixed;
  top: 16px;
  left: 50%;
  z-index: 20;
  width: min(420px, calc(100vw - 32px));
  padding: 12px;
  border: 1px solid #6b5a1d;
  border-radius: 8px;
  background: #2a2416;
  color: #ffd166;
  box-shadow: 0 8px 24px rgb(0 0 0 / 40%);
  transform: translateX(-50%);
}

.clipboard-panel__message {
  margin: 0 0 8px;
  font-size: 13px;
}

.clipboard-panel__actions {
  display: flex;
  gap: 8px;
}

.clipboard-panel__text {
  width: 100%;
  margin-top: 8px;
  padding: 8px;
  border: 1px solid #4a3b1d;
  border-radius: 4px;
  background: #14161b;
  color: #e6e8eb;
  font:
    12px/1.5 Menlo,
    Consolas,
    monospace;
  resize: vertical;
}
</style>
