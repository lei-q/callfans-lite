import { describe, expect, it } from 'vitest';

import { buildCatalogView, riskType, sameCodeSets } from '../member-menu-utils';

describe('member-menu-utils', () => {
  const catalog = {
    groups: [
      {
        appId: 'callfans-lite',
        appName: 'CallFans Lite',
        groupLabel: '社媒',
        groupName: 'social',
        permissions: [
          {
            code: 'lite.menu.2026',
            description: '社媒中心',
            menuId: 2026,
            risk: '低',
          },
          {
            code: 'lite.menu.2031',
            description: '设备管理',
            menuId: 2031,
            risk: '中',
          },
          {
            code: 'lite.menu.2064',
            description: '手机管理',
            menuId: 2064,
            risk: '高',
          },
        ],
      },
      {
        appId: 'crm',
        appName: '客户 CRM',
        groupLabel: 'Customer',
        groupName: 'customer',
        permissions: [
          {
            code: 'crm:customer:read',
            description: '查看客户',
            menuId: null,
            risk: '中',
          },
        ],
      },
    ],
    menus: [
      {
        appId: 4,
        menuId: 2026,
        menuName: '社媒中心',
        menuType: 'M',
        orderNum: 3,
        parentId: 0,
      },
      {
        appId: 4,
        menuId: 2031,
        menuName: '设备管理',
        menuType: 'C',
        orderNum: 2,
        parentId: 2026,
      },
      {
        appId: 4,
        menuId: 2064,
        menuName: '手机管理',
        menuType: 'C',
        orderNum: 1,
        parentId: 2031,
      },
    ],
    tenantId: 'acme',
  };

  it('builds local menu tree, cascades allCodes and keeps unmapped groups', () => {
    const view = buildCatalogView(catalog);
    expect(view.appSections).toHaveLength(1);
    expect(view.appSections[0]?.appId).toBe('4');
    const root = view.appSections[0]?.roots[0];
    expect(root?.menu.menuId).toBe(2026);
    expect(root?.children[0]?.menu.menuId).toBe(2031);
    expect(root?.children[0]?.children[0]?.menu.menuId).toBe(2064);
    expect(root?.allCodes).toEqual([
      'lite.menu.2026',
      'lite.menu.2031',
      'lite.menu.2064',
    ]);
    expect(view.unknownSections).toHaveLength(1);
    expect(view.unknownSections[0]?.items[0]?.code).toBe('crm:customer:read');
    expect([...view.mappedCodes].sort()).toEqual([
      'lite.menu.2026',
      'lite.menu.2031',
      'lite.menu.2064',
    ]);
  });

  it('compares code sets and maps risk levels', () => {
    expect(sameCodeSets(new Set(['a', 'b']), new Set(['b', 'a']))).toBe(true);
    expect(sameCodeSets(new Set(['a']), new Set(['a', 'b']))).toBe(false);
    expect(riskType('高')).toBe('danger');
    expect(riskType('中')).toBe('warning');
    expect(riskType('低')).toBe('info');
  });
});
