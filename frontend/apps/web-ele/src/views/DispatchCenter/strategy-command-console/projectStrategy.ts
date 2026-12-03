/**
 * 项目级默认策略（纯函数，可单测）
 *
 * - 项目默认策略只包含「可由用户在表单里配置」的行为/风控字段 + L2 动态响应；
 *   话题（topics）属于事件内容，不在项目级默认里。
 * - 后端接口 queryProjectStrategy 返回结构与事件策略一致：既可能是平铺字段，
 *   也可能是 { behaviorStrategy, riskStrategy, contentStrategy } 分组，这里统一拍平。
 */
import { DEFAULT_FORM_DATA } from '../components/multi-track-timeline/constants/event-form-defaults';

/** 项目默认策略里支持的平铺字段（与 DefaultStrategySection / RiskControlSection 的表单字段一致） */
export const PROJECT_STRATEGY_KEYS = [
  'entryRhythm',
  'exitRhythm',
  'operationFrequency',
  'customOperationFrequency',
  'actionFailureRate',
  'blockStrategy',
  'deviceExclusion',
] as const;
export type ProjectStrategyKey = (typeof PROJECT_STRATEGY_KEYS)[number];

/** L2 动态响应（后端 DynamicResponseConfig 已有字段：monitorMetric / maxDevices / adjustmentIntervalSeconds） */
export interface DynamicResponseConfig {
  adjustmentIntervalSeconds?: null | number;
  maxDevices?: null | number;
  monitorMetric?: null | string;
}

export interface ProjectStrategy extends Partial<Record<ProjectStrategyKey, any>> {
  dynamicResponse?: DynamicResponseConfig | null;
}

/** 表单各 Section 自带的兜底值（与 DefaultStrategySection / RiskControlSection.setValues 一致） */
export const SECTION_FALLBACKS: Record<ProjectStrategyKey, any> = {
  actionFailureRate: DEFAULT_FORM_DATA.actionFailureRate,
  blockStrategy: DEFAULT_FORM_DATA.blockStrategy,
  customOperationFrequency: null,
  deviceExclusion: DEFAULT_FORM_DATA.deviceExclusion,
  entryRhythm: 'S_SHAPE',
  exitRhythm: 'NATURAL_DECAY',
  operationFrequency: DEFAULT_FORM_DATA.operationFrequency,
};

const GROUP_KEYS = ['behaviorStrategy', 'riskStrategy', 'contentStrategy'];

function isObject(v: unknown): v is Record<string, any> {
  return !!v && typeof v === 'object' && !Array.isArray(v);
}

/** 把后端返回（平铺 / 分组 / 空）拍平成 ProjectStrategy，仅保留已知字段 */
export function normalizeProjectStrategy(raw: unknown): ProjectStrategy {
  if (!isObject(raw)) return {};
  const flat: Record<string, any> = {};
  for (const g of GROUP_KEYS) {
    if (isObject(raw[g])) Object.assign(flat, raw[g]);
  }
  Object.assign(flat, raw);
  const out: ProjectStrategy = {};
  for (const k of PROJECT_STRATEGY_KEYS) {
    if (flat[k] !== undefined && flat[k] !== null) out[k] = flat[k];
  }
  const dr = flat.dynamicResponse;
  if (isObject(dr)) {
    out.dynamicResponse = {
      adjustmentIntervalSeconds: dr.adjustmentIntervalSeconds ?? null,
      maxDevices: dr.maxDevices ?? null,
      monitorMetric: dr.monitorMetric ?? null,
    };
  }
  return out;
}

/**
 * 新建事件时的策略默认值：event-form-defaults 常量 ← 被项目默认策略覆盖。
 * 项目策略里没有的字段不出现（让各 Section 用自己的兜底值）。
 */
export function resolveNewEventDefaults(
  project?: null | ProjectStrategy,
): Partial<Record<ProjectStrategyKey, any>> {
  const base: Partial<Record<ProjectStrategyKey, any>> = {
    actionFailureRate: DEFAULT_FORM_DATA.actionFailureRate,
    blockStrategy: DEFAULT_FORM_DATA.blockStrategy,
    deviceExclusion: DEFAULT_FORM_DATA.deviceExclusion,
    operationFrequency: DEFAULT_FORM_DATA.operationFrequency,
  };
  if (!project) return base;
  for (const k of PROJECT_STRATEGY_KEYS) {
    if (project[k] !== undefined && project[k] !== null) base[k] = project[k];
  }
  return base;
}

/** 取某对象（事件 / 项目策略）的「视图值」：缺省按 Section 兜底，customOperationFrequency 仅 CUSTOM 时有意义 */
export function strategyView(
  obj?: null | Record<string, any>,
  project?: null | ProjectStrategy,
): Record<ProjectStrategyKey, any> {
  const fallback = { ...SECTION_FALLBACKS, ...resolveNewEventDefaults(project) };
  const view: Record<string, any> = {};
  for (const k of PROJECT_STRATEGY_KEYS) {
    const v = obj?.[k];
    view[k] = v === undefined || v === null || v === '' ? fallback[k] : v;
  }
  if (view.operationFrequency !== 'CUSTOM') view.customOperationFrequency = null;
  return view as Record<ProjectStrategyKey, any>;
}

/** 事件策略相对项目默认策略的「覆盖项」（值不同的字段名） */
export function diffFromProject(
  event: null | Record<string, any> | undefined,
  project?: null | ProjectStrategy,
): ProjectStrategyKey[] {
  if (!event) return [];
  // 项目侧视图：项目策略 → 常量/Section 兜底（不应再回退到「事件自己」）
  const projView = strategyView(project ?? {}, project);
  const evView = strategyView(event, project);
  return PROJECT_STRATEGY_KEYS.filter(
    (k) => JSON.stringify(evView[k]) !== JSON.stringify(projView[k]),
  );
}

/** 把项目默认策略转成可直接喂给事件 Section.setValues 的对象（用于「恢复为项目默认」） */
export function projectDefaultsForEvent(
  project?: null | ProjectStrategy,
): Record<ProjectStrategyKey, any> {
  return strategyView(project ?? {}, project);
}
