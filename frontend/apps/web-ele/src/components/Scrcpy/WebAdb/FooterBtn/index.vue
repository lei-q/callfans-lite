<script lang="ts" setup>
import { computed } from 'vue';
import AppIcon from '#/components/AppIcon/index.vue';

const props = withDefaults(
  defineProps<{
    /**
     * 控制条模式：
     * - adb：真机，保留全部按键（含「清后台」与「系统设置」）
     * - vmaos：云机，导航键走 SDK，清后台 / 系统设置走云机 script 接口
     */
    mode?: 'adb' | 'vmaos';
  }>(),
  { mode: 'adb' },
);

const emit = defineEmits(['pressKey']);

type FooterButton = {
  i18nKey: string;
  icon: string;
  key: string;
};

const ADB_BUTTONS: FooterButton[] = [
  { key: 'AndroidBack', i18nKey: 'common.back', icon: 'icon-back' },
  { key: 'AndroidHome', i18nKey: 'common.home', icon: 'icon-home' },
  { key: 'AndroidAppSwitch', i18nKey: 'common.task', icon: 'icon-multitask' },
  { key: 'ContextMenu', i18nKey: 'common.clear', icon: 'icon-clear-speed' },
  /** 与 social_media_web 一致：齿轮为「打开系统设置」，非重连（重连用小屏悬停刷新等） */
  { key: 'SetUp', i18nKey: 'common.settings', icon: 'icon-shezhi' },
];

/** 云机：清后台 / 系统设置均通过云机 script 接口执行，与真机按钮保持一致 */
const VMAOS_BUTTONS: FooterButton[] = [
  { key: 'AndroidBack', i18nKey: 'common.back', icon: 'icon-back' },
  { key: 'AndroidHome', i18nKey: 'common.home', icon: 'icon-home' },
  { key: 'AndroidAppSwitch', i18nKey: 'common.task', icon: 'icon-multitask' },
  { key: 'ContextMenu', i18nKey: 'common.clear', icon: 'icon-clear-speed' },
  { key: 'SetUp', i18nKey: 'common.settings', icon: 'icon-shezhi' },
];

const buttons = computed(() =>
  props.mode === 'vmaos' ? VMAOS_BUTTONS : ADB_BUTTONS,
);

function handlePress(e: MouseEvent, key: string) {
  emit('pressKey', { e, key });
}
</script>

<template>
  <div class="device-control-bar">
    <el-tooltip
      v-for="btn in buttons"
      :key="btn.key"
      :content="$t(btn.i18nKey)"
      placement="top"
      :hide-after="0"
    >
      <div class="control-btn" @click="handlePress($event, btn.key)">
        <AppIcon class="icon iconfont" :name="btn.icon" />
      </div>
    </el-tooltip>
  </div>
</template>

<style scoped lang="less">
/*
 * 背景透明：由父级「下巴」统一提供机身质感。
 * 文字/悬浮色取机身变量（.gy-drag-modal 上定义），随浅色/深色主题自动切换。
 */
.device-control-bar {
  align-items: center;
  background-color: transparent;
  color: var(--scrcpy-ink-bar, #d4d4d8);
  display: flex;
  flex-shrink: 0;
  padding: 2px 0;
  width: 100%;
}

.control-btn {
  align-items: center;
  color: var(--scrcpy-ink-bar, #d4d4d8);
  cursor: pointer;
  display: flex;
  flex: 1;
  font-size: 16px;
  justify-content: center;
  padding: 5px 0;
  text-align: center;
  transition:
    background-color 0.2s,
    color 0.2s;
  user-select: none;

  .icon {
    font-size: 16px;
  }

  &:hover {
    background-color: var(--scrcpy-hover-bg, rgb(255 255 255 / 10%));
    color: var(--scrcpy-ink-strong, #f4f4f5);
  }
}
</style>
