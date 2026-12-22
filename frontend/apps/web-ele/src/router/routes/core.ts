import type { RouteRecordRaw } from 'vue-router';

import { $t } from '@vben/locales';
import { preferences } from '@vben/preferences';

import {
  APP_LOGIN_PATH,
  CLOUD_CALLBACK_PATH,
  NO_ACCESS_PATH,
  REMOTE_CONTROL_PATH,
  VMAOS_DEMO_PATH,
  VMAOS_GROUP_DEMO_PATH,
} from '#/constants/auth';
import { BasicLayout } from '#/layouts';

const AuthPageLayout = () => import('#/layouts/auth.vue');
const TaskRunningLogView = () => import('#/views/task-running-log.vue');
const ViewFileView = () => import('#/views/view-file.vue');
const RemoteControlView = () => import('#/views/remote-control/index.vue');

const defaultHomePath = preferences.app.defaultHomePath;

/** 基本路由 */
const coreRoutes: RouteRecordRaw[] = [
  // defaultHomePath 为 '/' 时不可 redirect 到自身，否则 router.resolve 栈溢出
  ...(defaultHomePath && defaultHomePath !== '/'
    ? [
        {
          path: '/',
          name: 'Root',
          redirect: defaultHomePath,
        } satisfies RouteRecordRaw,
      ]
    : []),
  {
    component: AuthPageLayout,
    meta: {
      hideInTab: true,
      title: 'Authentication',
    },
    name: 'Authentication',
    path: APP_LOGIN_PATH,
    children: [
      {
        name: 'Login',
        path: '',
        component: () => import('#/views/_core/authentication/login.vue'),
        meta: {
          title: $t('common.login'),
        },
      },
    ],
  },
  {
    path: CLOUD_CALLBACK_PATH,
    name: 'CloudCallback',
    component: () => import('#/views/_core/authentication/cloud-callback.vue'),
    meta: { hideInMenu: true, hideInTab: true, title: 'Login' },
  },
  {
    path: NO_ACCESS_PATH,
    name: 'NoAccess',
    component: () => import('#/views/_core/fallback/no-access.vue'),
    meta: { hideInMenu: true, hideInTab: true, title: '没有菜单权限' },
  },
  { path: '/auth/login', redirect: APP_LOGIN_PATH },
  { path: '/auth', redirect: APP_LOGIN_PATH },
  {
    path: '/viewFile',
    name: 'ViewFile',
    component: ViewFileView,
    meta: { title: 'viewFile.title' },
  },
  {
    path: '/tasklog',
    name: 'Tasklog',
    component: TaskRunningLogView,
    meta: { title: 'task.runningLogTitle', hideInMenu: true },
  },
  {
    path: REMOTE_CONTROL_PATH,
    name: 'RemoteControl',
    component: RemoteControlView,
    meta: { title: '项目遥控器', hideInMenu: true },
  },
  {
    path: VMAOS_DEMO_PATH,
    name: 'VmaosDemo',
    component: () => import('#/views/VmaosDemo/index.vue'),
    meta: { title: 'VMAOS WebRTC 投屏验证', hideInMenu: true },
  },
  {
    path: VMAOS_GROUP_DEMO_PATH,
    name: 'VmaosGroupDemo',
    component: () => import('#/views/VmaosGroupDemo/index.vue'),
    meta: { title: 'VMAOS WebRTC 群控验证', hideInMenu: true },
  },
  // AI 异常处理已独立为后台顶级菜单（/platform/aiIncident），旧地址保留跳转。
  { path: '/platform/applicationSystem/aiIncident', redirect: '/platform/aiIncident' },
  // 云手机已并入 platform（现为「设备录入 → 真机 / 云机 / 盒子」）。旧地址保留跳转，避免书签失效。
  { path: '/cloud-phone/arm', redirect: '/platform/deviceEntry/box' },
  { path: '/platform/cloudPhone/arm', redirect: '/platform/deviceEntry/box' },
  {
    path: '/cloud-phone/arm/node',
    redirect: (to) => ({ path: '/platform/deviceEntry/node', query: to.query }),
  },
  {
    path: '/platform/cloudPhone/node',
    redirect: (to) => ({ path: '/platform/deviceEntry/node', query: to.query }),
  },
  // 节点信息：从「盒子 / 云机」列表里进入，不出现在菜单里；归属 platform，侧栏仍高亮「盒子」
  {
    path: '/platform/deviceEntry/node',
    component: BasicLayout,
    meta: { appId: 15, hideInMenu: true, title: '节点信息' },
    children: [
      {
        path: '',
        name: 'DeviceEntryNode',
        component: () => import('#/views/CloudPhone/ArmNode/index.vue'),
        meta: {
          activePath: '/platform/deviceEntry/box',
          appId: 15,
          hideInMenu: true,
          keepAlive: false,
          title: '节点信息',
        },
      },
    ],
  },
  {
    path: '/Task/detail/:taskId',
    component: BasicLayout,
    meta: { title: 'task.executionDetail', hideInMenu: true },
    children: [
      {
        path: '',
        name: 'TaskExecutionDetail',
        component: () => import('#/views/Task/index.vue'),
        props: { taskDetail: true },
        meta: { title: 'task.executionDetail', hideInMenu: true, keepAlive: false },
      },
    ],
  },
  {
    path: '/WCM/template/detail/:id?',
    component: BasicLayout,
    meta: { title: 'wcm.templateDetail', hideInMenu: true },
    children: [
      {
        path: '',
        name: 'WCMTemplateDetail',
        component: () => import('#/views/WCM/template/flow/createFlow.vue'),
        meta: {
          title: 'wcm.templateDetail',
          hideInMenu: true,
          /** 画布含全局 X6 注册与固定 dom id，多 Tab 缓存会叠多个实例导致拖一次出多个节点 */
          keepAlive: false,
        },
      },
    ],
  },
];

export { coreRoutes };
