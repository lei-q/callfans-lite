import type { EventFormData } from '../types/event-form';

export const DEFAULT_FORM_DATA: EventFormData = {
  eventName: '',
  totalDevices: 100,
  deviceRange: 'random',
  customFilterValue: null,
  eventMode: 'once',
  entryRhythm: 'sCurve',
  exitRhythm: 'naturalDecay',
  entryMode: 'natural',
  operationFrequency: 'MED_FREQ',
  customOperationFrequency: null,
  simulationBehavior: 'SMART_STAY',
  actionFailureRate: 20, // 风控失败率阈值默认 20%（与后端 RiskPolicy 一致）
  blockStrategy: 'GLOBAL_PAUSE' as EventFormData['blockStrategy'], // 默认熔断动作：暂停事件
  deviceExclusion: true,
  // interactionMode: 'interactive',
  interactionIntimacy: 1,
  topics: [],
  executeCycle: undefined,
  executeTimeRange: null,
  taskData: null,
};
