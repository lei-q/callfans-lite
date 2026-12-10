<script setup lang="ts">
/**
 * 直播入口（Scrcpy 大屏右上角「更多」菜单里的一行）。
 *
 * 社媒版这里直接请求公司服务器上的流媒体 API；Lite 桌面版把流媒体服务内置在本机，
 * 所以统一换成 Lite 的直播抽屉（LivePanel）：OBS 推到本机，设备从本机拉流。
 * liveBaseUrl 仅为保持调用方接口兼容，Lite 不再使用。
 */
import { computed, ref } from 'vue';

import { $t } from '@vben/locales';

import LivePanel from '#/components/LiteScreen/LivePanel.vue';

const props = withDefaults(
  defineProps<{
    device: Record<string, any>;
    liveBaseUrl?: string;
  }>(),
  { liveBaseUrl: '' },
);

const visible = ref(false);
const deviceId = computed(
  () => props.device?.deviceId ?? props.device?.id ?? '',
);
const title = computed(() =>
  String(
    props.device?.deviceAliases ??
      props.device?.deviceIp ??
      props.device?.ip ??
      props.device?.serial ??
      deviceId.value,
  ),
);
</script>

<template>
  <div class="live-manage">
    <el-tooltip :content="$t('fileManager.drawer.tooltipLive')" placement="top">
      <div class="live-trigger" @click.stop="visible = true">
        <i class="icon iconfont icon-zhiboguanli live-icon"></i>
      </div>
    </el-tooltip>
    <LivePanel
      v-if="deviceId !== ''"
      v-model="visible"
      :device-id="deviceId"
      :title="title"
    />
  </div>
</template>

<style scoped>
.live-manage {
  display: inline-flex;
  align-items: center;
}

.live-trigger {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  cursor: pointer;
}

.live-icon {
  width: 24px;
  height: 24px;
  margin: 0;
  font-size: 22px;
  object-fit: contain;
}
</style>