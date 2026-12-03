export const columns = ($t) => [
  { align: 'center', dataIndex: 'deviceIp', title: $t('projectionMatrix.taskList.deviceIp'), width: 60 },
  { align: 'center', dataIndex: 'taskType', title: $t('projectionMatrix.taskList.taskType'), width: 100 },
  { align: 'center', dataIndex: 'taskStatus', title: $t('projectionMatrix.taskList.taskStatus'), width: 60 },
  {
    align: 'center',
    dataIndex: 'localDateTime',
    title: $t('projectionMatrix.taskList.localDateTime'),
    width: 170,
  },
];
