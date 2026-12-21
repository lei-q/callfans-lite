import defaultScriptLogo from '#/assets/image/default-script-logo.png';

export const columns = ($t) => [
  {
    label: $t('projectionMatrix.taskForm.taskName'),
    labelKey: 'suiteName',
    maxLength: 50,
    options: [],
    prop: 'title',
    rules: [{ message: $t('projectionMatrix.taskForm.pleaseInputTaskName'), required: true }],
    type: 'autoComplete',
    valueKey: 'suiteName',
  },
  {
    label: $t('projectionMatrix.taskForm.selectApp'),
    labelKey: 'applicationName',
    options: [],
    prop: 'appId',
    rules: [{ message: $t('projectionMatrix.taskForm.pleaseSelectApp'), required: true }],
    type: 'select',
    valueKey: 'id',
  },
  {
    change: null,
    defaultOptionLogo: defaultScriptLogo,
    label: $t('projectionMatrix.taskForm.selectTaskType'),
    labelKey: 'applicationType',
    options: [],
    prop: 'programId',
    rules: [{ message: $t('projectionMatrix.taskForm.pleaseSelectTaskType'), required: true }],
    type: 'select',
    valueKey: 'id',
  },
  {
    label: $t('projectionMatrix.taskForm.tag'),
    placeholder: $t('projectionMatrix.taskForm.pleaseSelectTag'),
    prop: 'tagId',
    rules: [],
    slot: 'taskTag',
    type: 'customInput',
  },
];
