import { describe, expect, it, vi } from 'vitest';

vi.mock('@vben/locales', () => ({ $t: (k: string) => k }));

import { pickSelectedProject, resolveTargetUrl } from '../utils';

describe('resolveTargetUrl（L6：只放行 http/https）', () => {
  it.each([
    'javascript:alert(1)',
    'JavaScript:alert(document.cookie)',
    'data:text/html,<script>alert(1)</script>',
    'blob:https://a.com/x',
    'mailto:a@b.com',
    'file:///etc/passwd',
    'vbscript:msgbox(1)',
  ])('拒绝 %s', (raw) => {
    expect(resolveTargetUrl(raw)).toEqual({ kind: 'unsafe' });
  });
  it('放行 http/https 原样', () => {
    expect(resolveTargetUrl(' https://a.com/x?y=1 ')).toEqual({ kind: 'open', url: 'https://a.com/x?y=1' });
    expect(resolveTargetUrl('HTTP://a.com')).toEqual({ kind: 'open', url: 'HTTP://a.com' });
  });
  it('域名 / host:port / 无协议相对地址补全 https', () => {
    expect(resolveTargetUrl('www.baidu.com')).toEqual({ kind: 'open', url: 'https://www.baidu.com' });
    expect(resolveTargetUrl('localhost:8080/a')).toEqual({ kind: 'open', url: 'https://localhost:8080/a' });
    expect(resolveTargetUrl('//a.com/x')).toEqual({ kind: 'open', url: 'https://a.com/x' });
  });
  it('关键词走搜索；空值返回 null', () => {
    expect(resolveTargetUrl('你好 世界')).toEqual({
      kind: 'open',
      url: `https://www.baidu.com/s?wd=${encodeURIComponent('你好 世界')}`,
    });
    expect(resolveTargetUrl('   ')).toBeNull();
    expect(resolveTargetUrl(undefined)).toBeNull();
  });
});

describe('pickSelectedProject（F11：创建后自动选中）', () => {
  const list = [
    { projectId: 'old', crateTime: '2026-01-01 00:00:00' },
    { projectId: 'cached', crateTime: '2026-02-01 00:00:00' },
    { projectId: 'newest', crateTime: '2026-03-01 00:00:00' },
  ];
  it('指定 preferId（刚创建）优先于缓存', () => {
    expect(pickSelectedProject(list, { cached: 'cached', preferId: 'old' })).toBe('old');
  });
  it('preferId 不在列表 → 回退缓存', () => {
    expect(pickSelectedProject(list, { cached: 'cached', preferId: 'ghost' })).toBe('cached');
  });
  it('缓存无效 → 最近创建', () => {
    expect(pickSelectedProject(list, { cached: 'ghost' })).toBe('newest');
  });
  it('空列表 → null', () => {
    expect(pickSelectedProject([], { preferId: 'x' })).toBeNull();
  });
});
