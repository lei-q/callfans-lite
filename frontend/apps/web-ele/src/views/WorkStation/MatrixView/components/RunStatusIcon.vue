<script setup lang="ts">
/**
 * 右上角运行状态图标（RUNTIME_STATUS）
 * ONLINE 在线 / OFFLINE 离线 / ERROR 异常 / STARTING 启动中
 */
import { RUNTIME_STATUS } from '../data';
import deviceAbnormal from '../svg/device-abnormal.svg?url';
import deviceOffline from '../svg/device-offline.svg?url';
import robotStarting from '../svg/robot-starting.svg?url';

withDefaults(
  defineProps<{
    /** RUNTIME_STATUS */
    status: string;
    size?: number;
  }>(),
  { size: 18 },
);

const STATUS_ICON: Record<string, string> = {
  [RUNTIME_STATUS.STARTING]: robotStarting,
  [RUNTIME_STATUS.OFFLINE]: deviceOffline,
  [RUNTIME_STATUS.ERROR]: deviceAbnormal,
};
</script>

<template>
  <span
    class="run-icon"
    :class="{ online: status === RUNTIME_STATUS.ONLINE }"
    :style="{ width: `${size}px`, height: `${size}px` }"
  >
    <svg
      v-if="status === RUNTIME_STATUS.ONLINE"
      viewBox="0 0 26 26"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      aria-hidden="true"
    >
      <path
        d="M20.0417 9.75H5.95833C5.36002 9.75 4.875 10.235 4.875 10.8333V21.6667C4.875 22.265 5.36002 22.75 5.95833 22.75H20.0417C20.64 22.75 21.125 22.265 21.125 21.6667V10.8333C21.125 10.235 20.64 9.75 20.0417 9.75Z"
        fill="currentColor"
        stroke="currentColor"
        stroke-width="1.625"
      />
      <path
        d="M9.20833 15.1667C9.80664 15.1667 10.2917 14.6816 10.2917 14.0833C10.2917 13.485 9.80664 13 9.20833 13C8.61002 13 8.125 13.485 8.125 14.0833C8.125 14.6816 8.61002 15.1667 9.20833 15.1667Z"
        fill="#fff"
      />
      <path
        d="M16.7904 15.1667C17.3887 15.1667 17.8737 14.6816 17.8737 14.0833C17.8737 13.485 17.3887 13 16.7904 13C16.1921 13 15.707 13.485 15.707 14.0833C15.707 14.6816 16.1921 15.1667 16.7904 15.1667Z"
        fill="#fff"
      />
      <path
        d="M10.8333 17.333C10.235 17.333 9.75 17.818 9.75 18.4163C9.75 19.0147 10.235 19.4997 10.8333 19.4997V17.333ZM15.1667 19.4997C15.765 19.4997 16.25 19.0147 16.25 18.4163C16.25 17.818 15.765 17.333 15.1667 17.333V19.4997ZM10.8333 19.4997H15.1667V17.333H10.8333V19.4997Z"
        fill="#fff"
      />
      <path
        d="M13 5.41699V9.75033"
        stroke="currentColor"
        stroke-width="1.625"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
      <path
        d="M2.16797 14.083V18.4163"
        stroke="currentColor"
        stroke-width="1.625"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
      <path
        d="M23.832 14.083V18.4163"
        stroke="currentColor"
        stroke-width="1.625"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
      <path
        d="M13.0013 5.41667C13.5996 5.41667 14.0846 4.93164 14.0846 4.33333C14.0846 3.73502 13.5996 3.25 13.0013 3.25C12.403 3.25 11.918 3.73502 11.918 4.33333C11.918 4.93164 12.403 5.41667 13.0013 5.41667Z"
        stroke="currentColor"
        stroke-width="1.625"
      />
    </svg>
    <img
      v-else-if="STATUS_ICON[status]"
      :src="STATUS_ICON[status]"
      alt=""
      draggable="false"
    />
  </span>
</template>

<style lang="scss" scoped>
.run-icon {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;

  &.online {
    color: #009938;
  }

  svg,
  img {
    display: block;
    width: 100%;
    height: 100%;
  }
}
</style>
