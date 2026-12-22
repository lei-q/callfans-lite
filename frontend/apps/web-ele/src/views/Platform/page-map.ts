import { defineAsyncComponent, defineComponent, h } from 'vue';
import { useRoute } from 'vue-router';

import { Page } from '@vben/common-ui';

/** platform 菜单 id → 页面。菜单（名称、层级、权限）来自 OneCloud 授权，这里只负责「哪个菜单显示哪个页面」。 */
const loaders: Record<number, () => Promise<any>> = {
  3022: () => import('./pages/association/Config.vue'),
  3023: () => import('./pages/asset/AccountPool.vue'),
  3024: () => import('./pages/asset/ProxyPool.vue'),
  3025: () => import('./pages/asset/ContainerPool.vue'),
  3026: () => import('./pages/application/Management.vue'),
  3027: () => import('./pages/system/GroupManage.vue'),
  3029: () => import('./pages/system/SocialAccount.vue'),
  3030: () => import('./pages/system/ProxyManage.vue'),
  3031: () => import('./pages/system/ContainerResource.vue'),
  3060: () => import('./pages/system/Feishu.vue'),
  3072: () => import('./pages/system/HighPerformance.vue'),
  3077: () => import('./pages/system/AiIncident.vue'),
  3078: () => import('./pages/system/AiSkill.vue'),
  // 设备录入：真机（USB） / 云机（开放平台同步） / 盒子（原服务器管理；页面自带 Page 容器）
  3071: () => import('#/views/DeviceEntry/Real/index.vue'),
  3073: () => import('#/views/DeviceEntry/Cloud/index.vue'),
  3074: () => import('#/views/DeviceEntry/Box/index.vue'),
};

const pending: Record<number, string> = {
  3048: '订单中心依赖外部采购服务，Lite 本机没有这部分数据和接口。',
  3050: '资源采购依赖外部采购服务，Lite 本机没有这部分数据和接口。',
};

/** 页面自己已经带 Page 容器，不再外包一层 */
const selfPaged = new Set([3071, 3073, 3074]);

/** 返回包好 Page 容器的页面组件；没有对应页面时给出说明页 */
export function platformPage(menuId: number) {
  const loader = loaders[menuId];
  if (loader && selfPaged.has(menuId)) return defineAsyncComponent(loader);
  const Inner = loader
    ? defineAsyncComponent(loader)
    : defineAsyncComponent(() => import('./pages/Pending.vue'));
  return defineComponent({
    name: `platform-page-${menuId}`,
    setup() {
      const route = useRoute();
      return () =>
        h(Page, { autoContentHeight: false }, () =>
          h(
            Inner,
            loader
              ? {}
              : {
                  name: String(route.meta?.title || ''),
                  reason: pending[menuId] || '这个页面还没有对接。',
                },
          ),
        );
    },
  });
}
