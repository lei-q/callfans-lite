<script setup lang="ts">
import { computed } from 'vue';

import { $t } from '@vben/locales';

const props = withDefaults(
  defineProps<{
    /** 主控高亮，从控弱化；形状统一表达“云机” */
    clickable?: boolean;
    /** 切换主控进行中：置灰并拦截点击，避免重复取票 */
    disabled?: boolean;
    role: 'follower' | 'primary';
  }>(),
  { clickable: false, disabled: false },
);

const emit = defineEmits<{ click: [] }>();

const activatable = computed(
  () => props.clickable && !props.disabled && props.role === 'follower',
);

function handleClick() {
  if (!activatable.value) return;
  emit('click');
}
</script>

<template>
  <el-tooltip
    :content="
      disabled
        ? $t('scrcpy.groupSwitching')
        : role === 'primary'
          ? $t('scrcpy.groupPrimary')
          : $t('scrcpy.setAsPrimary')
    "
    placement="top"
  >
    <span
      class="group-role-icon"
      :class="[
        `is-${role}`,
        { 'is-clickable': activatable, 'is-disabled': disabled },
      ]"
      @click.stop="handleClick"
    >
      <svg aria-hidden="true" viewBox="0 0 24 24">
        <path
          d="M7 18.5h10.2a4.3 4.3 0 0 0 .7-8.54A6.2 6.2 0 0 0 6.2 9.4 4.6 4.6 0 0 0 7 18.5Z"
          :fill="role === 'primary' ? 'currentColor' : 'none'"
          stroke="currentColor"
          stroke-linejoin="round"
          stroke-width="1.6"
        />
      </svg>
    </span>
  </el-tooltip>
</template>

<style scoped>
.group-role-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 14px;
  height: 14px;

  &.is-primary {
    color: #4f8cff;
  }

  &.is-follower {
    color: #9aa3b2;
  }

  &.is-disabled {
    cursor: not-allowed;
    opacity: 0.5;
  }

  &.is-clickable {
    cursor: pointer;
    transition: color 0.2s ease;

    &:hover {
      color: #4f8cff;
    }
  }

  svg {
    width: 14px;
    height: 14px;
  }
}
</style>
