<script lang="ts" setup>
/** 登录成功但没有任何菜单：OneCloud 里还没给这个账号分配 callfans-lite 的角色。 */
import { useAuthStore } from '#/store';

defineOptions({ name: 'NoAccess' });

const authStore = useAuthStore();
</script>

<template>
  <div class="na">
    <div class="na__card">
      <h2>当前账号没有被分配菜单</h2>
      <p>登录已成功，但 OneCloud 里还没有给这个账号分配 CallFans Lite 的菜单权限，所以没有可以显示的页面。</p>
      <p class="na__hint">请联系管理员在 OneCloud 授权中心，给该账号分配 <b>callfans-lite</b> 应用下的角色，然后退出并重新登录。</p>
      <el-button type="primary" @click="authStore.logout()">退出登录</el-button>
    </div>
  </div>
</template>

<style scoped>
.na {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  background: hsl(var(--background));
}
.na__card {
  max-width: 460px;
  padding: 32px 36px;
  border-radius: 16px;
  background: hsl(var(--card, var(--background)));
  box-shadow: 0 10px 40px rgb(0 0 0 / 10%);
  text-align: center;
}
.na__card h2 {
  margin: 0 0 12px;
  font-size: 22px;
}
.na__card p {
  margin: 0 0 12px;
  color: hsl(var(--muted-foreground));
  line-height: 1.7;
}
.na__hint {
  font-size: 13px;
}
</style>
