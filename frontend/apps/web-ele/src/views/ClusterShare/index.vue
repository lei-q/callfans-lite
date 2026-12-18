<script lang="ts" setup>
/**
 * 集群共享（多机集群）：
 *  - 本机节点：节点名 / 地址 / 指纹 / 集群端口开关；
 *  - 局域网发现 + 节点邀请串（CFC1.）加入、节点列表（在线/离线/延迟/权限/移除）；
 *  - 共享设备（本地 + 远端引用）在线投屏（USB 中继 / WiFi 直连）、路由表、离线记录。
 */
import type {
  ClusterAuditPage,
  ClusterDevice,
  ClusterEventRecord,
  ClusterEventsPage,
  ClusterInvite,
  ClusterPeer,
  ClusterRoute,
  ClusterStatus,
  DiscoveredNode,
} from '#/api';

import { onMounted, onUnmounted, ref } from 'vue';

import { Page } from '@vben/common-ui';

import { CopyDocument, Refresh, VideoCamera } from '@element-plus/icons-vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';

import {
  createClusterInviteApi,
  getClusterAuditApi,
  getClusterDevicesApi,
  getClusterEventsApi,
  getClusterPeersApi,
  getClusterRoutesApi,
  getClusterStatusApi,
  getDiscoveredNodesApi,
  joinClusterApi,
  refreshClusterRoutesApi,
  removeClusterPeerApi,
  renameClusterNodeApi,
  setClusterDeviceShareApi,
  setClusterPeerPermissionApi,
  stopClusterApi,
} from '#/api';
import LiteScreen from '#/components/LiteScreen/index.vue';

defineOptions({ name: 'ClusterShare' });

const { t } = useI18n();

const loading = ref(false);
const busy = ref('');
const status = ref<null | ClusterStatus>(null);
const nodeName = ref('');
const peers = ref<ClusterPeer[]>([]);
const routes = ref<ClusterRoute[]>([]);
const devices = ref<ClusterDevice[]>([]);
const discovered = ref<DiscoveredNode[]>([]);
const invite = ref<null | ClusterInvite>(null);
const inviteInput = ref('');

const events = ref<ClusterEventsPage>({ page: 1, records: [], size: 20, total: 0 });
const eventKind = ref('');
const eventState = ref('');
const eventPage = ref(1);

const audit = ref<ClusterAuditPage>({ page: 1, records: [], size: 20, total: 0 });
const auditPage = ref(1);

const screenDevice = ref<null | Record<string, any>>(null);

const REASON_KEYS: Record<string, string> = {
  heartbeat_timeout: 'cluster.reasonHeartbeat',
  heartbeat_ok: 'cluster.reasonOnline',
  node_offline: 'cluster.reasonNodeOffline',
  adb_disconnected: 'cluster.reasonAdb',
  adb_connected: 'cluster.reasonOnline',
  device_added: 'cluster.reasonOnline',
  snapshot: 'cluster.reasonSnapshot',
  share_off: 'cluster.reasonShareOff',
  share_on: 'cluster.reasonShareOn',
};

function fmtTime(ms?: null | number) {
  if (!ms) return '-';
  const d = new Date(ms);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
}
function fmtDuration(ms?: null | number) {
  if (ms === null || ms === undefined) return '-';
  const s = Math.floor(ms / 1000);
  if (s < 60) return `${s}s`;
  if (s < 3600) return `${Math.floor(s / 60)}m${s % 60}s`;
  return `${Math.floor(s / 3600)}h${Math.floor((s % 3600) / 60)}m`;
}
function reasonLabel(r?: string) {
  if (!r) return '-';
  return REASON_KEYS[r] ? t(REASON_KEYS[r]!) : r;
}
function typeLabel(tpe?: string) {
  return tpe === 'wifi' ? t('cluster.typeWifi') : t('cluster.typeUsb');
}
function routeLabel(rt?: string) {
  switch (rt) {
    case 'local':
      return t('cluster.routeLocal');
    case 'direct':
      return t('cluster.routeDirect');
    case 'cached':
      return t('cluster.routeCached');
    default:
      return t('cluster.routeNone');
  }
}
function stateLabel(s?: string) {
  if (s === 'ONLINE') return t('cluster.statusOnline');
  if (s === 'UNSHARED') return t('cluster.stateUnshared');
  return t('cluster.statusOffline');
}
function shortId(s?: string) {
  if (!s) return '-';
  return s.length > 12 ? `${s.slice(0, 8)}…` : s;
}

