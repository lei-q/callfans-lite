import {
  getApplicationManagementPageApi,
  getTagListApi,
  postApplicationManagementTypeApi,
} from '#/api';

export const columns = ($t) => [
  {
    component: 'ApiSelectWithLogo',
    componentProps: {
      api: () =>
        getApplicationManagementPageApi({
          applicationStatus: 0,
          current: 1,
          size: 10000,
        }),
      labelField: 'applicationName',
      logoField: 'logoPath',
      placeholder: $t('projectionMatrix.taskForm.pleaseSelectApp'),
      resultField: 'data.records',
      valueField: 'id',
      disabled: true,
    },
    fieldName: 'appId',
    label: $t('projectionMatrix.taskForm.selectApp'),
    rules: 'required',
  },
  {
    component: 'ApiSelectWithLogo',
    componentProps: {
      api: postApplicationManagementTypeApi,
      logoField: 'logoPath',
      immediate: false,
      labelField: 'applicationType',
      params: { applicationStatus: 0, systemConfig: 1 },
      placeholder: $t('projectionMatrix.taskForm.pleaseSelectTaskType'),
      resultField: 'data',
      valueField: 'id',
    },
    dependencies: {
      componentProps: (values) => ({
        params: values.appId
          ? { applicationStatus: 0, id: values.appId, systemConfig: 1 }
          : { applicationStatus: 0, systemConfig: 1 },
      }),
      triggerFields: ['appId'],
    },
    fieldName: 'programId',
    label: $t('projectionMatrix.taskForm.selectTaskType'),
    rules: 'required',
  },
  {
    component: 'ApiCascader',
    componentProps: {
      api: getTagListApi,
      childrenField: 'children',
      labelField: 'tagName',
      placeholder: $t('projectionMatrix.taskForm.pleaseSelectTag'),
      resultField: 'data',
      valueField: 'id',
    },
    fieldName: 'tagId',
    label: $t('projectionMatrix.taskForm.tag'),
  },
];
