<script lang="ts" setup>
/**
 * 团队共享（不区分个人 / 企业账号）：
 *  - 主机共享：主机管理员创建团队、生成一次性邀请串（含主机局域网地址与证书指纹）、查看 / 移除成员、停止共享；
 *  - 加入的主机：成员粘贴邀请串加入主机后，可把数据源切换到主机（本机后端把数据请求转发到主机），也可随时切回本机。
 */
import type {
  PullableResource,
  PullResourceType,
  TeamHostConnection,
  TeamInvite,
  TeamMember,
  TeamPermission,
  TeamStatus,
} from '#/api';

import { computed, onMounted, ref } from 'vue';

import { Page } from '@vben/common-ui';

import { CopyDocument } from '@element-plus/icons-vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';

import {
  activateHostApi,
  createTeamInviteApi,
  deactivateHostApi,
  getHostListApi,
  getTeamMembersApi,
  getTeamStatusApi,
  joinHostApi,
  listPullableApi,
  pullToLocalApi,
  removeHostApi,
  revokeTeamMemberApi,
  saveTeamApi,
  stopTeamServerApi,
} from '#/api';

defineOptions({ name: 'TeamShare' });

const { t } = useI18n();

const loading = ref(false);
const saving = ref(false);
const inviteLoading = ref(false);
const joining = ref(false);
const busyId = ref<null | number>(null);

const status = ref<null | TeamStatus>(null);
const members = ref<TeamMember[]>([]);
const hosts = ref<TeamHostConnection[]>([]);

const teamName = ref('');
const teamPermission = ref<TeamPermission>('operate');
const invite = ref<null | TeamInvite>(null);
const inviteInput = ref('');

const team = computed(() => status.value?.team ?? null);
const canManage = computed(() => status.value?.canManage === true);
const activeHost = computed(() => hosts.value.find((h) => h.active) ?? null);

