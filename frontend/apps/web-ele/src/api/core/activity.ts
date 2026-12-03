import { socialClient } from '#/api/request';

export function activityColumnConfigApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/custom-points', data);
}

export function activitySavePointsApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/save-points', data);
}

export function addAppApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/add-app', data);
}

export function getCurrentAppApi() {
  return socialClient.get('/datacenter/last-app');
}

export function activityAccountListApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/account-page', data);
}

export function activityOtherListApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/other-page', data);
}

export function activityHotPostListApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/hot-post-page', data);
}

export function activityCoolPageListApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/cool-page', data);
}

export function activityAccountTotalApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/account-total', data);
}

export function activityOverviewApi(data: Record<string, unknown>) {
  return socialClient.post('/measure/overview', data);
}

export function activityTotalInfoApi(params: Record<string, unknown>) {
  return socialClient.get('/measure/info', { params });
}

export function accountExportApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/account-export', data, {
    responseType: 'blob',
  });
}

export function hotPostExportApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/hot-post-export', data, {
    responseType: 'blob',
  });
}

export function otherExportApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/other-export', data, {
    responseType: 'blob',
  });
}

export function coolExportApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/cool-export', data, {
    responseType: 'blob',
  });
}

export function analysisExportApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/analysis-export', data, {
    responseType: 'blob',
  });
}

export function dataCenterLockApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/lock', data);
}

export function dataCenterUnlockApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/unlock', data);
}

export function addRemarkApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/add-remark', data);
}

export function getAccountGroupInfoApi(accountId: string | number) {
  return socialClient.get(`/account/group/${accountId}`);
}

export function dataCenterDeleteApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/delete', data);
}

export function activityCommunityListApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/analysis-page', data);
}

export function getAnalysisMessageApi(analysisId: string | number) {
  return socialClient.get(`/datacenter/analysis-msg/${analysisId}`);
}

export function communityAnalysisApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/analysis', data);
}

export function communityAnalysisListApi(data: Record<string, unknown>) {
  return socialClient.post('/datacenter/analysis-list', data);
}

export function getAnalysisProcessOrReportApi(processId: string | number, report: number) {
  return socialClient.get(`/datacenter/analysis-process/${processId}/${report}`);
}

export function analysisReportDownloadApi(processId: string | number, report: string | number) {
  return socialClient.get(`/datacenter/analysis-download/${processId}/${report}`);
}

export function getAnalysisSettingListApi() {
  return socialClient.get('/analysis/setting/list');
}

export function updateAnalysisAgentApi(data: Record<string, unknown>) {
  return socialClient.post('/analysis/update', data);
}

export async function getApplicationManagementUserMenuApi(params?: Record<string, any>) {
  return socialClient.get('/application/management/user/menu', { params });
}
