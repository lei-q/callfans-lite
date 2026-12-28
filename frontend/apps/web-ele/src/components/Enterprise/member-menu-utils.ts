import type {
  CatalogGroup,
  CatalogPermission,
  MemberMenuCatalogResult,
  MenuDefMeta,
} from '#/api/core/enterprise-member-menus';

export interface MenuTreeNode {
  allCodes: string[];
  children: MenuTreeNode[];
  codes: string[];
  key: string;
  menu: MenuDefMeta;
  permissions: CatalogPermission[];
}

export interface UnknownSection {
  appId: string;
  appName: string;
  groupLabel: string;
  groupName: string;
  items: CatalogPermission[];
  key: string;
}

export interface CatalogView {
  appSections: Array<{ appId: string; roots: MenuTreeNode[] }>;
  catalogCodes: Set<string>;
  mappedCodes: Set<string>;
  permissionByCode: Map<string, CatalogPermission>;
  unknownSections: UnknownSection[];
}

export function riskType(risk: string): 'danger' | 'info' | 'warning' {
  if (risk === '高') return 'danger';
  if (risk === '中') return 'warning';
  return 'info';
}

export function sameCodeSets(a: Set<string>, b: Set<string>): boolean {
  if (a.size !== b.size) return false;
  for (const v of a) {
    if (!b.has(v)) return false;
  }
  return true;
}

export function buildCatalogView(
  catalog: MemberMenuCatalogResult | null,
): CatalogView {
  const result: CatalogView = {
    appSections: [],
    catalogCodes: new Set(),
    mappedCodes: new Set(),
    permissionByCode: new Map(),
    unknownSections: [],
  };
  if (!catalog) return result;
  const groups: CatalogGroup[] = Array.isArray(catalog.groups)
    ? catalog.groups
    : [];
  const menus: MenuDefMeta[] = Array.isArray(catalog.menus)
    ? catalog.menus
    : [];

  for (const group of groups) {
    for (const perm of group.permissions || []) {
      if (!perm?.code || result.permissionByCode.has(perm.code)) continue;
      result.permissionByCode.set(perm.code, perm);
      result.catalogCodes.add(perm.code);
    }
  }

  const menuById = new Map<number, MenuDefMeta>();
  for (const menu of menus) {
    if (menu && typeof menu.menuId === 'number') menuById.set(menu.menuId, menu);
  }

  const permissionsByMenu = new Map<number, CatalogPermission[]>();
  for (const perm of result.permissionByCode.values()) {
    const menuId = perm.menuId;
    if (typeof menuId !== 'number' || !menuById.has(menuId)) continue;
    const list = permissionsByMenu.get(menuId) || [];
    list.push(perm);
    permissionsByMenu.set(menuId, list);
    result.mappedCodes.add(perm.code);
  }

  const nodeById = new Map<number, MenuTreeNode>();
  for (const menu of menuById.values()) {
    const permissions = permissionsByMenu.get(menu.menuId) || [];
    nodeById.set(menu.menuId, {
      allCodes: [],
      children: [],
      codes: permissions.map((p) => p.code),
      key: `menu-${menu.menuId}`,
      menu,
      permissions,
    });
  }

  const roots: MenuTreeNode[] = [];
  for (const node of nodeById.values()) {
    const parent = nodeById.get(node.menu.parentId);
    if (parent && parent !== node) parent.children.push(node);
    else roots.push(node);
  }

  const sortNodes = (nodes: MenuTreeNode[]) => {
    nodes.sort(
      (a, b) =>
        (a.menu.orderNum ?? 0) - (b.menu.orderNum ?? 0) ||
        a.menu.menuId - b.menu.menuId,
    );
    nodes.forEach((n) => sortNodes(n.children));
  };
  const collectCodes = (node: MenuTreeNode): string[] => {
    const all = new Set<string>(node.codes);
    node.children.forEach((child) => {
      collectCodes(child).forEach((code) => all.add(code));
    });
    node.allCodes = [...all];
    return node.allCodes;
  };
  sortNodes(roots);
  roots.forEach(collectCodes);

  const byApp = new Map<string, MenuTreeNode[]>();
  for (const root of roots) {
    const key =
      root.menu.appId === null || root.menu.appId === undefined
        ? ''
        : String(root.menu.appId);
    const list = byApp.get(key) || [];
    list.push(root);
    byApp.set(key, list);
  }
  const appOrder = (id: string) => {
    if (id === '4') return 0;
    if (id === '15') return 1;
    return 2;
  };
  result.appSections = [...byApp.entries()]
    .sort((a, b) => appOrder(a[0]) - appOrder(b[0]))
    .map(([appId, appRoots]) => ({ appId, roots: appRoots }));

  // 未映射到本地菜单的权限码：按接口的 app + group 分组展示，已映射的不重复出现
  const shownUnknown = new Set<string>();
  groups.forEach((group, gi) => {
    const items: CatalogPermission[] = [];
    for (const perm of group.permissions || []) {
      if (!perm?.code) continue;
      if (result.mappedCodes.has(perm.code)) continue;
      if (shownUnknown.has(perm.code)) continue;
      shownUnknown.add(perm.code);
      items.push(perm);
    }
    if (items.length > 0) {
      result.unknownSections.push({
        appId: group.appId || '',
        appName: group.appName || '',
        groupLabel: group.groupLabel || group.groupName || '',
        groupName: group.groupName || '',
        items,
        key: `unknown-${group.appId || 'app'}-${group.groupName || gi}`,
      });
    }
  });

  return result;
}