async function loadLive() {
  const [s, p, d, disc] = await Promise.all([
    getClusterStatusApi(),
    getClusterPeersApi(),
    getClusterDevicesApi(),
    getDiscoveredNodesApi(),
  ]);
  status.value = s;
  if (document.activeElement?.id !== 'cluster-node-name') nodeName.value = s.name;
  peers.value = p ?? [];
  devices.value = d ?? [];
  discovered.value = disc ?? [];
}

async function loadEvents() {
  const page = await getClusterEventsApi({
    kind: eventKind.value || undefined,
    state: eventState.value || undefined,
    page: eventPage.value,
    size: 20,
  });
  events.value = page ?? { page: 1, records: [], size: 20, total: 0 };
}

async function loadAudit() {
  const page = await getClusterAuditApi({ page: auditPage.value, size: 20 });
  audit.value = page ?? { page: 1, records: [], size: 20, total: 0 };
}

async function loadAll() {
  loading.value = true;
  try {
    const [r] = await Promise.all([getClusterRoutesApi(), loadLive(), loadEvents(), loadAudit()]);
    routes.value = r ?? [];
  } catch {
    // 请求拦截器已提示
  } finally {
    loading.value = false;
  }
}

async function saveNodeName() {
  const name = nodeName.value.trim();
  if (!name) {
    ElMessage.warning(t('cluster.nodeNamePlaceholder'));
    return;
  }
  busy.value = 'name';
  try {
    await renameClusterNodeApi(name);
    ElMessage.success(t('cluster.nameSaved'));
    await loadLive();
  } catch {
    // 已提示
  } finally {
    busy.value = '';
  }
}

async function generateInvite() {
  busy.value = 'invite';
  try {
    invite.value = await createClusterInviteApi({ hours: 24 });
    await loadLive();
  } catch {
    // 已提示
  } finally {
    busy.value = '';
  }
}

async function copyInvite() {
  if (!invite.value) return;
  try {
    await navigator.clipboard.writeText(invite.value.invite);
    ElMessage.success(t('cluster.copied'));
  } catch {
    ElMessage.warning(t('cluster.copyFailed'));
  }
}

async function joinNode() {
  const inv = inviteInput.value.trim();
  if (!inv) {
    ElMessage.warning(t('cluster.joinPlaceholder'));
    return;
  }
  busy.value = 'join';
  try {
    const res: any = await joinClusterApi(inv);
    inviteInput.value = '';
    ElMessage.success(t('cluster.joined', { name: res?.name || res?.nodeName || '' }));
    await loadAll();
  } catch {
    // 已提示
  } finally {
    busy.value = '';
  }
}

async function removePeer(p: ClusterPeer) {
  try {
    await ElMessageBox.confirm(
      t('cluster.removePeerConfirm', { name: p.name || p.nodeId }),
      t('cluster.removePeer'),
      {
        confirmButtonText: t('cluster.removePeer'),
        cancelButtonText: t('common.cancel'),
        type: 'warning',
      },
    );
  } catch {
    return;
  }
  busy.value = p.nodeId;
  try {
    await removeClusterPeerApi(p.nodeId);
    ElMessage.success(t('cluster.peerRemoved'));
    await loadAll();
  } catch {
    // 已提示
  } finally {
    busy.value = '';
  }
}

async function changePermission(p: ClusterPeer, perm: 'operate' | 'view') {
  if (p.permission === perm) return;
  busy.value = p.nodeId;
  try {
    await setClusterPeerPermissionApi(p.nodeId, perm);
    await loadLive();
  } catch {
    // 已提示
  } finally {
    busy.value = '';
  }
}

async function refreshRoutes() {
  busy.value = 'routes';
  try {
    const r = await refreshClusterRoutesApi();
    ElMessage.success(t('cluster.routesRefreshed', { n: r?.refreshed ?? 0 }));
    routes.value = (await getClusterRoutesApi()) ?? [];
  } catch {
    // 已提示
  } finally {
    busy.value = '';
  }
}

async function stopCluster() {
  try {
    await ElMessageBox.confirm(t('cluster.stopClusterConfirm'), t('cluster.stopCluster'), {
      confirmButtonText: t('cluster.stopCluster'),
      cancelButtonText: t('common.cancel'),
      type: 'warning',
    });
  } catch {
    return;
  }
  busy.value = 'off';
  try {
    await stopClusterApi();
    invite.value = null;
    ElMessage.success(t('cluster.clusterStopped'));
    await loadLive();
  } catch {
    // 已提示
  } finally {
    busy.value = '';
  }
}

