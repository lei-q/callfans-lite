/** IPv4 四段，每段 0-255 */
const IPV4_REG =
  /^(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)){3}$/;

/**
 * 域名：至少两段，每段 1-63 位且不能以连字符开头/结尾，顶级域必须是字母。
 * 顶级域限定字母，是为了让 999.999.999.999、1.2.3.4.5 这类误填走失败分支，
 * 而不是被当成合法域名放行。
 */
const DOMAIN_REG =
  /^(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.)+[a-zA-Z]{2,63}$/;

/** 域名总长上限 */
const MAX_DOMAIN_LENGTH = 253;

/**
 * 主机地址校验：接受 IPv4 或域名。
 * 代理、专线等场景后端都可能下发域名，不能只按 IPv4 判定。
 */
export function isIpOrDomain(value: string): boolean {
  if (IPV4_REG.test(value)) return true;
  return value.length <= MAX_DOMAIN_LENGTH && DOMAIN_REG.test(value);
}
