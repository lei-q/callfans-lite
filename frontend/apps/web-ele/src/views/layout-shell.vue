<script lang="ts" setup>
import { computed } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { useMenuStore } from '../store/menu';

type MenuItem = {
  children?: MenuItem[];
  menuId: number;
  meta?: { title?: string };
  path?: string;
};

const route = useRoute();
const router = useRouter();
const menuStore = useMenuStore();

const menuList = computed(() => menuStore.menus as MenuItem[]);

function resolvePath(path: string) {
  if (!path) return '';
  return path.startsWith('/') ? path : `/${path}`;
}

function onSelect(index: string) {
  if (!index) return;
  router.push(index);
}
</script>

<template>
  <el-container style="height: 100vh">
    <el-aside width="240px" style="border-right: 1px solid #ebeef5">
      <el-menu
        :default-active="route.path"
        style="height: 100%"
        @select="onSelect"
      >
        <div v-for="menu in menuList" :key="menu.menuId">
          <el-sub-menu
            v-if="menu.children && menu.children.length"
            :index="resolvePath(menu.path || '')"
          >
            <template #title>{{ menu.meta?.title || '-' }}</template>
            <el-menu-item
              v-for="child in menu.children"
              :key="child.menuId"
              :index="resolvePath(child.path || '')"
            >
              {{ child.meta?.title || '-' }}
            </el-menu-item>
          </el-sub-menu>
          <el-menu-item v-else :index="resolvePath(menu.path || '')">
            {{ menu.meta?.title || '-' }}
          </el-menu-item>
        </div>
      </el-menu>
    </el-aside>
    <el-main style="padding: 12px">
      <RouterView />
    </el-main>
  </el-container>
</template>
