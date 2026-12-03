import { $t } from '@vben/locales';

export function AccountType() {
  return [
    { label: $t('account.userInfo.accountTypePersonal'), value: 0 },
    { label: $t('account.userInfo.accountTypeBusiness'), value: 1 },
    { label: $t('account.userInfo.accountTypeCreator'), value: 2 },
  ];
}

export function GenderType() {
  return [
    { label: $t('account.userInfo.genderFemale'), value: '0' },
    { label: $t('account.userInfo.genderMale'), value: '1' },
    { label: $t('account.userInfo.genderPreferNotToSay'), value: '2' },
  ];
}

export const HourList = [
  { label: '00:00', value: '0' },
  { label: '01:00', value: '1' },
  { label: '02:00', value: '2' },
  { label: '03:00', value: '3' },
  { label: '04:00', value: '4' },
  { label: '05:00', value: '5' },
  { label: '06:00', value: '6' },
  { label: '07:00', value: '7' },
  { label: '08:00', value: '8' },
  { label: '09:00', value: '9' },
  { label: '10:00', value: '10' },
  { label: '11:00', value: '11' },
  { label: '12:00', value: '12' },
  { label: '13:00', value: '13' },
  { label: '14:00', value: '14' },
  { label: '15:00', value: '15' },
  { label: '16:00', value: '16' },
  { label: '17:00', value: '17' },
  { label: '18:00', value: '18' },
  { label: '19:00', value: '19' },
  { label: '20:00', value: '20' },
  { label: '21:00', value: '21' },
  { label: '22:00', value: '22' },
  { label: '23:00', value: '23' },
];

/** 设备范围 — 对应字典 DEVICE_ASSIGN_MODE */
export const DeviceRangeOptions = [
  {
    name: 'RANDOM_DEVICE',
    content: 'dispatchCenter.dic.deviceRange.randomDevice',
  },
  {
    name: 'RUNNING_DEVICE',
    content: 'dispatchCenter.dic.deviceRange.runningDevice',
  },
  {
    name: 'UNEXECUTED_DEVICE',
    content: 'dispatchCenter.dic.deviceRange.unexecutedDevice',
  },
  {
    name: 'CUSTOM_FILTER',
    content: 'dispatchCenter.dic.deviceRange.customFilter',
  },
] as const;

/** 事件模式 — 对应字典 EVENT_MODE */
export const EventModeOptions = [
  {
    name: 'ONE_TIME_TASK',
    content: 'dispatchCenter.dic.eventMode.oneTimeTask',
  },
  { name: 'LONG_STAY', content: 'dispatchCenter.dic.eventMode.longStay' },
] as const;

/** 入场节奏 — 对应字典 ENTRY_RHYTHM */
export const EntryRhythmOptions = [
  { name: 'S_SHAPE', content: 'dispatchCenter.dic.entryRhythm.sShape' },
  { name: 'LINEAR', content: 'dispatchCenter.dic.entryRhythm.linear' },
  { name: 'PULSE', content: 'dispatchCenter.dic.entryRhythm.pulse' },
] as const;

/** 离场节奏 — 对应字典 EXIT_RHYTHM */
export const ExitRhythmOptions = [
  {
    name: 'NATURAL_DECAY',
    content: 'dispatchCenter.dic.exitRhythm.naturalDecay',
  },
  { name: 'LINEAR_EXIT', content: 'dispatchCenter.dic.exitRhythm.linearExit' },
  { name: 'DIRECT_EXIT', content: 'dispatchCenter.dic.exitRhythm.directExit' },
] as const;

/** 进入模式 — 对应字典 ENTRY_MODE */
export const EntryModeOptions = [
  {
    name: 'NATURAL_ENTRY',
    content: 'dispatchCenter.dic.entryMode.naturalEntry',
  },
  { name: 'DIRECT_ENTRY', content: 'dispatchCenter.dic.entryMode.directEntry' },
  { name: 'SEARCH_ENTRY', content: 'dispatchCenter.dic.entryMode.searchEntry' },
] as const;

/** 单台操作频率 — 对应字典 OPERATION_FREQUENCY */
export const FrequencyOptions = [
  { name: 'HIGH_FREQ', content: 'dispatchCenter.dic.frequency.highFreq' },
  { name: 'MED_FREQ', content: 'dispatchCenter.dic.frequency.medFreq' },
  { name: 'LOW_FREQ', content: 'dispatchCenter.dic.frequency.lowFreq' },
  { name: 'CUSTOM', content: 'dispatchCenter.dic.frequency.custom' },
] as const;

/** 仿真行为 — 对应字典 SIMULATION_BEHAVIOR */
export const SimulationBehaviorOptions = [
  {
    name: 'SMART_STAY',
    content: 'dispatchCenter.dic.simulationBehavior.smartStay',
  },
  {
    name: 'STATIC_LURK',
    content: 'dispatchCenter.dic.simulationBehavior.staticLurk',
  },
] as const;

/** 熔断策略 — 对应字典 FUSE_STRATEGY（后端字典待创建，暂用静态常量） */
export const FuseStrategyOptions = [
  {
    name: 'GLOBAL_PAUSE',
    content: 'dispatchCenter.dic.fuseStrategy.globalPause',
  },
  {
    name: 'GLOBAL_EXIT',
    content: 'dispatchCenter.dic.fuseStrategy.globalExit',
  },
] as const;

/** 互动模式 — 对应字典 INTERACTION_MODE（后端字典待创建，暂用静态常量） */
// export const InteractionModeOptions = [
//   { name: 'PULSE', content: 'dispatchCenter.dic.interactionMode.pulse' },
//   { name: 'RANDOM', content: 'dispatchCenter.dic.interactionMode.random' },
// ] as const;