function permLabel(p: string) {
  return p === 'view' ? t('team.permView') : t('team.permOperate');
}
function realmLabel(r?: string) {
  if (r === 'business') return t('team.realmBusiness');
  if (r === 'consumer') return t('team.realmPersonal');
  return '-';
}
function statusLabel(s: string) {
  if (s === 'revoked') return t('team.statusRevoked');
  if (s === 'left') return t('team.statusLeft');
  return t('team.statusActive');
}
function fmtTime(ms?: null | number) {
  if (!ms) return '-';
  const d = new Date(ms);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

async function load() {
  loading.value = true;
  try {
    const [s, h] = await Promise.all([getTeamStatusApi(), getHostListApi()]);
    status.value = s;
    hosts.value = h.hosts ?? [];
    if (s.team) {
      teamName.value = s.team.name;
      teamPermission.value = s.team.permission;
    }
    if (s.canManage) {
      members.value = (await getTeamMembersApi()) ?? [];
    } else {
      members.value = [];
    }
  } catch {
    // 请求拦截器已提示
  } finally {
    loading.value = false;
  }
}

async function saveTeam() {
  const name = teamName.value.trim();
  if (!name) {
    ElMessage.warning(t('team.teamNamePlaceholder'));
    return;
  }
  saving.value = true;
  try {
    status.value = await saveTeamApi({ name, permission: teamPermission.value });
    if (!status.value.canManage) status.value.canManage = true;
    ElMessage.success(t('team.teamSaved'));
    await load();
  } catch {
    // 已提示
  } finally {
    saving.value = false;
  }
}

async function generateInvite() {
  inviteLoading.value = true;
  try {
    invite.value = await createTeamInviteApi({
      permission: teamPermission.value,
      hours: 24,
    });
    await load();
  } catch {
    // 已提示
  } finally {
    inviteLoading.value = false;
  }
}

async function copyInvite() {
  if (!invite.value) return;
  try {
    await navigator.clipboard.writeText(invite.value.invite);
    ElMessage.success(t('team.copied'));
  } catch {
    ElMessage.warning(t('team.copyFailed'));
  }
}

async function stopShare() {
  try {
    await ElMessageBox.confirm(t('team.stopShareConfirm'), t('team.stopShare'), {
      confirmButtonText: t('team.stopShare'),
      cancelButtonText: t('common.cancel'),
      type: 'warning',
    });
  } catch {
    return;
  }
  try {
    await stopTeamServerApi();
    invite.value = null;
    ElMessage.success(t('team.stopped'));
    await load();
  } catch {
    // 已提示
  }
}

async function revokeMember(m: TeamMember) {
  const name = m.name || m.username || String(m.id);
  try {
    await ElMessageBox.confirm(
      t('team.revokeConfirm', { name }),
      t('team.revoke'),
      {
        confirmButtonText: t('team.revoke'),
        cancelButtonText: t('common.cancel'),
        type: 'warning',
      },
    );
  } catch {
    return;
  }
  busyId.value = m.id;
  try {
    await revokeTeamMemberApi(m.id);
    ElMessage.success(t('team.revoked'));
    await load();
  } catch {
    // 已提示
  } finally {
    busyId.value = null;
  }
}

async function joinHost() {
  const inviteStr = inviteInput.value.trim();
  if (!inviteStr) {
    ElMessage.warning(t('team.invitePlaceholder'));
    return;
  }
  joining.value = true;
  try {
    const res: any = await joinHostApi(inviteStr);
    inviteInput.value = '';
    ElMessage.success(t('team.joined', { name: res?.teamName || '' }));
    await load();
  } catch {
    // 已提示
  } finally {
    joining.value = false;
  }
}

async function activateHost(h: TeamHostConnection) {
  busyId.value = h.id;
  try {
    await activateHostApi(h.id);
    ElMessage.success(t('team.activated'));
    setTimeout(() => window.location.reload(), 500);
  } catch {
    busyId.value = null;
  }
}

async function deactivateHost() {
  busyId.value = -1;
  try {
    await deactivateHostApi();
    ElMessage.success(t('team.deactivated'));
    setTimeout(() => window.location.reload(), 500);
  } catch {
    busyId.value = null;
  }
}

async function removeHost(h: TeamHostConnection) {
  const name = h.teamName || h.hostUrl;
  try {
    await ElMessageBox.confirm(
      t('team.removeHostConfirm', { name }),
      t('team.removeHost'),
      {
        confirmButtonText: t('team.removeHost'),
        cancelButtonText: t('common.cancel'),
        type: 'warning',
      },
    );
  } catch {
    return;
  }
  busyId.value = h.id;
  try {
    await removeHostApi(h.id);
    ElMessage.success(t('team.hostRemoved'));
    await load();
    if (h.active) setTimeout(() => window.location.reload(), 500);
  } catch {
    // 已提示
  } finally {
    busyId.value = null;
  }
}

// ───────────────────────── 把主机资源拉到本机（分配到本机） ─────────────────────────

const pullVisible = ref(false);
const pullTab = ref<PullResourceType>('account');
const pullKeyword = ref('');
const pullLoading = ref(false);
const pulling = ref(false);
const pullRows = ref<PullableResource[]>([]);
const pullTotal = ref(0);
const pullSelection = ref<PullableResource[]>([]);
const pullTable = ref<any>();

function pullTypeLabel(tpe: PullResourceType) {
  if (tpe === 'account') return t('team.pullTabAccount');
  if (tpe === 'proxy') return t('team.pullTabProxy');
  return t('team.pullTabDevice');
}

async function loadPullRows() {
  if (!activeHost.value) return;
  pullLoading.value = true;
  try {
    const r = await listPullableApi({
      type: pullTab.value,
      keyword: pullKeyword.value.trim() || undefined,
      current: 1,
      size: 100,
    });
    pullRows.value = r?.rows ?? [];
    pullTotal.value = r?.total ?? 0;
  } catch {
    pullRows.value = [];
    pullTotal.value = 0;
  } finally {
    pullLoading.value = false;
  }
}

function openPull() {
  if (!activeHost.value) {
    ElMessage.warning(t('team.pullNeedActive'));
    return;
  }
  pullTab.value = 'account';
  pullKeyword.value = '';
  pullSelection.value = [];
  pullRows.value = [];
  pullTotal.value = 0;
  pullVisible.value = true;
  loadPullRows();
}

function onPullTabChange() {
  pullSelection.value = [];
  pullKeyword.value = '';
  loadPullRows();
}

function onPullSelection(rows: PullableResource[]) {
  pullSelection.value = rows;
}

async function submitPull() {
  const ids = pullSelection.value.map((r) => r.id);
  if (ids.length === 0) {
    ElMessage.warning(t('team.pullNoSelection'));
    return;
  }
  const type = pullTab.value;
  const label = pullTypeLabel(type);
  try {
    await ElMessageBox.confirm(
      t('team.pullConfirm', { n: ids.length, type: label }),
      t('team.pullConfirmTitle'),
      {
        confirmButtonText: t('team.pullConfirmOk'),
        cancelButtonText: t('common.cancel'),
        type: 'warning',
      },
    );
  } catch {
    return;
  }
  pulling.value = true;
  try {
    const r = await pullToLocalApi({ type, ids });
    ElMessage.success(
      t('team.pullResult', { pulled: r?.pulled ?? 0, skipped: r?.skipped ?? 0 }),
    );
    if (r?.failed?.length) {
      ElMessage.warning(
        t('team.pullFailed', {
          n: r.failed.length,
          msg: r.failed.map((f) => `#${f.hostId} ${f.msg}`).join('；'),
        }),
      );
    }
    pullSelection.value = [];
    if (pullTable.value) pullTable.value.clearSelection();
    pullVisible.value = false;
  } catch {
    // 业务错误由请求拦截器弹出
  } finally {
    pulling.value = false;
  }
}

onMounted(load);
</script>

<template>
  <Page auto-content-height>
    <div v-loading="loading" class="team-page">
      <el-alert
        v-if="activeHost"
        class="team-banner"
        type="warning"
        :closable="false"
        show-icon
      >
        <template #title>
          <span class="team-banner__text">
            {{
              activeHost.teamName
                ? t('team.hostModeBanner', { name: activeHost.teamName })
                : t('team.hostModeBannerFallback')
            }}
            <el-tag v-if="activeHost.permission === 'view'" size="small" type="info">
              {{ t('team.readonly') }}
            </el-tag>
          </span>
          <el-button
            size="small"
            type="warning"
            :loading="busyId === -1"
            @click="deactivateHost"
          >
            {{ t('team.backToLocal') }}
          </el-button>
        </template>
      </el-alert>

      <el-card shadow="never" class="team-card">
        <template #header>
          <div class="team-card__head">
            <div>
              <div class="team-card__title">{{ t('team.title') }}</div>
              <div class="team-card__sub">{{ t('team.subtitle') }}</div>
            </div>
          </div>
        </template>

        <!-- 主机共享 -->
        <section class="team-section">
          <div class="team-section__title">{{ t('team.hostSection') }}</div>
          <el-alert
            v-if="status && !canManage"
            type="info"
            :closable="false"
            :title="t('team.adminOnly')"
          />
          <template v-else-if="status">
            <div class="team-row">
              <label class="team-label">{{ t('team.teamName') }}</label>
              <el-input
                v-model="teamName"
                class="team-input"
                maxlength="60"
                :placeholder="t('team.teamNamePlaceholder')"
              />
              <label class="team-label">{{ t('team.defaultPermission') }}</label>
              <el-radio-group v-model="teamPermission">
                <el-radio-button value="operate">
                  {{ t('team.permOperate') }}
                </el-radio-button>
                <el-radio-button value="view">
                  {{ t('team.permView') }}
                </el-radio-button>
              </el-radio-group>
              <el-button type="primary" :loading="saving" @click="saveTeam">
                {{ team ? t('team.saveTeam') : t('team.createTeam') }}
              </el-button>
            </div>
            <div class="team-hint">
              {{
                teamPermission === 'view'
                  ? t('team.permViewHint')
                  : t('team.permOperateHint')
              }}
            </div>

            <template v-if="team">
              <div class="team-row">
                <el-tag :type="status.server?.enabled ? 'success' : 'info'">
                  {{
                    status.server?.enabled
                      ? t('team.serverOn')
                      : t('team.serverOff')
                  }}
                </el-tag>
                <span v-if="status.server?.urls?.length" class="team-urls">
                  {{ t('team.serverUrls') }}：{{ status.server.urls.join(' / ') }}
                </span>
                <el-button
                  type="primary"
                  :icon="CopyDocument"
                  :loading="inviteLoading"
                  @click="generateInvite"
                >
                  {{ t('team.inviteBtn') }}
                </el-button>
                <el-button
                  v-if="status.server?.enabled"
                  type="danger"
                  plain
                  @click="stopShare"
                >
                  {{ t('team.stopShare') }}
                </el-button>
              </div>

              <div v-if="invite" class="team-invite">
                <div class="team-invite__head">
                  <span>{{ t('team.inviteTitle') }}</span>
                  <el-button
                    link
                    type="primary"
                    :icon="CopyDocument"
                    @click="copyInvite"
                  >
                    {{ t('team.copy') }}
                  </el-button>
                </div>
                <el-input
                  class="team-invite__text"
                  type="textarea"
                  :rows="3"
                  readonly
                  :model-value="invite.invite"
                />
                <div class="team-hint">
                  {{ t('team.inviteHint') }} ·
                  {{ t('team.expiresAt') }} {{ fmtTime(invite.expiresAt) }}
                </div>
              </div>

              <div class="team-subtitle">{{ t('team.members') }}</div>
              <el-table :data="members" size="small" empty-text=" ">
                <template #empty>{{ t('team.noMembers') }}</template>
                <el-table-column
                  :label="t('team.memberName')"
                  min-width="120"
                  prop="name"
                />
                <el-table-column
                  :label="t('team.memberAccount')"
                  min-width="140"
                  prop="username"
                />
                <el-table-column
                  :label="t('team.memberRealm')"
                  width="80"
                >
                  <template #default="{ row }">
                    {{ realmLabel(row.realm) }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('team.memberPermission')"
                  width="90"
                >
                  <template #default="{ row }">
                    <el-tag
                      size="small"
                      :type="row.permission === 'view' ? 'info' : 'success'"
                    >
                      {{ permLabel(row.permission) }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column :label="t('team.memberStatus')" width="90">
                  <template #default="{ row }">
                    <el-tag
                      size="small"
                      :type="row.status === 'active' ? 'success' : 'info'"
                    >
                      {{ statusLabel(row.status) }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('team.memberJoined')"
                  width="150"
                >
                  <template #default="{ row }">
                    {{ fmtTime(row.joinedAt) }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('team.memberLastSeen')"
                  width="150"
                >
                  <template #default="{ row }">
                    {{ fmtTime(row.lastSeenAt) }}
                  </template>
                </el-table-column>
                <el-table-column
                  :label="t('team.memberIp')"
                  min-width="120"
                  prop="clientIp"
                />
                <el-table-column :label="t('team.memberAction')" width="90">
                  <template #default="{ row }">
                    <el-button
                      v-if="row.status === 'active'"
                      link
                      type="danger"
                      :loading="busyId === row.id"
                      @click="revokeMember(row)"
                    >
                      {{ t('team.revoke') }}
                    </el-button>
                  </template>
                </el-table-column>
              </el-table>
            </template>
          </template>
        </section>

        <el-divider />

        <!-- 加入的主机 -->
        <section class="team-section">
          <div class="team-section__title">{{ t('team.joinSection') }}</div>
          <div class="team-row">
            <label class="team-label">{{ t('team.inviteInputLabel') }}</label>
            <el-input
              v-model="inviteInput"
              class="team-invite-input"
              clearable
              :placeholder="t('team.invitePlaceholder')"
            />
            <el-button type="primary" :loading="joining" @click="joinHost">
              {{ t('team.joinBtn') }}
            </el-button>
          </div>
          <div class="team-hint">{{ t('team.reloadHint') }}</div>

          <div class="team-subtitle">{{ t('team.hosts') }}</div>
          <el-table :data="hosts" size="small" empty-text=" ">
            <template #empty>{{ t('team.noHosts') }}</template>
            <el-table-column :label="t('team.hostTeam')" min-width="140">
              <template #default="{ row }">
                {{ row.teamName || '-' }}
              </template>
            </el-table-column>
            <el-table-column
              :label="t('team.hostAddress')"
              min-width="200"
              prop="hostUrl"
            />
            <el-table-column :label="t('team.hostPermission')" width="90">
              <template #default="{ row }">
                <el-tag
                  size="small"
                  :type="row.permission === 'view' ? 'info' : 'success'"
                >
                  {{ permLabel(row.permission) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column :label="t('team.hostStatus')" width="100">
              <template #default="{ row }">
                <el-tag size="small" :type="row.online ? 'success' : 'danger'">
                  {{ row.online ? t('team.hostOnline') : t('team.hostOffline') }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column :label="t('team.hostActive')" width="120">
              <template #default="{ row }">
                <el-tag v-if="row.active" size="small" type="warning">
                  {{ t('team.hostCurrent') }}
                </el-tag>
                <span v-else class="team-muted">-</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('team.memberAction')" width="360">
              <template #default="{ row }">
                <el-button
                  v-if="!row.active"
                  size="small"
                  type="primary"
                  :loading="busyId === row.id"
                  @click="activateHost(row)"
                >
                  {{ t('team.activate') }}
                </el-button>
                <el-button
                  v-else
                  size="small"
                  type="warning"
                  :loading="busyId === -1"
                  @click="deactivateHost"
                >
                  {{ t('team.deactivate') }}
                </el-button>
                <el-button
                  v-if="row.active"
                  size="small"
                  type="primary"
                  plain
                  data-testid="team-pull-open"
                  @click="openPull"
                >
                  {{ t('team.pullBtn') }}
                </el-button>
                <el-button
                  size="small"
                  type="danger"
                  plain
                  :loading="busyId === row.id"
                  @click="removeHost(row)"
                >
                  {{ t('team.removeHost') }}
                </el-button>
              </template>
            </el-table-column>
          </el-table>
          <div class="team-hint">{{ t('team.limitation') }}</div>
        </section>
      </el-card>

      <!-- 把主机资源拉到本机 -->
      <el-dialog
        v-model="pullVisible"
        :title="t('team.pullTitle')"
        width="760px"
        destroy-on-close
      >
        <div class="team-hint">{{ t('team.pullDesc') }}</div>
        <el-alert
          type="info"
          :closable="false"
          :title="t('team.pullNote')"
          class="team-pull-note"
        />
        <el-tabs v-model="pullTab" @tab-change="onPullTabChange">
          <el-tab-pane :label="t('team.pullTabAccount')" name="account" />
          <el-tab-pane :label="t('team.pullTabProxy')" name="proxy" />
          <el-tab-pane :label="t('team.pullTabDevice')" name="device" />
        </el-tabs>
        <div class="team-row">
          <el-input
            v-model="pullKeyword"
            class="team-invite-input"
            clearable
            :placeholder="t('team.pullSearchPlaceholder')"
            @keyup.enter="loadPullRows"
            @clear="loadPullRows"
          />
          <el-button type="primary" plain :loading="pullLoading" @click="loadPullRows">
            {{ t('team.pullSearch') }}
          </el-button>
          <span class="team-muted">
            {{ t('team.pullTotal', { total: pullTotal }) }}
          </span>
        </div>
        <el-table
          ref="pullTable"
          v-loading="pullLoading"
          :data="pullRows"
          size="small"
          max-height="360"
          empty-text=" "
          @selection-change="onPullSelection"
        >
          <template #empty>{{ t('team.pullLoadEmpty') }}</template>
          <el-table-column type="selection" width="44" />
          <el-table-column :label="t('team.pullName')" min-width="160" prop="name" />
          <el-table-column :label="t('team.pullDetail')" min-width="300" prop="detail" />
        </el-table>
        <template #footer>
          <span class="team-muted team-pull-count">
            {{ t('team.pullSelected', { n: pullSelection.length }) }}
          </span>
          <el-button @click="pullVisible = false">{{ t('common.cancel') }}</el-button>
          <el-button
            type="primary"
            :loading="pulling"
            :disabled="pullSelection.length === 0"
            data-testid="team-pull-submit"
            @click="submitPull"
          >
            {{ t('team.pullConfirmOk') }}
          </el-button>
        </template>
      </el-dialog>
    </div>
  </Page>
</template>

<style scoped>
.team-page {
  padding: 12px;
  overflow: auto;
}

.team-banner {
  margin-bottom: 12px;
}

.team-banner__text {
  display: inline-flex;
  gap: 8px;
  align-items: center;
  margin-right: 12px;
}

.team-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.team-card__title {
  font-size: 16px;
  font-weight: 600;
}

.team-card__sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.team-section + .team-section {
  margin-top: 8px;
}

.team-section__title {
  margin-bottom: 12px;
  font-size: 14px;
  font-weight: 600;
}

.team-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-bottom: 10px;
}

.team-label {
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.team-input {
  width: 220px;
}

.team-invite-input {
  width: 520px;
  max-width: 100%;
}

.team-hint {
  margin-bottom: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.team-urls {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.team-invite {
  padding: 10px 12px;
  margin-bottom: 12px;
  background: var(--el-fill-color-light);
  border-radius: 6px;
}

.team-invite__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
  font-size: 13px;
  font-weight: 500;
}

.team-invite__text :deep(textarea) {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  word-break: break-all;
}

.team-subtitle {
  margin: 12px 0 8px;
  font-size: 13px;
  font-weight: 500;
}

.team-muted {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.team-pull-note {
  margin-bottom: 10px;
}

.team-pull-count {
  margin-right: 10px;
}
</style>
