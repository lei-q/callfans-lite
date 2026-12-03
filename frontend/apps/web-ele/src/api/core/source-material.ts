import { socialClient } from '#/api/request';

/** 素材分类汇总 */
export function getMaterialTotalApi(params?: Record<string, any>) {
  return socialClient.get('/material/total', { params });
}

/** 素材分页列表 */
export function postMaterialListApi(data: Record<string, any>) {
  return socialClient.post('/material/list', data);
}

/** 更新素材 */
export function postMaterialUpdateApi(data: Record<string, any>) {
  return socialClient.post('/material/update', data);
}

/** 素材列表汇总信息 */
export function postMaterialTotalNumApi(data: Record<string, any>) {
  return socialClient.post('/material/totalNum', data);
}

/** 文件夹树 */
export function getMaterialFolderTreeApi(params?: Record<string, any>) {
  return socialClient.get('/material/folder/tree', { params });
}

export function postMaterialFolderTreeAddApi(data: Record<string, any>) {
  return socialClient.post('/material/folder', data);
}

export function putMaterialFolderTreeUpdateApi(data: Record<string, any>) {
  return socialClient.request('/material/folder', { data, method: 'PUT' });
}

export function deleteMaterialFolderTreeApi(data: Record<string, any>) {
  return socialClient.request('/material/folder', { data, method: 'DELETE' });
}

export function postMaterialFolderTreeDetailApi(data: Record<string, any>) {
  return socialClient.post('/material/folder/tree', data);
}

export function postMaterialFolderAddApi(data: Record<string, any>) {
  return socialClient.post('/material/folder/add', data);
}

export function postMaterialFolderUpdateApi(data: Record<string, any>) {
  return socialClient.post('/material/folder/update', data);
}

export function putMaterialScoreApi(data: Record<string, any>) {
  return socialClient.request('/material/score', { data, method: 'PUT' });
}

export function postMaterialCancelFolderApi(data: Record<string, any>) {
  return socialClient.post('/material/folder/cancel', data);
}

export function getMaterialTagTotalApi(params?: Record<string, any>) {
  return socialClient.get('/label/group/total', { params });
}

export function getMaterialTagListApi(params?: Record<string, any>) {
  return socialClient.get('/label/group/list', { params });
}

export function postMaterialTagSaveApi(data: Record<string, any>) {
  return socialClient.post('/label/group/save', data);
}

export function putMaterialTagUpdateApi(data: Record<string, any>) {
  return socialClient.request('/label/group/update', { data, method: 'PUT' });
}

export function deleteMaterialTagDelApi(data: Record<string, any>) {
  return socialClient.request('/label/group/del', { data, method: 'DELETE' });
}

export function postMaterialTagAddApi(data: Record<string, any>) {
  return socialClient.post('/label/group/add', data);
}

export function postMaterialTagCancelApi(data: Record<string, any>) {
  return socialClient.post('/label/group/cancel', data);
}

export function postMaterialSearchNameTagApi(data: Record<string, any>) {
  return socialClient.post('/material/label/name', data);
}

export function postMaterialSearchTagListApi(data: Record<string, any>) {
  return socialClient.post('/material/label/list', data);
}

export function postMaterialSaveTagListApi(data: Record<string, any>) {
  return socialClient.post('/material/label/save', data);
}

export function postMaterialCancelTagListApi(data: Record<string, any>) {
  return socialClient.post('/material/label/cancel', data);
}

export function postMaterialLabelGroupCancelApi(data: Record<string, any>) {
  return socialClient.post('/material/label/group/cancel', data);
}

export function postMaterialAddTagListApi(data: Record<string, any>) {
  return socialClient.post('/material/label/add', data);
}

export function getMaterialTagListTotalApi(params?: Record<string, any>) {
  return socialClient.get('/material/label/total', { params });
}

export function postMaterialUploadApi(data: FormData) {
  return socialClient.post('/material/upload', data);
}

export function postMaterialBatchDownloadApi(data: Record<string, any>) {
  return socialClient.post('/material/batch/download', data, {
    responseType: 'blob',
  });
}

export function deleteMaterialBatchDeleteApi(data: Record<string, any>) {
  return socialClient.request('/material/batch/delete', {
    data,
    method: 'DELETE',
  });
}

export function putMaterialBatchCallbackApi(data: Record<string, any>) {
  return socialClient.request('/material/callback', { data, method: 'PUT' });
}
