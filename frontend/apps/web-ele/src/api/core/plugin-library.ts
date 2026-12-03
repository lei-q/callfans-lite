import { socialClient } from '#/api/request';

export function getWcmAiPluginPopularApi(params?: Record<string, any>) {
  return socialClient.get('/ai-plugin/popular', { params });
}

export function getWcmAiPluginListApi(params?: Record<string, any>) {
  return socialClient.get('/ai-plugin/list', { params });
}

export function saveWcmAiPluginApi(data: Record<string, any>) {
  return socialClient.post('/ai-plugin/save', data);
}

export function updateWcmAiPluginApi(data: Record<string, any>) {
  return socialClient.request('/ai-plugin/update', {
    data,
    method: 'PUT',
  });
}

export function deleteWcmAiPluginApi(data: { id: number | string }) {
  return socialClient.request('/ai-plugin/delete', {
    data,
    method: 'DELETE',
  });
}

export function getWcmAiPluginListOffshelveApi() {
  return socialClient.get('/ai-plugin/list/offshelve');
}

export function shelveWcmAiPluginApi(data: { ids: Array<number | string> }) {
  return socialClient.request('/ai-plugin/shelve', {
    data,
    method: 'PUT',
  });
}

export function scoringWcmAiPluginApi(data: { id: number | string }) {
  return socialClient.request('/ai-plugin/scoring', {
    data,
    method: 'PUT',
  });
}

export function updateWcmAiPluginGroupApi(data: {
  groupId: number | string;
  groupName: string;
}) {
  return socialClient.request('/ai-plugin-group/update', {
    data,
    method: 'PUT',
  });
}

export function listWcmAiPluginGroupApi(data: { groupName: string }) {
  return socialClient.post('/ai-plugin-group/list', data);
}

export function removeWcmAiPluginGroupApi(data: { groupId: number | string }) {
  return socialClient.request('/ai-plugin-group/remove', {
    data,
    method: 'DELETE',
  });
}
