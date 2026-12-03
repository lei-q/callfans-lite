import type { FilterPreset, FilterState } from './types';

export const FILTER_PRESETS_STORAGE_KEY = 'matrix-view-filter-presets';

export const defaultFilterState = (): FilterState => ({
  keyword: '',
  userName: '',
  chipNodeIds: [],
  mirrorRegion: '',
  availability: '',
  taskStatus: '',
  appId: '',
  loginStatus: [],
  accountTags: [],
  networkRegions: [],
  suiteIds: [],
});

export function snapshotFilters(filters: FilterState): FilterState {
  return {
    keyword: filters.keyword,
    userName: filters.userName,
    chipNodeIds: [...filters.chipNodeIds],
    mirrorRegion: filters.mirrorRegion,
    availability: filters.availability,
    taskStatus: filters.taskStatus,
    appId: filters.appId,
    loginStatus: [...filters.loginStatus],
    accountTags: [...filters.accountTags],
    networkRegions: [...filters.networkRegions],
    suiteIds: [...filters.suiteIds],
  };
}

export function loadFilterPresets(): FilterPreset[] {
  try {
    const raw = localStorage.getItem(FILTER_PRESETS_STORAGE_KEY);
    const list: FilterPreset[] = raw ? JSON.parse(raw) : [];
    if (!Array.isArray(list)) return [];
    return list
      .filter((p) => p?.id && p?.name && p?.filters)
      .map((p) => ({
        id: p.id,
        name: p.name,
        filters: snapshotFilters({ ...defaultFilterState(), ...p.filters }),
      }));
  } catch {
    return [];
  }
}

export function persistFilterPresets(list: FilterPreset[]) {
  localStorage.setItem(FILTER_PRESETS_STORAGE_KEY, JSON.stringify(list));
}

export const toolbarActions = {
  nextSteps: [
    { labelKey: 'matrixView.nextStep.projection', key: 'projection' },
    { labelKey: 'matrixView.nextStep.schedule', key: 'schedule' },
    { labelKey: 'matrixView.nextStep.dispatch', key: 'dispatch' },
    { labelKey: 'matrixView.nextStep.taskManage', key: 'taskManage' },
    { labelKey: 'matrixView.nextStep.plan', key: 'plan' },
    { labelKey: 'matrixView.nextStep.dataCenter', key: 'dataCenter' },
    { labelKey: 'matrixView.nextStep.newDevice', key: 'newDevice' },
    { labelKey: 'matrixView.nextStep.downloadResult', key: 'downloadResult' },
  ],
  deviceOps: [
    { labelKey: 'matrixView.deviceOp.powerOn', key: 'powerOn' },
    { labelKey: 'matrixView.deviceOp.powerOff', key: 'powerOff' },
    { labelKey: 'matrixView.deviceOp.restart', key: 'restart' },
    { labelKey: 'matrixView.deviceOp.refresh', key: 'refresh' },
    { labelKey: 'matrixView.deviceOp.forceRefresh', key: 'forceRefresh' },
    { labelKey: 'matrixView.deviceOp.installApp', key: 'installApp' },
  ],
};
