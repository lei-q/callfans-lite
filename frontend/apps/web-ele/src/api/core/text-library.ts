import { socialClient } from '#/api/request';

/** 文本库分页 */
export function postWcmTextLibraryPageApi(data: Record<string, any>) {
  return socialClient.post('/text-library/page', data);
}

/** 更新文本库 */
export function postWcmTextLibraryUpdateApi(data: Record<string, any>) {
  return socialClient.post('/text-library/update', data);
}

/** 文本库批量关联 */
export function postWcmTextLibraryBatchApi(data: Record<string, any>) {
  return socialClient.post('/text-library/batch', data);
}

/** 批量更新 */
export function postWcmTextLibraryBatchUpdateApi(data: Record<string, any>) {
  return socialClient.post('/text-library/batch/update', data);
}

/** 删除文本库 */
export function deleteWcmTextLibraryApi(data: Record<string, any>) {
  return socialClient.request('/text-library/del', { data, method: 'DELETE' });
}

/** 启用或禁用文本库（支持批量） */
export function putWcmTextLibraryModifyApi(data: Record<string, any>) {
  return socialClient.request('/text-library/modify', { data, method: 'PUT' });
}

/** 立即执行 */
export function putWcmTextLibraryStartApi(data: Record<string, any>) {
  return socialClient.request('/text-library/start', { data, method: 'PUT' });
}

/** 取消执行 */
export function putWcmTextLibraryCancelApi(data: Record<string, any>) {
  return socialClient.request('/text-library/cancel', { data, method: 'PUT' });
}

/** 文本库详情 */
export function getWcmTextLibraryDetailApi(id: number | string) {
  return socialClient.get(`/text-library/detail/${id}`);
}

/** 文本库字段（流程变量） */
export function getWcmTextLibraryFieldsApi(params?: Record<string, any>) {
  return socialClient.get('/text-library/field', { params });
}

/** 按 ID 查询文本库列表 */
export function getWcmTextLibraryListByIdApi(id: number | string) {
  return socialClient.get(`/text-library/list/${id}`);
}

/** 文本库列表 */
export function getWcmTextLibraryListApi(params: Record<string, any> = {}) {
  return socialClient.get('/text-library/list', { params });
}
