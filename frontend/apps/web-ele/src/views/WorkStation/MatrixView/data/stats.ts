import type { GlobalStats } from './types';

/** 统计卡片初始空值（数据由 /workstation/matrix/stats 拉取） */
export const emptyGlobalStats: GlobalStats = {
  devices: {
    total: 0,
    available: 0,
    unavailable: 0,
    running: 0,
    anomaly: 0,
    maxConcurrency: 0,
  },
  accounts: {
    total: 0,
    bound: 0,
    unbound: 0,
    anomaly: 0,
  },
  networks: {
    total: 0,
    normal: 0,
    expiringSoon: 0,
    offline: 0,
  },
};
