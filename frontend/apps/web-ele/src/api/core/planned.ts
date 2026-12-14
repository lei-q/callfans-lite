import { socialClient } from '#/api/request';

export interface PlannedPageParams {
  accountId?: number | string;
  current?: number;
  id?: number | string;
  planName?: string;
  planScope?: string;
  planState?: string;
  searchValue?: string;
  size?: number;
}

export interface PlannedUpdateParams extends Record<string, any> {
  delScheduleIds?: Array<number | string>;
  planId?: number | string;
  planState?: string;
  taskSchedules?: Record<string, any>[];
}

export interface PlannedDeleteParams {
  planIds: Array<number | string>;
}

export interface PlannedJoinPageParams {
  current?: number;
  planId: number | string;
  searchValue?: string;
  size?: number;
}

export interface PlannedAccountPageParams {
  current?: number;
  planId: number | string;
  searchValue?: string;
  size?: number;
}

export async function getSystemPlanPageApi(params: PlannedPageParams) {
  return socialClient.request('/system-plan/page', {
    method: 'GET',
    params,
  });
}

export async function getSystemPlanDetailApi(params: { planId: number | string }) {
  return socialClient.request('/system-plan/detail', {
    method: 'GET',
    params,
  });
}

export async function updateSystemPlanApi(data: PlannedUpdateParams) {
  return socialClient.post('/system-plan/update', data);
}

export async function deleteSystemPlanApi(data: PlannedDeleteParams) {
  return socialClient.request('/system-plan/del', {
    data,
    method: 'DELETE',
  });
}

export async function copySystemPlanApi(planId: number | string) {
  return socialClient.request(`/system-plan/copy/${planId}`, {
    method: 'PUT',
  });
}

export async function publishSystemPlanApi(data: Record<string, any>) {
  return socialClient.request('/system-plan/publish', {
    data,
    method: 'PUT',
  });
}

export async function getSystemPlanAccountPageApi(params: PlannedAccountPageParams) {
  return socialClient.request('/system-plan/account/page', {
    method: 'GET',
    params,
  });
}

export async function getSystemPlanJoinPageApi(params: PlannedJoinPageParams) {
  return socialClient.request('/system-plan/join/page', {
    method: 'GET',
    params,
  });
}

export async function accountBatchJoinApi(data: {
  accountIds: Array<number | string>;
  planId: number | string;
}) {
  return socialClient.post('/account/batch/join', data);
}

export async function accountQuitPlanApi(data: { rltIds: Array<number | string> }) {
  return socialClient.request('/account/quit', {
    data,
    method: 'DELETE',
  });
}

