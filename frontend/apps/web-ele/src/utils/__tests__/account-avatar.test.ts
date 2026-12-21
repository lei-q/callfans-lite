import { describe, expect, it } from 'vitest';

import { resolveAccountAvatarSrc } from '../account-avatar';

describe('账号头像地址', () => {
  it.each([
    undefined,
    null,
    '  ',
    'chloe_6702',
    '/chloe_6702',
    'https://172.25.0.30/chloe_6702',
    'https://172.25.0.30/%40Chloe_6702/?v=1#avatar',
    'https://172.25.0.30/',
    '/%xx',
  ])('忽略空值、用户名和无效地址 %s', (value) => {
    expect(resolveAccountAvatarSrc(value, 'chloe_6702')).toBe('');
  });

  it('账号名缺失时也不请求孤立的用户名', () => {
    expect(resolveAccountAvatarSrc('/chloe_6702')).toBe('');
  });

  it('开发代理保留 OSS 路径和查询参数', () => {
    const path = '/social/oss/view/chloe_6702?token=123';
    expect(
      resolveAccountAvatarSrc(`https://172.25.0.30${path}`, 'chloe_6702'),
    ).toBe(path);
  });

  it.each([
    ['avatar.webp', '/avatar.webp'],
    ['/icons/avatar.jpg', '/icons/avatar.jpg'],
    ['/42b4f40a', '/42b4f40a'],
    ['data:image/png;base64,AA==', 'data:image/png;base64,AA=='],
    ['blob:https://example.com/123', 'blob:https://example.com/123'],
  ])('保留合法头像 %s', (value, expected) => {
    expect(resolveAccountAvatarSrc(value, 'chloe_6702')).toBe(expected);
  });
});
