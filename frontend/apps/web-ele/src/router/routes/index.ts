import type { RouteRecordRaw } from 'vue-router';

import { traverseTreeValues } from '@vben/utils';

import { coreRoutes } from './core';

const staticRoutes: RouteRecordRaw[] = [];
const externalRoutes: RouteRecordRaw[] = [];

/** 路由列表（初始静态路由） */
const routes: RouteRecordRaw[] = [...coreRoutes, ...externalRoutes];

/** 基本路由 name，用于守卫中判断是否走权限与动态菜单逻辑 */
const coreRouteNames = traverseTreeValues(coreRoutes, (route) => route.name);

/** 由后端菜单生成的动态路由在 guard 中注入；此处保留与模板一致的结构 */
const accessRoutes: RouteRecordRaw[] = [...staticRoutes];

export { accessRoutes, coreRouteNames, routes };
