import type { RuleDomain } from './types';

/**
 * 判定来源：
 * explicit = 平台别名表命中，可信；
 * inferred = 按名称字符集推断，需提示；
 * unknown = 无平台名或名称无法判定，默认国内但必须提示。
 */
export type DomainSource = 'explicit' | 'inferred' | 'unknown';

export interface DomainDecision {
  domain: RuleDomain;
  /** 命中的别名或冲突说明，用于界面展示判定依据 */
  matched?: string;
  source: DomainSource;
}

/**
 * 平台别名表。平台名来自接口，写法不统一，故统一归一化后匹配。
 * 覆盖已知国内/海外平台及常见别名，命中即确定规则域。
 */
const DOMESTIC_ALIASES = [
  '小红书',
  'xiaohongshu',
  'xhs',
  'rednote',
  '抖音',
  'douyin',
  '快手',
  'kuaishou',
  '微信',
  'weixin',
  'wechat',
  '视频号',
  'channels',
  '公众号',
  '微博',
  'weibo',
  '哔哩哔哩',
  'bilibili',
  'b站',
  '知乎',
  'zhihu',
  '今日头条',
  '头条',
  'toutiao',
  '百家号',
  'baijiahao',
  '大鱼号',
  '淘宝',
  'taobao',
  '天猫',
  'tmall',
  '京东',
  'jingdong',
  'jd',
  '拼多多',
  'pinduoduo',
  'pdd',
  '酷安',
  'coolapk',
  '得物',
  'dewu',
  '闲鱼',
  'xianyu',
  '大众点评',
  'dianping',
  '美团',
  'meituan',
  '饿了么',
  'eleme',
  '携程',
  'ctrip',
];

const OVERSEAS_ALIASES = [
  'tiktok',
  'instagram',
  'ins',
  'ig',
  'youtube',
  'yt',
  'facebook',
  'fb',
  'meta',
  'twitter',
  'x',
  'snapchat',
  'snap',
  'pinterest',
  'linkedin',
  'reddit',
  'telegram',
  'whatsapp',
  'kwai',
  'likee',
  'shopee',
  'lazada',
  'amazon',
  'ebay',
  'etsy',
  'shopify',
  'temu',
  'aliexpress',
  '速卖通',
  'google',
  'threads',
  'twitch',
  'discord',
  'quora',
  'tumblr',
  'vk',
  'line',
  'kakao',
  'naver',
  'yahoo',
];

const CJK_RE = /[\u4E00-\u9FFF]/;
const LATIN_RE = /[a-z]/;

/**
 * 归一化平台名：全角转半角、去空白与标点、转小写。
 * 与词库匹配的归一化思路一致，避免「TikTok Shop-US」这类写法漏判。
 */
export function normalizePlatformName(platform: string): string {
  let text = '';
  for (const raw of platform) {
    const code = raw.codePointAt(0) ?? 0;
    const half =
      code >= 65_281 && code <= 65_374
        ? String.fromCodePoint(code - 65_248)
        : raw;
    text += half;
  }
  return text
    .toLowerCase()
    .replaceAll(
      /[\s\-_.·•*~|/\\,，。、;；:：!！?？'"“”‘’()（）[\]【】<>《》+＋=＝#$%^&@`]/g,
      '',
    );
}

/** 中文别名直接包含匹配；单字母别名只能整词；其余短别名要求整词或前缀，避免误匹配 */
function containsAlias(name: string, alias: string) {
  if (CJK_RE.test(alias)) return name.includes(alias);
  if (alias.length === 1) return name === alias;
  if (alias.length <= 3) return name === alias || name.startsWith(alias);
  return name.includes(alias);
}

function collectDomains(name: string) {
  const domains = new Set<RuleDomain>();
  const matched: string[] = [];
  for (const alias of DOMESTIC_ALIASES) {
    if (containsAlias(name, alias)) {
      domains.add('domestic');
      matched.push(alias);
    }
  }
  for (const alias of OVERSEAS_ALIASES) {
    if (containsAlias(name, alias)) {
      domains.add('overseas');
      matched.push(alias);
    }
  }
  return { domains, matched };
}

/**
 * 三级判定：
 * 1. 别名表命中 → explicit；同时命中两域视为冲突，交人工确认。
 * 2. 含中文 → 国内；纯拉丁字母 → 海外，均为 inferred。
 * 3. 其余 → unknown，默认国内，界面必须提示未识别。
 */
export function detectDomain(platform?: string): DomainDecision {
  const raw = platform?.trim();
  if (!raw) return { domain: 'domestic', source: 'unknown' };

  const name = normalizePlatformName(raw);
  const { domains, matched } = collectDomains(name);
  if (domains.size === 1) {
    return {
      domain: domains.has('overseas') ? 'overseas' : 'domestic',
      matched: matched.join('/'),
      source: 'explicit',
    };
  }
  if (domains.size > 1) {
    // 中英混排且两域品牌同时出现，无法可靠判定
    return {
      domain: 'domestic',
      matched: matched.join('/'),
      source: 'unknown',
    };
  }

  if (CJK_RE.test(raw)) return { domain: 'domestic', source: 'inferred' };
  if (LATIN_RE.test(name)) return { domain: 'overseas', source: 'inferred' };
  return { domain: 'domestic', source: 'unknown' };
}

/** 规则域判定结果，调用方如需展示判定依据请用 detectDomain */
export function resolveDomain(platform?: string): RuleDomain {
  return detectDomain(platform).domain;
}

/** 规则域展示名 */
export function domainLabel(domain: RuleDomain): string {
  return domain === 'overseas' ? '海外' : '国内';
}
