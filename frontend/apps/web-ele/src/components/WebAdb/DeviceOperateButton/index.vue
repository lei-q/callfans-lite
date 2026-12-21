<script setup>
import {
  ArrowLeft,
  Grid,
  Menu,
  RefreshRight,
  House,
} from '#/components/AppIcon/element-plus';

import { $t } from '@vben/locales';

const emit = defineEmits(['reconnect', 'pressKey']);

const buttons = [
  { key: 'AndroidBack', content: $t('common.back'), icon: ArrowLeft },
  { key: 'AndroidHome', content: $t('common.home'), icon: House },
  { key: 'AndroidAppSwitch', content: $t('common.multitask'), icon: Grid },
  { key: 'ContextMenu', content: $t('common.menu'), icon: Menu },
  { key: 'reconnect', content: $t('common.reconnect'), icon: RefreshRight },
];

function handlePress(e, key) {
  if (key === 'reconnect') {
    emit('reconnect');
  } else {
    emit('pressKey', { e, key });
  }
}
</script>

<template>
  <div class="device-control-bar">
    <el-tooltip
      v-for="btn in buttons"
      :key="btn.key"
      :content="btn.content"
      placement="top"
      :hide-after="0"
    >
      <div class="control-btn" @click="handlePress($event, btn.key)">
        <el-icon :size="18"><component :is="btn.icon" /></el-icon>
      </div>
    </el-tooltip>
  </div>
</template>

<style scoped lang="less">
@primary-bgc: rgb(92, 62, 92);

.device-control-bar {
  background-color: @primary-bgc;
  color: #fff;
  display: flex;
  align-items: center;
  padding: 0;
  flex-shrink: 0;
  width: 100%;
}

.control-btn {
  flex: 1;
  cursor: pointer;
  padding: 5px 0;
  text-align: center;
  font-size: 16px;
  color: #fff;
  user-select: none;
  transition: background-color 0.2s;
  display: flex;
  align-items: center;
  justify-content: center;

  &:hover {
    background-color: #40a9ff;
    color: #fff;
  }
}
</style>
