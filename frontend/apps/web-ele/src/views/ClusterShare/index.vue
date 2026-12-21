<script lang="ts" setup>
/**
 * 集群共享（多机集群）：
 * 顶部概览：本机节点状态、在线节点数、共享设备数与「邀请节点 / 加入集群」主操作；
 * 三个 Tab：节点管理 / 共享设备 / 离线与审计（含折叠的技术诊断：设备路由表）。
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

type TabName = 'devices' | 'logs' | 'nodes';

const loading = ref(false);
const busy = ref('');
const activeTab = ref<TabName>('nodes');
const status = ref<null | ClusterStatus>(null);
const nodeName = ref('');
const peers = ref<ClusterPeer[]>([]);
const routes = ref<ClusterRoute[]>([]);
const devices = ref<ClusterDevice[]>([]);
const discovered = ref<DiscoveredNode[]>([]);
const invite = ref<null | ClusterInvite>(null);
const inviteInput = ref('');
const inviteDialogVisible = ref(false);
const joinDialogVisible = ref(false);
const logsDetailOpen = ref<string[]>([]);
const technicalOpen = ref<string[]>([]);

const events = ref<ClusterEventsPage>({
  page: 1,
  records: [],
  size: 20,
  total: 0,
});
const eventKind = ref('');
const eventState = ref('');
const eventPage = ref(1);

const audit = ref<ClusterAuditPage>({
  page: 1,
  records: [],
  size: 20,
  total: 0,
});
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
    const [r] = await Promise.all([
      getClusterRoutesApi(),
      loadLive(),
      loadEvents(),
      loadAudit(),
    ]);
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
    inviteDialogVisible.value = true;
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

function openJoinDialog() {
  inviteInput.value = '';
  joinDialogVisible.value = true;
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
    joinDialogVisible.value = false;
    ElMessage.success(
      t('cluster.joined', { name: res?.name || res?.nodeName || '' }),
    );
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
    await ElMessageBox.confirm(
      t('cluster.stopClusterConfirm'),
      t('cluster.stopCluster'),
      {
        confirmButtonText: t('cluster.stopCluster'),
        cancelButtonText: t('common.cancel'),
        type: 'warning',
      },
    );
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
    ElMessage.success(
      shared ? t('cluster.sharedOn') : t('cluster.sharedOff'),
    );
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
      <div class="cluster-overview">
        <div class="cluster-overview__head">
          <div>
            <div class="cluster-overview__title">
              {{ t('cluster.title') }}
              <el-tag
                v-if="status"
                size="small"
                :type="status.clusterEnabled ? 'success' : 'info'"
              >
                {{
                  status.clusterEnabled
                    ? t('cluster.clusterOn')
                    : t('cluster.clusterOff')
                }}
              </el-tag>
            </div>
            <div class="cluster-overview__sub">
              {{ t('cluster.overviewSubtitle') }}
            </div>
          </div>
          <div class="cluster-overview__actions">
            <el-button
              type="primary"
              :icon="CopyDocument"
              :loading="busy === 'invite'"
              @click="generateInvite"
            >
              {{ t('cluster.inviteBtn') }}
            </el-button>
            <el-button type="success" plain @click="openJoinDialog">
              {{ t('cluster.joinBtn') }}
            </el-button>
          </div>
        </div>
        <div v-if="status" class="cluster-stats">
          <div class="cluster-stat cluster-stat--node">
            <div class="cluster-stat__label">{{ t('cluster.nodeSection') }}</div>
            <div class="cluster-stat__num cluster-stat__num--text">
              {{ status.name || '-' }}
            </div>
          </div>
          <div class="cluster-stat">
            <div class="cluster-stat__num">
              {{ status.onlinePeers }}/{{ status.totalPeers }}
            </div>
            <div class="cluster-stat__label">{{ t('cluster.onlinePeers') }}</div>
          </div>
          <div class="cluster-stat">
            <div class="cluster-stat__num">{{ status.sharedDevices }}</div>
            <div class="cluster-stat__label">{{ t('cluster.sharedDevices') }}</div>
          </div>
        </div>
      </div>

      <el-card shadow="never" class="cluster-card">
        <el-tabs v-model="activeTab" class="cluster-tabs">
          <!-- 节点管理 -->
          <el-tab-pane :label="t('cluster.tabNodes')" name="nodes">
            <section class="cluster-section">
              <div class="cluster-section__title">
                {{ t('cluster.nodeSection') }}
              </div>
              <div v-if="status" class="cluster-row">
                <label class="cluster-label">
                  {{ t('cluster.nodeName') }}
                </label>
                <el-input
                  id="cluster-node-name"
                  v-model="nodeName"
                  class="cluster-name-input"
                  maxlength="40"
                  :placeholder="t('cluster.nodeNamePlaceholder')"
                />
                <el-button
                  type="primary"
                  :loading="busy === 'name'"
                  @click="saveNodeName"
                >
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
            </section>

            <section class="cluster-section">
              <div class="cluster-section__row">
                <div class="cluster-section__title">
                  {{ t('cluster.peersSection') }}
                </div>
              </div>
              <el-table :data="peers" size="small" class="cluster-table">
                <template #empty>{{ t('cluster.noPeers') }}</template>
                <el-table-column
                  :label="t('cluster.peerName')"
                  min-width="150"
                >
                  <template #default="{ row }">
                    <div>{{ row.name || '-' }}</div>
                    <div class="cluster-muted">
                      {{ shortId(row.nodeId) }}
                    </div>
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.peerAddress')"
                  prop="baseUrl"
                  min-width="190"
                />
                <el-table-column
                  :label="t('cluster.peerStatus')"
                  width="90"
                >
                  <template #default="{ row }">
                    <el-tag
                      size="small"
                      :type="row.online ? 'success' : 'danger'"
                    >
                      {{
                        row.online
                          ? t('cluster.peerOnline')
                          : t('cluster.peerOffline')
                      }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.peerPermission')"
                  width="150"
                >
                  <template #default="{ row }">
                    <el-select
                      :model-value="row.permission"
                      size="small"
                      :disabled="busy === row.nodeId"
                      @change="(v: any) => changePermission(row, v)"
                    >
                      <el-option
                        value="operate"
                        :label="t('cluster.peerPermOperate')"
                      />
                      <el-option
                        value="view"
                        :label="t('cluster.peerPermView')"
                      />
                    </el-select>
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.peerLastSeen')"
                  width="160"
                >
                  <template #default="{ row }">
                    {{ fmtTime(row.lastSeenAt) }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.peerAction')"
                  width="90"
                >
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

            <section class="cluster-section">
              <div class="cluster-section__row">
                <div class="cluster-section__title">
                  {{ t('cluster.discoverTitle') }}
                </div>
              </div>
              <div class="cluster-hint">{{ t('cluster.discoverHint') }}</div>
              <el-table :data="discovered" size="small" class="cluster-table">
                <template #empty>{{ t('cluster.noDiscovered') }}</template>
                <el-table-column
                  :label="t('cluster.discoverName')"
                  prop="name"
                  min-width="130"
                />
                <el-table-column
                  :label="t('cluster.discoverAddress')"
                  min-width="180"
                >
                  <template #default="{ row }">
                    {{ row.host }}:{{ row.port }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.discoverDevices')"
                  prop="deviceCount"
                  width="90"
                />
                <el-table-column
                  :label="t('cluster.discoverLastSeen')"
                  width="160"
                >
                  <template #default="{ row }">
                    {{ fmtTime(row.seenAt) }}
                  </template>
                </el-table-column>
              </el-table>
            </section>

            <el-collapse v-model="technicalOpen" class="cluster-collapse">
              <el-collapse-item
                :title="t('cluster.technicalDetails')"
                name="technical"
              >
                <div v-if="status" class="cluster-meta">
                  <span>
                    {{ t('cluster.nodeId') }}：<code>{{ status.nodeId }}</code>
                  </span>
                  <span v-if="status.urls?.length">
                    {{ t('cluster.nodeUrls') }}：
                    {{ status.urls.join(' / ') }}
                  </span>
                  <span v-if="status.fingerprint">
                    {{ t('cluster.fingerprint') }}：
                    <code>{{ status.fingerprint }}</code>
                  </span>
                </div>
              </el-collapse-item>
            </el-collapse>
          </el-tab-pane>

          <!-- 共享设备 -->
          <el-tab-pane :label="t('cluster.tabDevices')" name="devices">
            <section class="cluster-section">
              <div class="cluster-section__title">
                {{ t('cluster.devicesSection') }}
              </div>
              <div class="cluster-hint">{{ t('cluster.devicesHint') }}</div>
              <el-table :data="devices" size="small" class="cluster-table">
                <template #empty>{{ t('cluster.noDevices') }}</template>
                <el-table-column
                  :label="t('cluster.deviceName')"
                  min-width="150"
                >
                  <template #default="{ row }">
                    <div>{{ row.name || '-' }}</div>
                    <div class="cluster-muted">{{ row.deviceKey }}</div>
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.deviceType')"
                  width="110"
                >
                  <template #default="{ row }">
                    {{ typeLabel(row.connectionType) }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.deviceOwner')"
                  min-width="130"
                >
                  <template #default="{ row }">
                    {{ row.self ? t('cluster.deviceSelf') : row.ownerName }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.deviceStatus')"
                  width="150"
                >
                  <template #default="{ row }">
                    <el-tag
                      size="small"
                      :type="row.status === 'ONLINE' ? 'success' : 'info'"
                    >
                      {{ stateLabel(row.status) }}
                    </el-tag>
                    <el-tag
                      v-if="row.busy"
                      size="small"
                      type="warning"
                      class="cluster-busy-tag"
                    >
                      {{ t('cluster.busy') }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.shareColumn')"
                  width="110"
                >
                  <template #default="{ row }">
                    <el-switch
                      v-if="row.self"
                      :model-value="row.shared !== false"
                      :loading="busy === `share:${row.deviceKey}`"
                      @change="(v: any) => toggleShare(row, v)"
                    />
                    <span v-else class="cluster-muted">
                      {{ t('cluster.sharedRemote') }}
                    </span>
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.peerAction')"
                  width="110"
                >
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
          </el-tab-pane>

          <!-- 离线与审计 -->
          <el-tab-pane :label="t('cluster.tabLogs')" name="logs">
            <section class="cluster-section">
              <div class="cluster-section__title">
                {{ t('cluster.eventsSection') }}
              </div>
              <div class="cluster-row">
                <label class="cluster-label">
                  {{ t('cluster.eventKind') }}
                </label>
                <el-select v-model="eventKind" class="cluster-filter" clearable>
                  <el-option value="" :label="t('cluster.eventAll')" />
                  <el-option value="NODE" :label="t('cluster.eventNode')" />
                  <el-option
                    value="DEVICE"
                    :label="t('cluster.eventDevice')"
                  />
                </el-select>
                <label class="cluster-label">
                  {{ t('cluster.eventState') }}
                </label>
                <el-select v-model="eventState" class="cluster-filter" clearable>
                  <el-option value="" :label="t('cluster.eventAll')" />
                  <el-option
                    value="OFFLINE"
                    :label="t('cluster.statusOffline')"
                  />
                  <el-option
                    value="ONLINE"
                    :label="t('cluster.statusOnline')"
                  />
                </el-select>
                <el-button type="primary" @click="queryEvents">
                  {{ t('cluster.query') }}
                </el-button>
              </div>
              <el-table :data="events.records" size="small" class="cluster-table">
                <template #empty>{{ t('cluster.noEvents') }}</template>
                <el-table-column
                  :label="t('cluster.eventTime')"
                  width="160"
                >
                  <template #default="{ row }">
                    {{ fmtTime(row.occurredAt) }}
                  </template>
                </el-table-column>
                <el-table-column :label="t('cluster.eventKind')" width="80">
                  <template #default="{ row }">
                    {{
                      row.kind === 'NODE'
                        ? t('cluster.eventNode')
                        : t('cluster.eventDevice')
                    }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.eventTarget')"
                  min-width="170"
                >
                  <template #default="{ row }">
                    {{ row.targetName || row.targetId }}
                    <span v-if="row.targetName" class="cluster-muted">
                      （{{ row.targetId }}）
                    </span>
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.eventState')"
                  width="90"
                >
                  <template #default="{ row }">
                    <el-tag
                      size="small"
                      :type="
                        row.state === 'ONLINE'
                          ? 'success'
                          : row.state === 'UNSHARED'
                            ? 'warning'
                            : 'danger'
                      "
                    >
                      {{ stateLabel(row.state) }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column :label="t('cluster.peerName')" min-width="120">
                  <template #default="{ row }">
                    {{ row.ownerNodeName || row.ownerNodeId || '-' }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.eventReason')"
                  min-width="120"
                >
                  <template #default="{ row }">
                    {{ reasonLabel(row.reason) }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.eventDuration')"
                  width="100"
                >
                  <template #default="{ row }">
                    {{ fmtDuration(row.durationMs) }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.eventDetectedBy')"
                  min-width="120"
                >
                  <template #default="{ row }">
                    <code>{{ shortId(row.detectedBy) }}</code>
                  </template>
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

            <section class="cluster-section">
              <div class="cluster-section__title">
                {{ t('cluster.auditSection') }}
              </div>
              <el-table :data="audit.records" size="small" class="cluster-table">
                <template #empty>{{ t('cluster.noAudit') }}</template>
                <el-table-column
                  :label="t('cluster.auditTime')"
                  width="160"
                >
                  <template #default="{ row }">
                    {{ fmtTime(row.occurredAt) }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.auditNode')"
                  min-width="130"
                >
                  <template #default="{ row }">
                    {{ row.nodeName || row.nodeId }}
                    <span
                      v-if="row.nodeName && row.nodeName !== row.nodeId"
                      class="cluster-muted"
                    >
                      （{{ shortId(row.nodeId) }}）
                    </span>
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('cluster.auditAction')"
                  prop="action"
                  min-width="130"
                />
                <el-table-column
                  :label="t('cluster.auditTarget')"
                  prop="target"
                  min-width="200"
                />
                <el-table-column
                  :label="t('cluster.auditResult')"
                  prop="result"
                  min-width="150"
                />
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

            <el-collapse v-model="logsDetailOpen" class="cluster-collapse">
              <el-collapse-item
                :title="`${t('cluster.routesSection')}（${t('cluster.technicalDetails')}）`"
                name="routes"
              >
                <div class="cluster-section__row">
                  <div class="cluster-hint">{{ t('cluster.noRoutes') }}</div>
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
                  <el-table-column
                    :label="t('cluster.routeDevice')"
                    min-width="180"
                  >
                    <template #default="{ row }">
                      {{ row.deviceName || row.deviceKey }}
                      <span v-if="row.deviceName" class="cluster-muted">
                        （{{ row.deviceKey }}）
                      </span>
                    </template>
                  </el-table-column>
                  <el-table-column
                    :label="t('cluster.routeOwner')"
                    prop="ownerName"
                    min-width="120"
                  />
                  <el-table-column
                    :label="t('cluster.routeDirect')"
                    width="80"
                  >
                    <template #default="{ row }">
                      {{ row.direct ? t('cluster.yes') : t('cluster.no') }}
                    </template>
                  </el-table-column>
                  <el-table-column
                    :label="t('cluster.routePath')"
                    prop="path"
                    min-width="200"
                  />
                  <el-table-column
                    :label="t('cluster.routeVerified')"
                    width="160"
                  >
                    <template #default="{ row }">
                      {{ fmtTime(row.verifiedAt) }}
                    </template>
                  </el-table-column>
                  <el-table-column
                    :label="t('cluster.routeExpires')"
                    width="160"
                  >
                    <template #default="{ row }">
                      {{ fmtTime(row.expiresAt) }}
                    </template>
                  </el-table-column>
                </el-table>
              </el-collapse-item>
            </el-collapse>
          </el-tab-pane>
        </el-tabs>
      </el-card>

      <el-dialog
        v-model="inviteDialogVisible"
        :title="t('cluster.inviteTitle')"
        width="560px"
      >
        <p class="cluster-dialog-hint">{{ t('cluster.inviteHint') }}</p>
        <div v-if="invite" class="cluster-invite">
          <el-input
            type="textarea"
            :rows="4"
            readonly
            :model-value="invite.invite"
          />
          <div class="cluster-invite__foot">
            <span class="cluster-hint">
              {{ t('cluster.expiresAt') }} {{ fmtTime(invite.expiresAt) }}
            </span>
            <el-button
              type="primary"
              :icon="CopyDocument"
              @click="copyInvite"
            >
              {{ t('cluster.copy') }}
            </el-button>
          </div>
        </div>
        <template #footer>
          <el-button @click="inviteDialogVisible = false">
            {{ t('common.close') }}
          </el-button>
        </template>
      </el-dialog>

      <el-dialog
        v-model="joinDialogVisible"
        :title="t('cluster.joinDialogTitle')"
        width="560px"
      >
        <p class="cluster-dialog-hint">{{ t('cluster.joinDialogHint') }}</p>
        <el-input
          v-model="inviteInput"
          type="textarea"
          :rows="4"
          :placeholder="t('cluster.joinPlaceholder')"
        />
        <template #footer>
          <el-button @click="joinDialogVisible = false">
            {{ t('common.cancel') }}
          </el-button>
          <el-button
            type="primary"
            :loading="busy === 'join'"
            @click="joinNode"
          >
            {{ t('cluster.joinBtn') }}
          </el-button>
        </template>
      </el-dialog>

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

.cluster-overview {
  padding: 16px 18px;
  margin-bottom: 10px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}

.cluster-overview__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.cluster-overview__title {
  display: flex;
  gap: 8px;
  align-items: center;
  font-size: 18px;
  font-weight: 600;
}

.cluster-overview__sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.cluster-overview__actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.cluster-stats {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 14px;
}

.cluster-stat {
  min-width: 130px;
  padding: 10px 14px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.cluster-stat--node {
  min-width: 190px;
}

.cluster-stat__num {
  font-size: 20px;
  font-weight: 600;
}

.cluster-stat__num--text {
  overflow: hidden;
  font-size: 16px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cluster-stat__label {
  margin-top: 2px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.cluster-card {
  min-height: 360px;
}

.cluster-tabs {
  margin-top: -8px;
}

.cluster-section {
  margin-bottom: 20px;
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

.cluster-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.cluster-hint {
  margin-bottom: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.cluster-invite {
  padding: 10px;
  margin-top: 8px;
  background: var(--el-fill-color-light);
  border-radius: 6px;
}

.cluster-invite__foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8px;
}

.cluster-dialog-hint {
  margin: 0 0 10px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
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

.cluster-collapse {
  margin-top: 8px;
}
</style>