async function toggleShare(row: ClusterDevice, shared: boolean) {
  busy.value = `share:${row.deviceKey}`;
  try {
    await setClusterDeviceShareApi(row.deviceKey, shared);
    ElMessage.success(shared ? t('cluster.sharedOn') : t('cluster.sharedOff'));
    await loadLive();
  } catch {
    // 已提示
  } finally {
    busy.value = '';
  }
}

function changeAuditPage(p: number) {
  auditPage.value = p;
  loadAudit().catch(() => {});
}

function openScreen(row: ClusterDevice) {
  screenDevice.value = {
    deviceId: row.deviceId,
    deviceAliases: row.name || row.deviceKey,
    deviceStatus: row.status,
    deviceCode: row.deviceKey,
    chipCode: row.self ? 'USB' : '',
  };
}

function closeScreen() {
  screenDevice.value = null;
}

function queryEvents() {
  eventPage.value = 1;
  loadEvents().catch(() => {});
}

function changeEventPage(p: number) {
  eventPage.value = p;
  loadEvents().catch(() => {});
}

let timer: ReturnType<typeof setInterval> | undefined;
onMounted(() => {
  loadAll();
  timer = setInterval(() => {
    if (!document.hidden) loadLive().catch(() => {});
  }, 8000);
});
onUnmounted(() => {
  if (timer) clearInterval(timer);
});
</script>

