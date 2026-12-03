import { ref } from 'vue';

import { defineStore } from 'pinia';

export type BackendMenu = {
  children?: BackendMenu[];
  menuId: number;
  menuType: 'C' | 'F' | 'M';
  meta?: { title?: string };
  path?: string;
  perms?: string;
  status?: string;
};

function findMenuByPerm(
  menus: BackendMenu[],
  perm: string,
): BackendMenu | undefined {
  for (const menu of menus) {
    if (menu.perms === perm) return menu;
    if (menu.children?.length) {
      const found = findMenuByPerm(menu.children, perm);
      if (found) return found;
    }
  }
  return undefined;
}

export const useMenuStore = defineStore('menu', () => {
  const menus = ref<BackendMenu[]>([]);

  function setMenus(nextMenus: BackendMenu[]) {
    menus.value = Array.isArray(nextMenus) ? nextMenus : [];
  }

  function clearMenus() {
    menus.value = [];
  }

  /** 菜单按钮 status 为 0 时启用，1 时禁用 */
  function isPermMenuEnabled(perm: string) {
    const menu = findMenuByPerm(menus.value, perm);
    if (!menu) return false;
    return menu.status === '0';
  }

  function $reset() {
    clearMenus();
  }

  return {
    $reset,
    clearMenus,
    isPermMenuEnabled,
    menus,
    setMenus,
  };
});
