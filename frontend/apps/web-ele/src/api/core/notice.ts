import { mccAppClient } from '#/api/request';

export type NoticeSection = 'AUTO' | 'PENDING' | 'WATCH';

export interface NoticeItem {
  id: string;
  noticeType: string;
  stage?: number;
  level: 'AMBER' | 'NEUTRAL' | 'RED';
  status: string;
  title: string;
  impactText?: string;
  actionText?: string;
  bizType?: string;
  bizIds?: string[];
  bizLink?: string;
  filterPayload?: Record<string, unknown>;
  reasonCode?: string;
  occurrenceCount: number;
  firstAt?: string;
  lastAt?: string;
  readFlag?: number;
  section: NoticeSection;
}

export interface NoticePage {
  current: number;
  records: NoticeItem[];
  size: number;
  total: number;
}

export interface NoticePageParams {
  current?: number;
  section?: NoticeSection | '';
  size?: number;
  status?: string;
}

export async function getNoticePage(params: NoticePageParams) {
  const response = await mccAppClient.get<{ data?: NoticePage } | NoticePage>(
    '/notice/page',
    { params },
  );
  return (response as { data?: NoticePage }).data ?? (response as NoticePage);
}

export async function getNoticeStats() {
  const response = await mccAppClient.get<{ data?: any }>('/notice/count');
  const data = (response as { data?: any }).data ?? response;
  return {
    all: Number(data?.all || 0),
    display: String(data?.display || ''),
    read: Number(data?.read || 0),
    total: Number(data?.total || 0),
    unread: Number(data?.unread || 0),
  };
}

export async function getNoticeCount() {
  return (await getNoticeStats()).total;
}

export async function getNoticeDetail(noticeId: string) {
  const response = await mccAppClient.get<{ data?: NoticeItem } | NoticeItem>(
    `/notice/detail/${noticeId}`,
  );
  return (response as { data?: NoticeItem }).data ?? (response as NoticeItem);
}

export function readNotice(noticeId: string) {
  return mccAppClient.put(`/notice/read/${noticeId}`);
}

export function readAllNotices() {
  return mccAppClient.put('/notice/read-all');
}

export function ignoreNotice(noticeId: string) {
  return mccAppClient.put(`/notice/ignore/${noticeId}`);
}