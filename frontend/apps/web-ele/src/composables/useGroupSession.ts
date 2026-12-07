import type { ChannelDataType } from '@vmaos/webrtc-sdk';

import type { VmaosConnectionState } from '#/components/Vmaos/types';
import type { GroupBundle, GroupFollowerTicket } from '#/utils/group-ticket';

import { computed, nextTick, onScopeDispose, ref, shallowRef } from 'vue';

import { ControlGroupClient } from '@vmaos/webrtc-sdk';

import {
  postDeviceCloudConnectionTicketApi,
  postDeviceCloudScreenshotTokenApi,
} from '#/api/core/cloud';
import { extractCloudPreviews } from '#/utils/cloud-preview';
import { normalizeGroupBundle } from '#/utils/group-ticket';

export type FollowerState = 'failure' | 'pending' | 'ready';
export type GroupRole = 'follower' | 'none' | 'primary';

/** connect 的可选项 */
export interface GroupConnectOptions {
  /**
   * 是否保留上一轮已拿到的截图预览。
   *
   * 切换主控时旧预览在新票据返回前仍然有效，保留可避免从控卡片闪白。
   */
  keepPreviews?: boolean;
  /**
   * 参与同步的设备（含主控）。
   *
   * 群控成员与参与同步是两个概念：成员都会被接管并展示截图预览，
   * 但只有参与者才建立从控通道接收主控输入。缺省为全部成员参与。
   */
  participantIds?: string[];
}

/** waitUntilReady 的可选项 */
export interface WaitUntilReadyOptions {
  /** 是否等待从控通道全部「有结果」，默认 true */
  followers?: boolean;
  /** 轮询间隔（ms） */
  pollMs?: number;
  /** 超时时间（ms） */
  timeoutMs?: number;
}

const TICKET_DURATION_MS = 300_000;
const PREVIEW_DURATION_MS = 1_200_000;
const PREVIEW_RENEW_INTERVAL_MS = 19 * 60_000;
const PREVIEW_RENEW_THROTTLE_MS = 1500;
/** 续期失败后的重试间隔：失败不重排定时器的话，20 分钟令牌到期后所有从控画面会静默变空 */
const PREVIEW_RETRY_MS = 15_000;
const WAIT_READY_TIMEOUT_MS = 10_000;
const WAIT_READY_POLL_MS = 120;

function toMessage(raw: unknown): string {
  if (raw instanceof Error) return raw.message;
  if (raw && typeof raw === 'object' && 'message' in raw) {
    const message = (raw as { message?: unknown }).message;
    if (typeof message === 'string' && message.trim()) return message;
  }
  return '未知错误';
}

function sameIds(a: string[], b: string[]) {
  if (a.length !== b.length) return false;
  const set = new Set(a);
  return b.every((id) => set.has(id));
}

/** 单个从控房间的控制客户端 */
interface GroupClientEntry {
  client: ControlGroupClient;
  /** 房间令牌：票据一次性，令牌不同就必须换新客户端 */
  token: string;
}

/**
 * 投屏矩阵群控会话：
 * - 只维护一路主控 WebRTC（由主控卡片基于 manualTicket 创建）
 * - 从控只建 ControlGroupClient + 截图预览
 * - 负责取票、切换主控、预览续期和状态维护
 *
 * 成员（memberIds）与参与同步（participantIds）分离：
 * 所有成员都会被群控接管并显示截图预览，但只有参与者才建立从控通道。
 */
