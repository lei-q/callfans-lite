<script lang="ts" setup>
import { computed, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { getPlatformHome, getSocialHome } from '#/router/guard';

import { BookOpenText, Grip, Sparkles } from '@vben/icons';
import { $t } from '@vben/locales';
import { useUserStore } from '@vben/stores';

import { useMenuStore } from '#/store/menu';
import { getUiTheme, nextUiTheme, setUiTheme, UI_THEME_LABEL } from '#/utils/ui-theme';

import TimeZoneClock from './TimeZoneClock.vue';

const uiTheme = ref(getUiTheme());
function toggleUiTheme() {
  uiTheme.value = nextUiTheme(uiTheme.value);
  setUiTheme(uiTheme.value);
}

const OPERATION_GUIDE_PERM = 'global:object:operation-guide';

const router = useRouter();
const route = useRoute();
const inPlatform = computed(() => route.matched.some((r) => Number(r.meta?.appId) === 15));
const userStore = useUserStore();
const menuStore = useMenuStore();

/**
 * 「platform（含云手机）」「操作说明」这类项目级入口只看 OneCloud 授予的授权码（grants）。
 * 本机所有登录用户都映射成超级管理员（user_id=1），所以不能再用 admin 标记放行——没在 OneCloud 分配权限就看不到。
 */
function hasPerm(perm: string) {
  const user = (userStore.userInfo || {}) as Record<string, any>;
  return ((user.grants || []) as string[]).includes(perm);
}

/** 有权限则显示；菜单树里明确禁用（status!=0）时才隐藏 */
function isVisible(perm: string) {
  if (!hasPerm(perm)) return false;
  if (!menuStore.menus.length) return true;
  const menu = findMenu(menuStore.menus, perm);
  if (!menu) return true;
  return menu.status === '0';
}

function findMenu(
  menus: { children?: any[]; perms?: string; status?: string }[],
  perm: string,
): { status?: string } | undefined {
  for (const menu of menus) {
    if (menu.perms === perm) return menu;
    if (menu.children?.length) {
      const found = findMenu(menu.children, perm);
      if (found) return found;
    }
  }
  return undefined;
}

const showPlatform = computed(() => !!(userStore.userInfo as Record<string, any> | null)?.platform);
const showUserManual = computed(() => isVisible(OPERATION_GUIDE_PERM));

/** platform 项目：只有在 OneCloud 分配了 platform 权限的账号才看得到入口 */
function openPlatform() {
  // 在 platform 里再点一次就回到社媒项目；否则进入 platform（侧栏换成 platform 菜单）
  const target = inPlatform.value ? getSocialHome() : getPlatformHome();
  if (target) void router.push(target);
}

/** 用户手册随安装包放在 /user_manual/（来自 callfans-user-manual），本机直接打开，不依赖外网 */
function openUserManual() {
  window.open(`${window.location.origin}/user_manual/index.html`, 'userManualWin');
}
</script>

<template>
  <div class="header-action-icons">
    <TimeZoneClock />

    <el-tooltip
      :content="`界面风格：${UI_THEME_LABEL[uiTheme]}（点击切换）`"
      placement="bottom"
    >
      <button
        type="button"
        class="header-action-icon"
        aria-label="切换界面风格"
        @click="toggleUiTheme"
      >
        <Sparkles class="text-foreground size-4" />
      </button>
    </el-tooltip>

    <el-tooltip
      v-if="showUserManual"
      :content="$t('common.userManual')"
      placement="bottom"
    >
      <button
        type="button"
        class="header-action-icon"
        :aria-label="$t('common.userManual')"
        @click="openUserManual"
      >
        <BookOpenText class="text-foreground size-4" />
      </button>
    </el-tooltip>

    <el-tooltip
      v-if="showPlatform"
      :content="inPlatform ? $t('common.backToSocial') : $t('common.operationsConsole')"
      placement="bottom"
    >
      <button
        type="button"
        class="header-action-icon"
        :aria-label="$t('common.operationsConsole')"
        @click="openPlatform"
      >
        <Grip class="text-foreground size-4" />
      </button>
    </el-tooltip>
  </div>
</template>

<style scoped>
.header-action-icons {
  display: inline-flex;
  align-items: center;
  height: 100%;
}

.header-action-icons :deep(.el-tooltip__trigger) {
  display: inline-flex;
  align-items: center;
}

.header-action-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 2rem;
  height: 2rem;
  margin-right: 0.25rem;
  padding: 0;
  border: 0;
  border-radius: 9999px;
  background: transparent;
  cursor: pointer;
}

.header-action-icon:hover {
  background: hsl(var(--accent));
  color: hsl(var(--accent-foreground));
}
</style>