<template>
  <Page auto-content-height>
    <div v-loading="loading" class="cluster-page">
      <el-card shadow="never" class="cluster-card">
        <template #header>
          <div class="cluster-head">
            <div>
              <div class="cluster-title">{{ t('cluster.title') }}</div>
              <div class="cluster-sub">{{ t('cluster.subtitle') }}</div>
            </div>
            <el-tag v-if="status" :type="status.clusterEnabled ? 'success' : 'info'">
              {{ status.clusterEnabled ? t('cluster.clusterOn') : t('cluster.clusterOff') }}
            </el-tag>
          </div>
        </template>

        <!-- 本机节点 -->
        <section class="cluster-section">
          <div class="cluster-section__title">{{ t('cluster.nodeSection') }}</div>
          <div v-if="status" class="cluster-row">
            <label class="cluster-label">{{ t('cluster.nodeName') }}</label>
            <el-input
              id="cluster-node-name"
              v-model="nodeName"
              class="cluster-name-input"
              maxlength="40"
              :placeholder="t('cluster.nodeNamePlaceholder')"
            />
            <el-button type="primary" :loading="busy === 'name'" @click="saveNodeName">
              {{ t('cluster.saveName') }}
            </el-button>
            <el-button
              v-if="status.clusterEnabled"
              type="danger"
              plain
              :loading="busy === 'off'"
              @click="stopCluster"
            >
              {{ t('cluster.stopCluster') }}
            </el-button>
          </div>
          <div v-if="status" class="cluster-meta">
            <span>{{ t('cluster.nodeId') }}：<code>{{ status.nodeId }}</code></span>
            <span v-if="status.urls?.length">{{ t('cluster.nodeUrls') }}：{{ status.urls.join(' / ') }}</span>
            <span v-if="status.fingerprint">{{ t('cluster.fingerprint') }}：<code>{{ shortId(status.fingerprint) }}</code></span>
          </div>
          <div v-if="status" class="cluster-stats">
            <div class="cluster-stat">
              <div class="cluster-stat__num">{{ status.onlinePeers }}/{{ status.totalPeers }}</div>
              <div class="cluster-stat__label">{{ t('cluster.onlinePeers') }}</div>
            </div>
            <div class="cluster-stat">
              <div class="cluster-stat__num">{{ status.sharedDevices }}</div>
              <div class="cluster-stat__label">{{ t('cluster.sharedDevices') }}</div>
            </div>
            <div class="cluster-stat">
              <div class="cluster-stat__num">{{ status.routes }}</div>
              <div class="cluster-stat__label">{{ t('cluster.routes') }}</div>
            </div>
          </div>

          <div class="cluster-section__title">{{ t('cluster.inviteSection') }}</div>
          <div class="cluster-row">
            <el-button
              type="primary"
              :icon="CopyDocument"
              :loading="busy === 'invite'"
              @click="generateInvite"
            >
              {{ t('cluster.inviteBtn') }}
            </el-button>
            <el-input
              v-model="inviteInput"
              class="cluster-invite-input"
              :placeholder="t('cluster.joinPlaceholder')"
              clearable
            />
            <el-button type="success" :loading="busy === 'join'" @click="joinNode">
              {{ t('cluster.joinBtn') }}
            </el-button>
          </div>
          <div class="cluster-hint">{{ t('cluster.inviteHint') }}</div>
          <div v-if="invite" class="cluster-invite">
            <div class="cluster-invite__head">
              <span>{{ t('cluster.inviteTitle') }}</span>
              <el-button link type="primary" :icon="CopyDocument" @click="copyInvite">
                {{ t('cluster.copy') }}
              </el-button>
            </div>
            <el-input type="textarea" :rows="3" readonly :model-value="invite.invite" />
            <div class="cluster-hint">
              {{ t('cluster.expiresAt') }} {{ fmtTime(invite.expiresAt) }}
            </div>
          </div>

          <div class="cluster-section__title">{{ t('cluster.discoverTitle') }}</div>
          <div class="cluster-hint">{{ t('cluster.discoverHint') }}</div>
          <el-table :data="discovered" size="small" class="cluster-table">
            <template #empty>{{ t('cluster.noDiscovered') }}</template>
            <el-table-column :label="t('cluster.discoverName')" prop="name" min-width="130" />
            <el-table-column :label="t('cluster.discoverAddress')" min-width="180">
              <template #default="{ row }">{{ row.host }}:{{ row.port }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.peerId')" min-width="150">
              <template #default="{ row }"><code>{{ shortId(row.nodeId) }}</code></template>
            </el-table-column>
            <el-table-column :label="t('cluster.fingerprint')" min-width="150">
              <template #default="{ row }"><code>{{ shortId(row.fingerprint) }}</code></template>
            </el-table-column>
            <el-table-column :label="t('cluster.discoverDevices')" prop="deviceCount" width="90" />
            <el-table-column :label="t('cluster.discoverLastSeen')" width="160">
              <template #default="{ row }">{{ fmtTime(row.seenAt) }}</template>
            </el-table-column>
          </el-table>
        </section>

        <!-- 集群节点 -->
        <section class="cluster-section">
          <div class="cluster-section__title">{{ t('cluster.peersSection') }}</div>
          <el-table :data="peers" size="small" class="cluster-table">
            <template #empty>{{ t('cluster.noPeers') }}</template>
            <el-table-column :label="t('cluster.peerName')" prop="name" min-width="120" />
            <el-table-column :label="t('cluster.peerId')" min-width="140">
              <template #default="{ row }"><code>{{ shortId(row.nodeId) }}</code></template>
            </el-table-column>
            <el-table-column :label="t('cluster.peerAddress')" prop="baseUrl" min-width="190" />
            <el-table-column :label="t('cluster.peerStatus')" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="row.online ? 'success' : 'danger'">
                  {{ row.online ? t('cluster.peerOnline') : t('cluster.peerOffline') }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column :label="t('cluster.peerLatency')" width="90">
              <template #default="{ row }">{{ row.latencyMs != null ? `${row.latencyMs}ms` : '-' }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.peerPermission')" width="150">
              <template #default="{ row }">
                <el-select
                  :model-value="row.permission"
                  size="small"
                  :disabled="busy === row.nodeId"
                  @change="(v: any) => changePermission(row, v)"
                >
                  <el-option value="operate" :label="t('cluster.peerPermOperate')" />
                  <el-option value="view" :label="t('cluster.peerPermView')" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column :label="t('cluster.peerLastSeen')" width="160">
              <template #default="{ row }">{{ fmtTime(row.lastSeenAt) }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.peerAction')" width="90">
              <template #default="{ row }">
                <el-button
                  link
                  type="danger"
                  :loading="busy === row.nodeId"
                  @click="removePeer(row)"
                >
                  {{ t('cluster.removePeer') }}
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </section>

        <!-- 共享设备 -->
        <section class="cluster-section">
          <div class="cluster-section__title">{{ t('cluster.devicesSection') }}</div>
          <div class="cluster-hint">{{ t('cluster.devicesHint') }}</div>
          <div class="cluster-hint">{{ t('cluster.devicesTaskHint') }}</div>
          <el-table :data="devices" size="small" class="cluster-table">
            <template #empty>{{ t('cluster.noDevices') }}</template>
            <el-table-column :label="t('cluster.deviceName')" prop="name" min-width="130" />
            <el-table-column :label="t('cluster.deviceKey')" prop="deviceKey" min-width="140" />
            <el-table-column :label="t('cluster.deviceType')" width="100">
              <template #default="{ row }">{{ typeLabel(row.connectionType) }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.deviceOwner')" min-width="130">
              <template #default="{ row }">
                {{ row.self ? t('cluster.deviceSelf') : row.ownerName }}
              </template>
            </el-table-column>
            <el-table-column :label="t('cluster.deviceStatus')" width="140">
              <template #default="{ row }">
                <el-tag size="small" :type="row.status === 'ONLINE' ? 'success' : 'info'">
                  {{ stateLabel(row.status) }}
                </el-tag>
                <el-tag v-if="row.busy" size="small" type="warning" class="cluster-busy-tag">
                  {{ t('cluster.busy') }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column :label="t('cluster.deviceRoute')" width="110">
              <template #default="{ row }">{{ routeLabel(row.routeType) }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.shareColumn')" width="110">
              <template #default="{ row }">
                <el-switch
                  v-if="row.self"
                  :model-value="row.shared !== false"
                  :loading="busy === `share:${row.deviceKey}`"
                  @change="(v: any) => toggleShare(row, v)"
                />
                <span v-else class="cluster-muted">{{ t('cluster.sharedRemote') }}</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('cluster.peerAction')" width="100">
              <template #default="{ row }">
                <el-button
                  size="small"
                  type="primary"
                  :icon="VideoCamera"
                  @click="openScreen(row)"
                >
                  {{ t('cluster.screen') }}
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </section>

        <!-- 路由表 -->
        <section class="cluster-section">
          <div class="cluster-section__row">
            <div class="cluster-section__title">{{ t('cluster.routesSection') }}</div>
            <el-button
              size="small"
              :icon="Refresh"
              :loading="busy === 'routes'"
              @click="refreshRoutes"
            >
              {{ t('cluster.refreshRoutes') }}
            </el-button>
          </div>
          <el-table :data="routes" size="small" class="cluster-table">
            <template #empty>{{ t('cluster.noRoutes') }}</template>
            <el-table-column :label="t('cluster.routeDevice')" min-width="180">
              <template #default="{ row }">
                {{ row.deviceName || row.deviceKey }}
                <span v-if="row.deviceName" class="cluster-muted">（{{ row.deviceKey }}）</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('cluster.routeOwner')" prop="ownerName" min-width="120" />
            <el-table-column :label="t('cluster.routeDirect')" width="80">
              <template #default="{ row }">{{ row.direct ? t('cluster.yes') : t('cluster.no') }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.routePath')" prop="path" min-width="200" />
            <el-table-column :label="t('cluster.routeVerified')" width="160">
              <template #default="{ row }">{{ fmtTime(row.verifiedAt) }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.routeExpires')" width="160">
              <template #default="{ row }">{{ fmtTime(row.expiresAt) }}</template>
            </el-table-column>
          </el-table>
        </section>

        <!-- 离线记录 -->
        <section class="cluster-section">
          <div class="cluster-section__title">{{ t('cluster.eventsSection') }}</div>
          <div class="cluster-row">
            <label class="cluster-label">{{ t('cluster.eventKind') }}</label>
            <el-select v-model="eventKind" class="cluster-filter" clearable>
              <el-option value="" :label="t('cluster.eventAll')" />
              <el-option value="NODE" :label="t('cluster.eventNode')" />
              <el-option value="DEVICE" :label="t('cluster.eventDevice')" />
            </el-select>
            <label class="cluster-label">{{ t('cluster.eventState') }}</label>
            <el-select v-model="eventState" class="cluster-filter" clearable>
              <el-option value="" :label="t('cluster.eventAll')" />
              <el-option value="OFFLINE" :label="t('cluster.statusOffline')" />
              <el-option value="ONLINE" :label="t('cluster.statusOnline')" />
            </el-select>
            <el-button type="primary" @click="queryEvents">{{ t('cluster.query') }}</el-button>
          </div>
          <el-table :data="events.records" size="small" class="cluster-table">
            <template #empty>{{ t('cluster.noEvents') }}</template>
            <el-table-column :label="t('cluster.eventTime')" width="160">
              <template #default="{ row }">{{ fmtTime(row.occurredAt) }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.eventKind')" width="80">
              <template #default="{ row }">
                {{ row.kind === 'NODE' ? t('cluster.eventNode') : t('cluster.eventDevice') }}
              </template>
            </el-table-column>
            <el-table-column :label="t('cluster.eventTarget')" min-width="170">
              <template #default="{ row }">
                {{ row.targetName || row.targetId }}
                <span v-if="row.targetName" class="cluster-muted">（{{ row.targetId }}）</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('cluster.eventState')" width="90">
              <template #default="{ row }">
                <el-tag
                  size="small"
                  :type="row.state === 'ONLINE' ? 'success' : row.state === 'UNSHARED' ? 'warning' : 'danger'"
                >
                  {{ stateLabel(row.state) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column :label="t('cluster.peerName')" min-width="120">
              <template #default="{ row }">{{ row.ownerNodeName || row.ownerNodeId || '-' }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.eventReason')" min-width="120">
              <template #default="{ row }">{{ reasonLabel(row.reason) }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.eventDuration')" width="100">
              <template #default="{ row }">{{ fmtDuration(row.durationMs) }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.eventDetectedBy')" min-width="120">
              <template #default="{ row }"><code>{{ shortId(row.detectedBy) }}</code></template>
            </el-table-column>
          </el-table>
          <div class="cluster-pager">
            <el-pagination
              layout="total, prev, pager, next"
              :total="events.total"
              :page-size="events.size"
              :current-page="events.page"
              @current-change="changeEventPage"
            />
          </div>
        </section>

        <!-- 操作审计 -->
        <section class="cluster-section">
          <div class="cluster-section__title">{{ t('cluster.auditSection') }}</div>
          <el-table :data="audit.records" size="small" class="cluster-table">
            <template #empty>{{ t('cluster.noAudit') }}</template>
            <el-table-column :label="t('cluster.auditTime')" width="160">
              <template #default="{ row }">{{ fmtTime(row.occurredAt) }}</template>
            </el-table-column>
            <el-table-column :label="t('cluster.auditNode')" min-width="130">
              <template #default="{ row }">
                {{ row.nodeName || row.nodeId }}
                <span v-if="row.nodeName && row.nodeName !== row.nodeId" class="cluster-muted">（{{ shortId(row.nodeId) }}）</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('cluster.auditAction')" prop="action" min-width="130" />
            <el-table-column :label="t('cluster.auditTarget')" prop="target" min-width="200" />
            <el-table-column :label="t('cluster.auditResult')" prop="result" min-width="150" />
          </el-table>
          <div class="cluster-pager">
            <el-pagination
              layout="total, prev, pager, next"
              :total="audit.total"
              :page-size="audit.size"
              :current-page="audit.page"
              @current-change="changeAuditPage"
            />
          </div>
        </section>
      </el-card>

      <LiteScreen
        v-if="screenDevice"
        :device="screenDevice"
        :start-large="true"
        realtime
        @large-close="closeScreen"
      />
    </div>
  </Page>
</template>

<style scoped>
.cluster-page {
  height: 100%;
  overflow: auto;
  padding: 8px;
}

.cluster-card {
  min-height: 100%;
}

.cluster-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.cluster-title {
  font-size: 18px;
  font-weight: 600;
}

.cluster-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.cluster-section {
  margin-bottom: 22px;
}

.cluster-section__title {
  margin-bottom: 8px;
  font-size: 14px;
  font-weight: 600;
}

.cluster-section__row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.cluster-section__row .cluster-section__title {
  margin-bottom: 0;
}

.cluster-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}

.cluster-label {
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.cluster-name-input {
  width: 220px;
}

.cluster-invite-input {
  flex: 1;
  min-width: 280px;
}

.cluster-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  margin-bottom: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.cluster-hint {
  margin-bottom: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.cluster-stats {
  display: flex;
  gap: 12px;
  margin: 10px 0 18px;
}

.cluster-stat {
  min-width: 130px;
  padding: 10px 14px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.cluster-stat__num {
  font-size: 20px;
  font-weight: 600;
}

.cluster-stat__label {
  margin-top: 2px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.cluster-invite {
  padding: 10px;
  margin-bottom: 12px;
  background: var(--el-fill-color-light);
  border-radius: 6px;
}

.cluster-invite__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
  font-size: 13px;
}

.cluster-table {
  margin-bottom: 8px;
}

.cluster-muted {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.cluster-busy-tag {
  margin-left: 4px;
}

.cluster-filter {
  width: 130px;
}

.cluster-pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 4px;
}
</style>
