import { socialClient } from '#/api/request';

export function postWcmTemplatePageApi(data: Record<string, any>) {
  return socialClient.post('/template/page', data);
}

export function getWcmTemplateDetailApi(id: number | string) {
  return socialClient.get(`/template/${id}`);
}

export function postWcmTemplateAddApi(data: Record<string, any>) {
  return socialClient.post('/template/add', data);
}

export function putWcmTemplateUpdateApi(data: Record<string, any>) {
  return socialClient.request('/template/update', { data, method: 'PUT' });
}

export function deleteWcmTemplateApi(data: Record<string, any>) {
  return socialClient.request('/template/del', { data, method: 'DELETE' });
}

export function postWcmTemplateEnableApi(data: Record<string, any>) {
  return socialClient.post('/template/enable', data);
}

export function postWcmTemplateDisableApi(data: Record<string, any>) {
  return socialClient.post('/template/disable', data);
}

export function postWcmTemplateExecuteApi(data: { templateId: number | string }) {
  return socialClient.post('/template/execute', data);
}

export function postWcmTemplateExecutionRecordPageApi(data: Record<string, any>) {
  return socialClient.post('/template/executionRecord/page', data);
}

export function deleteWcmTemplateExecutionRecordApi(id: number | string) {
  return socialClient.request(`/template/executionRecord/del/${id}`, {
    method: 'DELETE',
  });
}

export function getWcmTemplateExecutionNowApi(tempId: number | string) {
  return socialClient.get(`/template/executionRecord/now/${tempId}`);
}

export function getWcmTemplateExecutionRecordDetailApi(recordId: number | string) {
  return socialClient.get(`/template/executionRecord/detail/${recordId}`);
}

export function postWcmTemplateExecuteFlowApi(templateId: number | string) {
  return postWcmTemplateExecuteApi({ templateId });
}

export function putWcmTemplateCancelApi(tempId: number | string) {
  return socialClient.request(`/template/cancel/${tempId}`, { method: 'PUT' });
}

/**
 * 系统组件列表（后端仅支持 POST，与旧项目 flow.js getComponentList 一致）
 * 旧 store 里 template.js 的 GET 会返回 400310 Method not supported
 */
export function postWcmSystemComponentListApi(data: Record<string, any> = {}) {
  return socialClient.post('/system-component/list', data);
}

/** 与 postWcmSystemComponentListApi 相同，供 store 等无参调用 */
export function getWcmSystemComponentListApi(data: Record<string, any> = {}) {
  return postWcmSystemComponentListApi(data);
}

/** 旧项目 flow.js 命名别名 */
export const getComponentList = postWcmSystemComponentListApi;

export function getWcmSystemComponentDetailApi(id: number | string) {
  return socialClient.get(`/system-component/detail/${id}`);
}

export function deleteWcmSystemComponentApi(componentId: number | string) {
  return socialClient.request('/system-component/del', {
    data: { componentId },
    method: 'DELETE',
  });
}

export function postWcmSystemComponentUpdateApi(data: Record<string, any>) {
  return socialClient.post('/system-component/update', data);
}

export function postCommonOssUploadApi(data: FormData) {
  return socialClient.post('/oss/upload', data);
}

export const getExecutionRecords = postWcmTemplateExecutionRecordPageApi;
export const deleteExecutionRecord = deleteWcmTemplateExecutionRecordApi;
export const getExecutionRecordDetail = getWcmTemplateExecutionRecordDetailApi;
export const updateComponent = postWcmSystemComponentUpdateApi;