export function useGroupSession() {
  const bundle = shallowRef<GroupBundle | null>(null);
  const connecting = ref(false);
  const error = ref('');
  const previews = ref<Record<string, string>>({});
  const states = ref<Record<string, FollowerState>>({});
  /** 群控成员：全部成员都会被接管并展示截图预览 */
  const memberIds = ref<string[]>([]);
  /** 参与同步的成员（含主控），只有它们建立从控通道 */
  const participantIds = ref<string[]>([]);
  /** 主控卡片上报的连接状态，供 waitUntilReady 判断主控画面是否就绪 */
  const mainState = ref<VmaosConnectionState>('idle');
  /** 群控是否允许下发；多台大屏同时打开时由页面暂停 */
  const forwardEnabled = ref(true);
  /** 本次连接实际指定的主控；后端响应缺少 deviceId 时以此为准 */
  const primaryDeviceId = ref('');
  const mainDeviceId = computed(
    () => primaryDeviceId.value || bundle.value?.main.deviceId,
  );
  const mainTicket = computed(() => bundle.value?.main.ticket);

  const clients = new Map<string, GroupClientEntry>();
  let connectGeneration = 0;
  let participantsGeneration = 0;
  let previewGeneration = 0;
  let previewTimer: ReturnType<typeof setTimeout> | undefined;
  let lastPreviewGrant = 0;

  function isParticipant(deviceId?: string) {
    return (
      !!deviceId &&
      (deviceId === mainDeviceId.value ||
        participantIds.value.includes(deviceId))
    );
  }

  function roleOf(deviceId?: string): GroupRole {
    if (!deviceId) return 'none';
    if (mainDeviceId.value === deviceId) return 'primary';
    return memberIds.value.includes(deviceId) ? 'follower' : 'none';
  }

  function previewOf(deviceId?: string) {
    return deviceId ? previews.value[deviceId] : undefined;
  }

  function stateOf(deviceId?: string): FollowerState {
    if (!deviceId) return 'pending';
    const state = states.value[deviceId];
    if (state) return state;
    // 未参与同步的成员只有截图预览、没有控制通道，视为可用
    return isParticipant(deviceId) ? 'pending' : 'ready';
  }

  function stopClient(client: ControlGroupClient) {
    try {
      client.stop();
      client.removeAllListeners();
    } catch (error_) {
      console.warn('[GroupSession] 从控客户端停止失败：', error_);
    }
  }

  function stopClients() {
    for (const entry of clients.values()) stopClient(entry.client);
    clients.clear();
  }

  function stopPreviewTimer() {
    if (previewTimer) {
      clearTimeout(previewTimer);
      previewTimer = undefined;
    }
  }

  function setStates(list: GroupFollowerTicket[], state: FollowerState) {
    const keys = list
      .map((item) => item.deviceId)
      .filter((id): id is string => !!id);
    if (keys.length === 0) return;
    const next = { ...states.value };
    for (const key of keys) next[key] = state;
    states.value = next;
  }

  /**
   * 增量对齐从控客户端：一个房间一个客户端。
   *
   * 票据是一次性的，登录后即被消费：若把多个房间塞进同一个客户端，
   * 追加从控时就只能停掉旧客户端、带着「已用过的令牌」重建，整条从控连接会登录失败，
   * 表现为群控整体失效。按房间拆开后，令牌未变的房间继续用原连接，
   * 只有新增/换票的房间才建新客户端，互相不影响。
   */
  function reconcileClients(followers: GroupFollowerTicket[]) {
    const rooms = new Map<string, GroupFollowerTicket>();
    for (const follower of followers) {
      if (!rooms.has(follower.roomId)) rooms.set(follower.roomId, follower);
    }

    // 关闭已移除或换票的房间；受影响成员回到 pending，等待新客户端 ready
    for (const [roomId, entry] of clients) {
      const ticket = rooms.get(roomId);
      if (ticket && ticket.token === entry.token) continue;
      stopClient(entry.client);
      clients.delete(roomId);
      if (ticket) setStates([ticket], 'pending');
    }

    for (const [roomId, ticket] of rooms) {
      if (clients.has(roomId)) continue;
      try {
        const client = new ControlGroupClient({
          signalServerUrl: ticket.signalServerUrl,
          roomTokens: { [roomId]: ticket.token },
        });
        client.on('ready', () => setStates([ticket], 'ready'));
        client.on('failure', () => setStates([ticket], 'failure'));
        clients.set(roomId, { client, token: ticket.token });
        client.start();
      } catch (error_) {
        setStates([ticket], 'failure');
        console.warn('[GroupSession] 从控客户端创建失败：', error_);
      }
    }
  }

  /** 批量申请截图预览凭证，返回 deviceId / phoneCode 两个索引 */
  async function fetchPreviewUrls(deviceIds: string[]) {
    const response = await postDeviceCloudScreenshotTokenApi(
      deviceIds,
      PREVIEW_DURATION_MS,
    );
    const byDevice = new Map<string, string>();
    const byPhone = new Map<string, string>();
    for (const item of extractCloudPreviews(response)) {
      if (item.deviceId) byDevice.set(item.deviceId, item.previewUrl);
      if (item.phoneCode) byPhone.set(item.phoneCode, item.previewUrl);
    }
    return { byDevice, byPhone };
  }

  async function grantPreviews(force = false) {
    const current = bundle.value;
    const primary = mainDeviceId.value;
    if (!current || !primary) return;
    // 预览覆盖全部成员（主控本身有实时画面，无需截图）
    const deviceIds = memberIds.value.filter((id) => id !== primary);
    if (deviceIds.length === 0) return;
    if (!force && Date.now() - lastPreviewGrant < PREVIEW_RENEW_THROTTLE_MS) {
      return;
    }

    const mine = ++previewGeneration;
    lastPreviewGrant = Date.now();
    try {
      const { byDevice, byPhone } = await fetchPreviewUrls(deviceIds);
      if (mine !== previewGeneration) return;

      const phoneById = new Map<string, string>();
      for (const follower of current.followers) {
        if (follower.deviceId) {
          phoneById.set(follower.deviceId, follower.phoneCode);
        }
      }

      const next: Record<string, string> = {};
      for (const deviceId of deviceIds) {
        const url =
          byDevice.get(deviceId) ||
          byPhone.get(phoneById.get(deviceId) ?? '') ||
          // 本次响应缺少该设备时沿用上一轮预览，避免卡片闪白
          previews.value[deviceId];
        if (url) next[deviceId] = url;
      }
      previews.value = next;

      stopPreviewTimer();
      previewTimer = setTimeout(() => {
        void grantPreviews(true);
      }, PREVIEW_RENEW_INTERVAL_MS);
    } catch (error_) {
      if (mine !== previewGeneration) return;
      console.warn('[GroupSession] 截图凭证获取失败，稍后重试：', error_);
      stopPreviewTimer();
      previewTimer = setTimeout(() => {
        void grantPreviews(true);
      }, PREVIEW_RETRY_MS);
    }
  }

  /**
   * 只给新增成员补截图预览，合并进现有预览表。
   *
   * 追加设备时不能走全量 grantPreviews，否则其他成员的预览地址会被替换并重新加载。
   */
  async function grantPreviewsFor(deviceIds: string[]) {
    const primary = mainDeviceId.value;
    const ids = [...new Set(deviceIds.filter((id) => !!id && id !== primary))];
    if (ids.length === 0) return;
    const mine = previewGeneration;
    try {
      const { byDevice } = await fetchPreviewUrls(ids);
      if (mine !== previewGeneration) return;
      const next = { ...previews.value };
      for (const id of ids) {
        const url = byDevice.get(id);
        if (url) next[id] = url;
      }
      previews.value = next;
    } catch (error_) {
      if (mine !== previewGeneration) return;
      console.warn('[GroupSession] 新增成员截图凭证获取失败：', error_);
    }
  }

  /**
   * 只为「从控参与者」取票。
   *
   * 整组票据接口以第一台为主控返回，这里把返回的 main 也当作一张普通从控票据，
   * 因此请求 [a, b] 时可以拿到 a、b 两台的房间凭证。
   */
  async function fetchFollowerTickets(
    followerIds: string[],
  ): Promise<GroupFollowerTicket[]> {
    if (followerIds.length === 0) return [];
    const response = await postDeviceCloudConnectionTicketApi(
      followerIds,
      TICKET_DURATION_MS,
    );
    const parsed = normalizeGroupBundle(response);
    const mainTicket = parsed.main.ticket;
    const list: GroupFollowerTicket[] = [
      {
        deviceId: parsed.main.deviceId ?? followerIds[0],
        expiresAt: mainTicket.expiresAt,
        phoneCode: parsed.main.phoneCode,
        roomId: mainTicket.roomId,
        signalServerUrl: mainTicket.signalServerUrl,
        token: mainTicket.token,
      },
      ...parsed.followers,
    ];
    // 同一设备只保留一份，避免 main 与 followerGroups 重复
    const seen = new Set<string>();
    return list.filter((item) => {
      const key = item.deviceId || item.roomId;
      if (seen.has(key)) return false;
      seen.add(key);
      return true;
    });
  }

  /**
   * 连接群控：deviceIds 为全部成员，第一个为主控。
   * 旧会话会先释放，失败时保持空状态，由调用方回退单控。
   *
   * 只为主控和从控参与者取票；未参与的成员仍会被接管并展示截图预览。
   *
   * @param deviceIds 群控成员列表，第一个为主控
   * @param preferredPrimaryId 期望的主控设备
   * @param options 连接选项，切换主控时传 keepPreviews 避免预览闪白
   */
  async function connect(
    deviceIds: string[],
    preferredPrimaryId?: string,
    options: GroupConnectOptions = {},
  ): Promise<boolean> {
    const members = [...new Set(deviceIds.filter(Boolean))];
    // 旧预览在新票据返回前仍然有效，切换主控时先留存，待新预览缺失时兜底
    const carriedPreviews = options.keepPreviews ? { ...previews.value } : {};
    disconnect(options.keepPreviews);
    // 等待旧主控 Vmaos 卸载完成，避免旧会话仍占用设备时申请新票据
    await nextTick();
    const mine = ++connectGeneration;

    const fallbackPrimary = members[0];
    if (members.length < 2 || !fallbackPrimary) return false;
    const primaryId =
      preferredPrimaryId && members.includes(preferredPrimaryId)
        ? preferredPrimaryId
        : fallbackPrimary;
    const participants = [
      ...new Set([primaryId, ...(options.participantIds ?? members)]),
    ].filter((id) => members.includes(id));
    const followerIds = participants.filter((id) => id !== primaryId);
    // 只给主控与从控参与者取票；仅有主控时退化为单台票据
    const ordered = [primaryId, ...followerIds];

    connecting.value = true;
    error.value = '';
    try {
      const response = await postDeviceCloudConnectionTicketApi(
        ordered,
        TICKET_DURATION_MS,
      );
      if (mine !== connectGeneration) return false;

      const next = normalizeGroupBundle(response);
      bundle.value = next;
      if (next.main.deviceId && next.main.deviceId !== primaryId) {
        console.warn('[GroupSession] 后端返回的主控与请求顺序不一致：', {
          mainDeviceId: next.main.deviceId,
          requestedPrimary: primaryId,
        });
      }
      primaryDeviceId.value =
        next.main.deviceId && ordered.includes(next.main.deviceId)
          ? next.main.deviceId
          : (ordered[0] ?? '');

      // 票据成功后才登记成员，失败时保持空状态交还单控
      memberIds.value = members;
      participantIds.value = participants;

      const pendingStates: Record<string, FollowerState> = {};
      for (const item of next.followers) {
        if (item.deviceId) pendingStates[item.deviceId] = 'pending';
      }
      states.value = pendingStates;
      previews.value = options.keepPreviews ? { ...carriedPreviews } : {};

      reconcileClients(next.followers);
      void grantPreviews(true);
      return true;
    } catch (error_) {
      if (mine !== connectGeneration) return false;
      error.value = toMessage(error_);
      console.warn('[GroupSession] 群控票据获取失败：', error_);
      return false;
    } finally {
      if (mine === connectGeneration) connecting.value = false;
    }
  }

  /**
   * 增量更新群控成员与参与同步：主控连接、未变化设备的从控通道与预览保持不动。
   *
   * 追加 / 删除设备时只处理差异部分：新增的从控才补票，移除的直接摘掉，
   * 其余设备既不断线也不重新加载预览。主控不变时绝不整组重连。
   *
   * @param nextMemberIds 最新的群控成员（必须包含当前主控且至少 2 台）
   * @param nextParticipantIds 最新的参与者（内部会自动补上主控）
   * @returns 是否更新成功；无变化时直接返回 true
   */
  async function updateGroup(
    nextMemberIds: string[],
    nextParticipantIds: string[],
  ): Promise<boolean> {
    const current = bundle.value;
    const primaryId = mainDeviceId.value;
    if (!current || !primaryId) return false;

    const members = [...new Set(nextMemberIds.filter(Boolean))];
    if (members.length < 2 || !members.includes(primaryId)) return false;
    const memberSet = new Set(members);
    const participants = [
      ...new Set([primaryId, ...nextParticipantIds]),
    ].filter((id) => memberSet.has(id));
    const followerIds = participants.filter((id) => id !== primaryId);
    const currentFollowerIds = current.followers
      .map((item) => item.deviceId)
      .filter((id): id is string => !!id);

    const membershipChanged = !sameIds(members, memberIds.value);
    const participationChanged = !sameIds(followerIds, currentFollowerIds);
    if (!membershipChanged && !participationChanged) {
      participantIds.value = participants;
      return true;
    }

    const addedFollowerIds = followerIds.filter(
      (id) => !currentFollowerIds.includes(id),
    );
    const addedMemberIds = members.filter(
      (id) => !memberIds.value.includes(id),
    );

    const mine = ++participantsGeneration;
    const session = connectGeneration;
    connecting.value = true;
    try {
      // 只为新增的从控补票；已在会话中的设备继续复用原有房间凭证
      const newTickets =
        addedFollowerIds.length > 0
          ? await fetchFollowerTickets(addedFollowerIds)
          : [];
      if (mine !== participantsGeneration || session !== connectGeneration) {
        return false;
      }
      if (bundle.value !== current) return false;

      const followerSet = new Set(followerIds);
      const nextFollowers = [
        ...current.followers.filter(
          (item) => !item.deviceId || followerSet.has(item.deviceId),
        ),
        ...newTickets,
      ];

      memberIds.value = members;
      participantIds.value = participants;

      // 预览只保留仍在列表内的成员；新增成员单独补凭证，不刷新其他人的预览
      const nextPreviews: Record<string, string> = {};
      for (const [id, url] of Object.entries(previews.value)) {
        if (memberSet.has(id) && id !== primaryId) nextPreviews[id] = url;
      }
      previews.value = nextPreviews;

      // 状态只保留仍在参与同步的从控，并为新增从控置 pending
      const nextStates: Record<string, FollowerState> = {};
      for (const [id, state] of Object.entries(states.value)) {
        if (followerSet.has(id)) nextStates[id] = state;
      }
      for (const id of addedFollowerIds) {
        if (!nextStates[id]) nextStates[id] = 'pending';
      }
      states.value = nextStates;

      const next: GroupBundle = { ...current, followers: nextFollowers };
      bundle.value = next;
      reconcileClients(next.followers);
      if (addedMemberIds.length > 0) void grantPreviewsFor(addedMemberIds);
      return true;
    } catch (error_) {
      if (mine !== participantsGeneration) return false;
      error.value = toMessage(error_);
      console.warn('[GroupSession] 增量更新群控失败：', error_);
      return false;
    } finally {
      if (mine === participantsGeneration) connecting.value = false;
    }
  }

  /**
   * 切换主控：把指定成员提为主控，原主控降为从控。
   *
   * 旧票据只能使用一次，因此这里必须整组重新取票；切换期间保留旧预览避免闪白。
   * 切换失败时按原主控再取一次票恢复（旧票据已消费，不能复用旧会话）。
   *
   * @returns 是否真的切换成功；失败但已恢复原主控时同样返回 false
   */
  async function switchPrimary(deviceId: string): Promise<boolean> {
    if (roleOf(deviceId) !== 'follower') return false;
    const currentMain = mainDeviceId.value;
    const members = [...memberIds.value];
    if (members.length < 2) return false;
    // 记录切换前的参与者：恢复原主控时要原样还原，不能把目标设备移出参与同步
    const previousParticipants = [...participantIds.value];
    // 新主控默认参与同步，其余参与者保持不变
    const participants = [...new Set([deviceId, ...previousParticipants])];
    const switched = await connect(members, deviceId, {
      keepPreviews: true,
      participantIds: participants,
    });
    if (switched) return true;
    if (!currentMain) return false;

    console.warn('[GroupSession] 主控切换失败，正在恢复原主控：', currentMain);
    await connect(members, currentMain, {
      keepPreviews: true,
      participantIds: previousParticipants,
    });
    return false;
  }

  /** 主控卡片上报连接状态，用于 waitUntilReady 判定主控画面是否就绪 */
  function reportMainState(state: VmaosConnectionState) {
    mainState.value = state;
  }

  /**
   * 等待本轮群控真正可用：主控画面就绪 + 参与同步的从控通道全部有结果。
   *
   * bundle.followers 只包含从控参与者，因此就绪分母即参与者数量。
   * 从控的 'failure' 也算「有结果」，否则单台从控异常会让切换入口一直不可点。
   *
   * @param options 超时、轮询间隔与是否等待从控
   * @returns 是否在超时前就绪；会话被新的 connect 取代时立即返回 false
   */
  async function waitUntilReady(
    options: WaitUntilReadyOptions = {},
  ): Promise<boolean> {
    const timeoutMs = options.timeoutMs ?? WAIT_READY_TIMEOUT_MS;
    const pollMs = options.pollMs ?? WAIT_READY_POLL_MS;
    const needFollowers = options.followers ?? true;
    const mine = connectGeneration;
    const deadline = Date.now() + timeoutMs;

    for (;;) {
      if (mine !== connectGeneration) return false;
      if (mainState.value === 'error') return false;
      const followers = bundle.value?.followers ?? [];
      const followersSettled =
        !needFollowers ||
        followers.every(
          (item) =>
            !item.deviceId ||
            (states.value[item.deviceId] ?? 'pending') !== 'pending',
        );
      if (mainState.value === 'ready' && followersSettled) return true;
      if (Date.now() >= deadline) return false;
      await new Promise((resolve) => setTimeout(resolve, pollMs));
    }
  }

  function forwardToFollowers(type: ChannelDataType, data: unknown) {
    if (!forwardEnabled.value || clients.size === 0) return;
    for (const { client } of clients.values()) {
      try {
        client.sendData(type, data);
      } catch (error_) {
        console.warn('[GroupSession] 从控下发失败：', error_);
      }
    }
  }

  /**
   * 暂停 / 恢复群控下发。
   *
   * 多台大屏同时打开时按业务要求暂停群控：保留主控画面与从控预览，仅停止输入同步，
   * 关闭多余大屏后调用即可立刻恢复，无需重新取票。
   */
  function setForwardEnabled(enabled: boolean) {
    forwardEnabled.value = enabled;
  }

  function renewPreviews() {
    void grantPreviews(false);
  }

  /**
   * 释放群控会话。
   *
   * @param keepPreviews 是否保留截图预览；切换主控时保留，避免从控卡片在新票据到达前闪白
   */
  function disconnect(keepPreviews = false) {
    connectGeneration += 1;
    participantsGeneration += 1;
    previewGeneration += 1;
    stopClients();
    stopPreviewTimer();
    bundle.value = null;
    memberIds.value = [];
    participantIds.value = [];
    primaryDeviceId.value = '';
    connecting.value = false;
    error.value = '';
    mainState.value = 'idle';
    if (!keepPreviews) previews.value = {};
    states.value = {};
  }

  onScopeDispose(() => disconnect());

  return {
    bundle,
    connecting,
    connect,
    disconnect,
    error,
    forwardEnabled,
    forwardToFollowers,
    grantPreviews,
    mainDeviceId,
    mainState,
    mainTicket,
    memberIds,
    participantIds,
    previewOf,
    renewPreviews,
    reportMainState,
    roleOf,
    setForwardEnabled,
    stateOf,
    switchPrimary,
    updateGroup,
    waitUntilReady,
  };
}
