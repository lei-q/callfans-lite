<script lang="ts" setup>
/** 底部状态栏（应用壳风格）：后端连通、网络、当前用户。占用布局里为页脚预留的位置，经典风格下不显示。 */
import { onBeforeUnmount, onMounted, ref } from 'vue';

import { useUserStore } from '@vben/stores';

const userStore = useUserStore();
const backendOk = ref(true);
const online = ref(typeof navigator === 'undefined' ? true : navigator.onLine);
let timer: ReturnType<typeof setInterval> | undefined;

async function ping() {
  try {
    const ctl = new AbortController();
    const t = setTimeout(() => ctl.abort(), 4000);
    const r = await fetch('/', { method: 'HEAD', cache: 'no-store', signal: ctl.signal });
    clearTimeout(t);
    backendOk.value = r.ok;
  } catch {
    backendOk.value = false;
  }
}
const setOnline = () => { online.value = navigator.onLine; };

onMounted(() => {
  void ping();
  timer = setInterval(ping, 15_000);
  window.addEventListener('online', setOnline);
  window.addEventListener('offline', setOnline);
});
onBeforeUnmount(() => {
  if (timer) clearInterval(timer);
  window.removeEventListener('online', setOnline);
  window.removeEventListener('offline', setOnline);
});
</script>

<template>
  <div class="app-status" role="status">
    <span class="app-status__item">
      <i :class="['app-status__dot', backendOk ? '' : 'is-bad']"></i>
      后端{{ backendOk ? '运行中' : '无法连接' }}
    </span>
    <span class="app-status__item">
      <i :class="['app-status__dot', online ? '' : 'is-warn']"></i>
      网络{{ online ? '正常' : '已断开' }}
    </span>
    <span class="app-status__sp"></span>
    <span v-if="userStore.userInfo?.realName" class="app-status__item">{{ userStore.userInfo.realName }}</span>
  </div>
</template>

<style scoped>
.app-status { display: none; }
</style>
