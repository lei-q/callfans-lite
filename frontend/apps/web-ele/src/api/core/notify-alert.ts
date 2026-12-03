/**
 * REQ-002 v1.3：设备通知提醒帧类型（纯 WebSocket，无 HTTP）
 * 端点：wss://<host>/ws/notify-alert/{lang}
 */

/** 单应用未读行（snapshot.devices[].apps[]） */
export interface NotifyAlertApp {
  appPackage: string;
  appName?: string;
  appCategory?: string;
  unreadCount: number;
  totalCount?: number;
  lastEventAt?: number;
  lastSummary?: string | null;
  revision: number;
}

/** snapshot.devices[] 单项 */
export interface NotifyAlertDevice {
  /** 平台设备 ID 字符串（mobile_device.id）；未绑定时为 null */
  deviceId?: string | null;
  /** 采集端 32 hex；已绑定时为 null */
  ingestDeviceId?: string | null;
  bound?: boolean;
  deviceIp?: string;
  deviceName?: string;
  totalUnread: number;
  apps: NotifyAlertApp[];
}

export type NotifyAlertAckScope = 'APP' | 'DEVICE' | 'ALL';

export interface NotifyAlertAffected {
  deviceId?: string | null;
  ingestDeviceId?: string | null;
  bound?: boolean;
  appPackage: string;
  unreadCount: number;
  revision: number;
}

/** C→S */
export interface NotifyAlertAckFrame {
  type: 'alert_ack';
  scope: NotifyAlertAckScope;
  deviceId?: string | null;
  ingestDeviceId?: string | null;
  appPackage?: string;
  projectId?: number | string | null;
}

/** S→C snapshot */
export interface NotifyAlertSnapshotFrame {
  type: 'snapshot';
  generatedAt?: number;
  totalUnread: number;
  devices: NotifyAlertDevice[];
  /** 按 appId 订阅后回包可能带回，用于区分 auth 全量帧 */
  appId?: string;
  appPackage?: string;
}

/** S→C alert（角标增量；若带 eventId 则同时作为明细插队） */
export interface NotifyAlertWsAlertFrame {
  type: 'alert';
  deviceId?: string | null;
  ingestDeviceId?: string | null;
  bound?: boolean;
  deviceIp?: string;
  appPackage: string;
  appName?: string;
  appCategory?: string;
  delta?: number;
  unreadCount: number;
  totalCount?: number;
  lastEventAt?: number;
  lastSummary?: string | null;
  revision: number;
  /** 新消息明细字段（有则插到 messages 列表最前） */
  eventId?: string;
  title?: string;
  text?: string;
  summary?: string;
  eventTs?: number;
}

/** S→C acked */
export interface NotifyAlertWsAckedFrame {
  type: 'acked';
  scope?: NotifyAlertAckScope;
  deviceId?: string | null;
  ingestDeviceId?: string | null;
  bound?: boolean;
  appPackage?: string;
  unreadCount: number;
  revision: number;
  operator?: string;
}

/** S→C ack_result */
export interface NotifyAlertAckResultFrame {
  type: 'ack_result';
  scope?: NotifyAlertAckScope;
  cleared: number;
  affected: NotifyAlertAffected[];
}

export interface NotifyAlertErrorFrame {
  type: 'error';
  reason?: string;
}

/** 未读明细单条（messages.messages[]） */
export interface NotifyAlertMessageItem {
  eventId: string;
  deviceId?: string | null;
  ingestDeviceId?: string | null;
  bound?: boolean;
  deviceIp?: string;
  appPackage: string;
  appName?: string;
  title?: string;
  text?: string;
  summary?: string;
  eventTs?: number;
}

/** S→C / C→S messages */
export interface NotifyAlertMessagesFrame {
  type: 'messages';
  appId?: string;
  appPackage?: string;
  total?: number;
  limit?: number;
  messages: NotifyAlertMessageItem[];
}

/** C→S message_ack */
export interface NotifyAlertMessageAckFrame {
  type: 'message_ack';
  eventIds?: string[];
  scope?: 'SUB';
}

/** S→C message_ack_result */
export interface NotifyAlertMessageAckResultFrame {
  type: 'message_ack_result';
  cleared?: number;
  eventIds?: string[];
  success?: boolean;
}
