<script lang="ts" setup>
/** 平台登录完成后浏览器跳回这里：用一次性票据换本机会话，再走原有的登录收尾（取用户信息、菜单、跳首页）。 */
import { onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { ElMessage } from 'element-plus';

import { cloudErrorText, cloudExchangeApi } from '#/api/core/cloud-auth';
import { APP_LOGIN_PATH } from '#/constants/auth';
import { useAuthStore } from '#/store';

defineOptions({ name: 'CloudCallback' });

const route = useRoute();
const router = useRouter();
const authStore = useAuthStore();
const text = ref('正在登录…');

onMounted(async () => {
  const ticket = String(route.query.ticket || '');
  const fail = async (msg: string) => {
    ElMessage.error(msg);
    await router.replace({ path: APP_LOGIN_PATH });
  };
  if (!ticket) return fail('登录凭证缺失，请重新登录');
  const r = await cloudExchangeApi(ticket);
  if (!r.ok || !r.data?.token) return fail(r.data && (r.data as any).msg ? String((r.data as any).msg) : cloudErrorText(r));
  try {
    await authStore.authLogin({ accessToken: r.data.token });
  } catch {
    await fail('登录失败，请重试');
  }
});
</script>

<template>
  <div class="cloud-callback">{{ text }}</div>
</template>

<style scoped>
.cloud-callback {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 100vh;
  color: hsl(var(--muted-foreground));
}
</style>
