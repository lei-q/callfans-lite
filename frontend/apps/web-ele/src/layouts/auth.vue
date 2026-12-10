<script lang="ts" setup>
/**
 * 登录页外壳：只放品牌和应用名。
 * - 桌面端是隐藏标题栏的窗口（macOS 左上角是系统红绿灯），logo 要往右让开，
 *   否则会和红绿灯叠在一起。
 * - 不显示 vben 自带工具栏（主题色 / 布局 / 深色）：登录页用不到，那些设置登录后在系统里调；
 *   桌面端右上角也应该留给窗口本身。
 */
import { AuthPageLayout } from '@vben/layouts';

import logo from '#/assets/image/svg/callfans_icon.svg';

/** macOS 无边框窗口：红绿灯占 16~70px，logo 从 76px 开始，和窗口按钮之间留 6px */
const logoOffset =
  (window as any).callfansDesktop?.platform === 'darwin' ? 60 : 0;
</script>

<template>
  <AuthPageLayout
    app-name="CallFans Lite"
    :copyright="false"
    :logo="logo"
    :page-description="$t('authentication.pageDesc')"
    :toolbar="false"
    page-title=""
  >
    <!-- 品牌区改用插槽：vben 默认那块没有 class，没法给 macOS 红绿灯让位 -->
    <template #logo>
      <div
        class="auth-brand absolute left-0 top-0 z-10 flex"
        :style="{ paddingLeft: `${logoOffset}px` }"
      >
        <div class="text-foreground ml-4 mt-4 flex items-center">
          <img alt="CallFans Lite" :src="logo" class="mr-2" width="42" />
          <p class="m-0 text-xl font-medium">CallFans Lite</p>
        </div>
      </div>
    </template>
  </AuthPageLayout>
</template>