/** 执行周期 — 对应字典 EXECUTE_CYCLE */
export const ExecutionCycleOptions = [
  {
    name: 'CUSTOM_TIME',
    content: 'dispatchCenter.dic.executionCycle.customTime',
  },
  {
    name: 'EXECUTE_UNTIL_DONE',
    content: 'dispatchCenter.dic.executionCycle.executeUntilDone',
  },
] as const;

/**
 * 设备状态选项
 *
 * 用于设备池状态筛选 chip 和设备任务状态颜色显示。
 * 颜色通过 CSS class 映射到 Element Plus 设计变量（--el-color-*），
 * 随主题（深色/浅色）自动适配，不在 JS 层硬编码颜色值。
 */
export const DeviceStatusOptions = [
  {
    value: 'IDLE',
    label: 'dispatchCenter.dic.deviceStatus.idle',
    type: 'primary',
  },
  {
    value: 'ACTIVE',
    label: 'dispatchCenter.dic.deviceStatus.active',
    type: 'success',
  },
  {
    value: 'QUEUE',
    label: 'dispatchCenter.dic.deviceStatus.queue',
    type: 'warning',
  },
  {
    value: 'EXCEPTION',
    label: 'dispatchCenter.dic.deviceStatus.exception',
    type: 'danger',
  },
  {
    value: 'DISABLED',
    label: 'dispatchCenter.dic.deviceStatus.disabled',
    type: 'info',
  },
] as const;

export function getWhetherOptions() {
  return [
    {
      value: true,
      label: $t('common.yes'),
    },
    {
      value: false,
      label: $t('common.no'),
    },
  ];
}

export function DashboardCards() {
  return [
    {
      id: 'card_active_device',
      projectType: ['LIVE_ROOM_OPERATION'],
      fieldCode: 'active_device',
      fieldName: $t('dispatchCenter.dic.dashboardCards.active_device'),
      unit: $t('dispatchCenter.dic.dashboardCards.active_device_unit'),
      showFlag: 0,
      sortNum: 1,
      color: '#333333',
      isWater: false,
      extensionField: null,
    },
    {
      id: 'card_currentLevel',
      projectType: ['LIVE_ROOM_OPERATION'],
      fieldCode: 'currentLevel',
      fieldName: $t('dispatchCenter.dic.dashboardCards.currentLevel'),
      unit: null,
      showFlag: 1,
      sortNum: 1,
      color: '#E59C00',
      isWater: true,
      extensionField: [
        {
          id: 'ext_target_water_level',
          parentId: 'card_currentLevel',
          projectType: ['LIVE_ROOM_OPERATION'],
          fieldCode: 'target_water_level',
          fieldName: $t('dispatchCenter.dic.dashboardCards.target_water_level'),
          unit: null,
          showFlag: 1,
          sortNum: 1,
          color: '#E59C00',
          isWater: false,
        },
      ],
    },
    {
      id: 'card_matrix_person_num',
      projectType: ['LIVE_ROOM_OPERATION'],
      fieldCode: 'matrix_person_num',
      fieldName: $t('dispatchCenter.dic.dashboardCards.matrix_person_num'),
      unit: null,
      showFlag: 1,
      sortNum: 2,
      color: '#0037FF',
      isWater: false,
      extensionField: [
        {
          id: 'ext_peek',
          parentId: 'card_matrix_person_num',
          projectType: ['LIVE_ROOM_OPERATION'],
          fieldCode: 'peak',
          fieldName: $t('dispatchCenter.dic.dashboardCards.peak'),
          unit: null,
          showFlag: 1,
          sortNum: 1,
          color: '#0037FF',
          isWater: false,
        },
      ],
    },
    {
      id: 'card_complete_interact',
      projectType: ['LIVE_ROOM_OPERATION'],
      fieldCode: 'complete_interact',
      fieldName: $t('dispatchCenter.dic.dashboardCards.complete_interact'),
      unit: '',
      showFlag: 1,
      sortNum: 4,
      color: '#009938',
      isWater: false,
      extensionField: null,
    },
    {
      id: 'card_clue_convert',
      projectType: ['LIVE_ROOM_OPERATION'],
      fieldCode: 'clue_convert',
      fieldName: $t('dispatchCenter.dic.dashboardCards.clue_convert'),
      unit: '',
      showFlag: 1,
      sortNum: 5,
      color: '#009938',
      isWater: false,
      extensionField: null,
    },
    {
      id: 'card_action_fail_rate',
      projectType: ['LIVE_ROOM_OPERATION'],
      fieldCode: 'action_fail_rate',
      fieldName: $t('dispatchCenter.dic.dashboardCards.action_fail_rate'),
      unit: '%',
      showFlag: 0,
      sortNum: 6,
      color: '#D40000',
      isWater: false,
      extensionField: null,
      // 后端 action_fail_rate 为百分数（84.21 即 84.21%）；≥ 风控阈值 20% 告警
      threshold: { danger: 20, direction: 'above', warn: 10 },
    },
    {
      // 异常设备数：由前端按设备池 WS 数据统计（accountStatus=EXCEPTION），非水位 WS 字段
      id: 'card_exception_device_num',
      projectType: ['LIVE_ROOM_OPERATION'],
      fieldCode: 'exception_device_num',
      fieldName: $t('dispatchCenter.dic.dashboardCards.exception_device_num'),
      unit: $t('dispatchCenter.dic.dashboardCards.exception_device_num_unit'),
      showFlag: 0,
      sortNum: 7,
      color: '#333333',
      isWater: false,
      extensionField: null,
      threshold: { danger: 5, direction: 'above', warn: 1 },
    },
  ];
}
