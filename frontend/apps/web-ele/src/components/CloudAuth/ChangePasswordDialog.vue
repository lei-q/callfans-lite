<script lang="ts" setup>
/** 修改平台账号密码：平台没有「凭旧密码改密」的 C 端接口，所以走验证码流程（验证码发到注册时的手机/邮箱）。改完所有设备登出，需重新登录。 */
import { onBeforeUnmount, ref, watch } from 'vue';

import { ElMessage } from 'element-plus';

import { cloudErrorText, cloudForgotSelfApi, cloudIdentityApi, cloudResetSelfApi, passwordProblem } from '#/api/core/cloud-auth';
import { useAuthStore } from '#/store';

const visible = defineModel<boolean>({ default: false });
const authStore = useAuthStore();

const busy = ref(false);
const business = ref(false);
const sent = ref(false);
const challengeId = ref('');
const code = ref('');
const password = ref('');
const password2 = ref('');
const cooldown = ref(0);
let timer: ReturnType<typeof setInterval> | undefined;

watch(visible, async (v) => {
  if (v) {
    const idn = await cloudIdentityApi();
    business.value = !!(idn.ok && idn.data?.realm === 'business');
    sent.value = false;
    code.value = password.value = password2.value = challengeId.value = '';
    cooldown.value = 0;
    clearInterval(timer);
  }
});
onBeforeUnmount(() => clearInterval(timer));

async function send() {
  busy.value = true;
  const r = await cloudForgotSelfApi();
  busy.value = false;
  if (!r.ok) return ElMessage.error(cloudErrorText(r));
  challengeId.value = r.data?.challengeId || '';
  sent.value = true;
  cooldown.value = Math.max(Number(r.data?.resendAfterSeconds || 0), 60);
  clearInterval(timer);
  timer = setInterval(() => {
    cooldown.value -= 1;
    if (cooldown.value <= 0) clearInterval(timer);
  }, 1000);
  ElMessage.success('验证码已发送到您注册时的手机号或邮箱');
}

async function submit() {
  if (!/^\d{6}$/.test(code.value.trim())) return ElMessage.warning('请输入 6 位验证码');
  const bad = passwordProblem(password.value);
  if (bad) return ElMessage.warning(bad);
  if (password.value !== password2.value) return ElMessage.warning('两次输入的密码不一致');
  busy.value = true;
  const r = await cloudResetSelfApi({ challengeId: challengeId.value, code: code.value.trim(), newPassword: password.value });
  busy.value = false;
  if (!r.ok) return ElMessage.error(cloudErrorText(r));
  ElMessage.success('密码已修改，请用新密码重新登录');
  visible.value = false;
  await authStore.logout();
}
</script>

<template>
  <el-dialog v-model="visible" title="修改密码" width="420px" append-to-body destroy-on-close>
    <template v-if="business">
      <p class="cpd__tip">企业账号的密码在企业控制台里修改（登录后在个人设置中改密），或联系租户管理员重置。</p>
      <el-button type="primary" tag="a" href="https://console.callfansai.com/tenant/" target="_blank">打开企业控制台</el-button>
    </template>
    <template v-else>
    <p class="cpd__tip">修改的是平台账号的密码。我们会向您注册时的手机号或邮箱发送验证码；修改成功后所有设备会登出，需要重新登录。</p>
    <template v-if="!sent">
      <el-button type="primary" :loading="busy" @click="send">发送验证码</el-button>
    </template>
    <template v-else>
      <div class="cpd__form">
        <el-input v-model="code" maxlength="6" placeholder="6 位验证码" />
        <el-input v-model="password" type="password" show-password placeholder="新密码（10 位以上，含大小写字母、数字和符号）" />
        <el-input v-model="password2" type="password" show-password placeholder="再次输入新密码" @keyup.enter="submit" />
        <div class="cpd__acts">
          <el-button link :disabled="cooldown > 0" @click="send">{{ cooldown > 0 ? `${cooldown} 秒后可重新发送` : '重新发送验证码' }}</el-button>
          <el-button type="primary" :loading="busy" @click="submit">确认修改</el-button>
        </div>
      </div>
    </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.cpd__tip {
  margin: 0 0 14px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.6;
}
.cpd__form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.cpd__acts {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
</style>
