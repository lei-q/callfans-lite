import type { Component } from 'vue';

import { defineComponent, h } from 'vue';

import AppIcon from './index.vue';

/**
 * Element Plus 图标组件兼容层
 *
 * 项目中的 `@element-plus/icons-vue` 全部替换为本模块导出的同名单组件，
 * 底层渲染统一图标库（Ant Design 风格）中的 `ui-*` 图标。
 * 未在此列出的 Element Plus 图标继续回退到官方包，避免引用缺失。
 */
export * from '@element-plus/icons-vue';

function createIcon(name: string): Component {
  return defineComponent({
    name: `AppIcon${name}`,
    inheritAttrs: false,
    setup(_, { attrs }) {
      return () => h(AppIcon, { ...attrs, name });
    },
  });
}

export const ArrowDown = createIcon('ui-chevron-down');
export const ArrowLeft = createIcon('ui-arrow-left');
export const ArrowRight = createIcon('ui-arrow-right');
export const ArrowUp = createIcon('ui-chevron-up');
export const Bell = createIcon('ui-bell');
export const Box = createIcon('ui-box');
export const CaretBottom = createIcon('ui-caret-bottom');
export const CaretRight = createIcon('ui-caret-right');
export const CaretTop = createIcon('ui-caret-top');
export const Cellphone = createIcon('ui-cellphone');
export const Check = createIcon('ui-check');
export const CircleCheckFilled = createIcon('ui-check');
export const CircleClose = createIcon('ui-circle-close');
export const CircleCloseFilled = createIcon('ui-circle-close-filled');
export const CirclePlus = createIcon('ui-circle-plus');
export const Clock = createIcon('ui-clock');
export const Close = createIcon('ui-close');
export const Cpu = createIcon('ui-cpu');
export const DArrowLeft = createIcon('ui-d-arrow-left');
export const DArrowRight = createIcon('ui-d-arrow-right');
export const Delete = createIcon('ui-delete');
export const Document = createIcon('ui-document');
export const Download = createIcon('ui-download');
export const Edit = createIcon('ui-edit');
export const EditPen = createIcon('ui-edit-pen');
export const Filter = createIcon('ui-filter');
export const Folder = createIcon('ui-folder');
export const FolderAdd = createIcon('ui-folder-add');
export const Grid = createIcon('ui-grid');
export const Hide = createIcon('ui-hide');
export const House = createIcon('ui-house');
export const InfoFilled = createIcon('ui-info-filled');
export const Loading = createIcon('ui-loading');
export const Location = createIcon('ui-location');
export const Lock = createIcon('ui-lock');
export const MagicStick = createIcon('ui-magic-stick');
export const Menu = createIcon('ui-menu');
export const Message = createIcon('ui-message');
export const Monitor = createIcon('ui-monitor');
export const MoreFilled = createIcon('ui-more-filled');
export const Notification = createIcon('ui-notification');
export const Plus = createIcon('ui-plus');
export const Promotion = createIcon('ui-promotion');
export const QuestionFilled = createIcon('ui-question-filled');
export const Rank = createIcon('ui-rank');
export const Refresh = createIcon('ui-refresh');
export const RefreshLeft = createIcon('ui-refresh-left');
export const RefreshRight = createIcon('ui-refresh-right');
export const Remove = createIcon('reduce');
export const Search = createIcon('ui-search');
export const Setting = createIcon('ui-setting');
export const Sort = createIcon('ui-sort');
export const SwitchButton = createIcon('ui-switch-button');
export const TopRight = createIcon('ui-top-right');
export const Unlock = createIcon('ui-unlock');
export const Upload = createIcon('ui-upload');
export const UploadFilled = createIcon('ui-upload-filled');
export const User = createIcon('ui-user');
export const VideoCamera = createIcon('ui-video-camera');
export const VideoPause = createIcon('ui-video-pause');
export const VideoPlay = createIcon('ui-video-play');
export const View = createIcon('ui-view');
export const WarningFilled = createIcon('ui-warning-filled');
export const ZoomIn = createIcon('ui-zoom-in');
export const ZoomOut = createIcon('ui-zoom-out');
