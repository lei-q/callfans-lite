<script lang="ts" setup>
/**
 * Lite 登录页：只用平台账号（C 端）。
 * - 登录：跳到平台登录页（授权码 + PKCE），Lite 不接触密码；
 * - 注册 / 忘记密码：在本页完成（验证码 + 密码），由本机后端转发到平台。
 */
import { onBeforeUnmount, onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { ElMessage } from 'element-plus';

import { useAuthStore } from '#/store';
import {
  cloudDocumentsApi,
  cloudErrorText,
  cloudExchangeApi,
  cloudForgotApi,
  cloudIdentityApi,
  cloudLoginApi,
  cloudPendingApi,
  cloudRegisterCompleteApi,
  cloudRegisterStartApi,
  cloudResetApi,
  cloudStartApi,
  type CloudRealm,
  passwordProblem,
} from '#/api/core/cloud-auth';

defineOptions({ name: 'Login' });

type Mode = 'forgot' | 'home' | 'register';
const mode = ref<Mode>('home');
const route = useRoute();
const router = useRouter();

const authStore = useAuthStore();
const busy = ref(false);
const loginPassword = ref('');
const loginConsent = ref(false);
/** 账号类型：个人（C 端）/ 企业（B2B 租户）。本机不锁定类型，登录哪个账号就切到哪个 */
const realm = ref<CloudRealm>('consumer');
/** 本机上次登录/绑定过的账号（只用于提示和预填，不锁定：随时可以用另一个类型的账号登录） */
const boundAccount = ref('');
const boundRealm = ref<CloudRealm | ''>('');
/** 二次验证（MFA）步骤：后端返回会话号后，等用户输入验证码 */
const otpSession = ref('');
const otpCode = ref('');

// ---- 注册 / 找回共用的两步状态
const step = ref<1 | 2>(1);
const identifier = ref('');
const code = ref('');
const password = ref('');
const password2 = ref('');
const nickName = ref('');
const accepted = ref(false);
const docs = ref<{ privacyVersion: string; termsVersion: string } | null>(null);
const challengeId = ref('');
const maskedTo = ref('');
const cooldown = ref(0);
let timer: ReturnType<typeof setInterval> | undefined;
/** 正在等浏览器里登录完成（桌面外壳把平台登录页交给系统浏览器，回调落在浏览器里，靠轮询拿结果） */
const browserWaiting = ref(false);
let pollTimer: ReturnType<typeof setInterval> | undefined;

/** 「记住账号」：只记手机号/邮箱和账号类型，密码永远不会写进本地存储 */
const REMEMBER_KEY = 'callfans.lite.login.remember';
const rememberAccount = ref(true);

function loadRemembered(): null | { identifier: string; realm: CloudRealm } {
  try {
    const raw = JSON.parse(localStorage.getItem(REMEMBER_KEY) || 'null');
    if (raw && typeof raw.identifier === 'string' && raw.identifier) {
      return { identifier: raw.identifier, realm: raw.realm === 'business' ? 'business' : 'consumer' };
    }
  } catch {
    /* 存储不可用就当没记住 */
  }
  return null;
}

/** 登录成功后写入（取消勾选则清除）；只存账号，不存密码 */
function saveRemembered() {
  try {
    if (!rememberAccount.value) {
      localStorage.removeItem(REMEMBER_KEY);
      return;
    }
    const id = identifier.value.trim();
    if (!id) return;
    localStorage.setItem(REMEMBER_KEY, JSON.stringify({ identifier: id, realm: realm.value }));
  } catch {
    /* 存储不可用就算了 */
  }
}

/** 取消勾选时立刻删掉已记住的账号，不等下次登录 */
function onRememberChange(value: boolean | number | string) {
  if (value) return;
  try {
    localStorage.removeItem(REMEMBER_KEY);
  } catch {
    /* 存储不可用就算了 */
  }
}

function startCooldown(sec: number) {
  cooldown.value = Math.max(sec, 60); // 未知账号会回 0，界面统一按 60 秒，避免暴露账号是否存在
  clearInterval(timer);
  timer = setInterval(() => {
    cooldown.value -= 1;
    if (cooldown.value <= 0) clearInterval(timer);
  }, 1000);
}

function resetForm(next: Mode) {
  mode.value = next;
  step.value = 1;
  code.value = '';
  password.value = '';
  password2.value = '';
  challengeId.value = '';
  maskedTo.value = '';
  accepted.value = false;
  clearInterval(timer);
  cooldown.value = 0;
}

onMounted(async () => {
  // 先填上次登录的账号；账号类型以记住的为准，没记住过才按本机上次用的类型预填。
  // 本机不再锁定账号：个人、企业账号可以随时切换，登录哪个就用哪个。
  const remembered = loadRemembered();
  if (remembered) {
    identifier.value = remembered.identifier;
    realm.value = remembered.realm;
    rememberAccount.value = true;
  }
  const err = route.query.cloudError;
  if (err) {
    ElMessage.error(String(err));
    router.replace({ path: route.path });
  }
  const r = await cloudIdentityApi();
  if (r.ok && r.data?.bound) {
    if (r.data.realm) {
      if (!remembered) realm.value = r.data.realm;
      boundRealm.value = r.data.realm;
      boundAccount.value = r.data.account || '';
    }
  }
});
onBeforeUnmount(() => {
  clearInterval(timer);
  stopBrowserPoll();
});

/** 登录成功：带着本机会话令牌走原有的登录收尾（取用户信息、菜单、跳首页） */
async function finishLogin(token: string) {
  saveRemembered(); // 账号已在平台验证通过，可以放心记住（密码不记）
  loginPassword.value = '';
  otpCode.value = '';
  otpSession.value = '';
  try {
    await authStore.authLogin({ accessToken: token });
  } catch {
    ElMessage.error('登录失败，请重试');
  }
}

/** 应用内账号密码登录：本机后端代为走完平台授权流程，这里直接拿到本机会话 */
async function passwordLogin() {
  if (!identifier.value.trim() || !loginPassword.value) return ElMessage.warning('请输入账号和密码');
  if (!loginConsent.value) return ElMessage.warning('请先勾选并同意服务条款和隐私政策');
  busy.value = true;
  const r = await cloudLoginApi({ realm: realm.value, username: identifier.value.trim(), password: loginPassword.value, consent: true });
  busy.value = false;
  if (r.data?.step === 'otp' && r.data.session) {
    otpSession.value = r.data.session;
    otpCode.value = '';
    return;
  }
  if (!r.ok || !r.data?.token) {
    loginPassword.value = '';
    return ElMessage.error(r.data && (r.data as any).msg ? String((r.data as any).msg) : cloudErrorText(r));
  }
  await finishLogin(r.data.token);
}

/** 二次验证：提交验证码（输错可重试，会话 5 分钟内有效） */
async function submitOtp() {
  if (!/^\d{6,8}$/.test(otpCode.value.replace(/\s/g, ''))) return ElMessage.warning('请输入验证码（6 位数字）');
  busy.value = true;
  const r = await cloudLoginApi({ realm: realm.value, session: otpSession.value, otp: otpCode.value });
  busy.value = false;
  if (r.data?.step === 'otp') {
    otpCode.value = '';
    return ElMessage.error(String(r.data.msg || '验证码不正确，请重试'));
  }
  if (!r.ok || !r.data?.token) {
    otpSession.value = '';
    loginPassword.value = '';
    return ElMessage.error(r.data && (r.data as any).msg ? String((r.data as any).msg) : cloudErrorText(r));
  }
  await finishLogin(r.data.token);
}

/**
 * 备用：跳到平台登录页登录（账号需要额外验证时用）。
 * 桌面外壳会把这个非本机地址的跳转交给系统浏览器，回调 http://127.0.0.1:<端口>/auth/cloud/callback
 * 就落在浏览器里——那个页面跟应用窗口不是同一个页面，跳回去也通知不到应用。
 * 所以后端把结果留在 /auth/cloud/pending，这里轮询领取，拿到了再换本机会话。
 */
async function browserLogin() {
  busy.value = true;
  const r = await cloudStartApi(realm.value, identifier.value.trim(), 'browser');
  busy.value = false;
  if (!r.ok || !r.data?.url) return ElMessage.error(cloudErrorText(r));
  saveRemembered(); // 去浏览器登录前先记住账号，回来时登录页能自动填好
  window.open(r.data.url, '_blank', 'noopener');
  startBrowserPoll();
}

function stopBrowserPoll() {
  browserWaiting.value = false;
  clearInterval(pollTimer);
}

function startBrowserPoll() {
  stopBrowserPoll();
  browserWaiting.value = true;
  const deadline = Date.now() + 5 * 60_000;
  pollTimer = setInterval(async () => {
    if (Date.now() > deadline) {
      stopBrowserPoll();
      ElMessage.warning('浏览器登录超时，请重试');
      return;
    }
    const p = await cloudPendingApi();
    if (!p.ok) return;   // 本机服务偶发抖动：下一轮再试
    if (p.data?.error) {
      stopBrowserPoll();
      ElMessage.error(String(p.data.error));
      return;
    }
    if (!p.data?.ticket) return;
    stopBrowserPoll();
    const ex = await cloudExchangeApi(p.data.ticket);
    if (!ex.ok || !ex.data?.token) {
      ElMessage.error(ex.data && (ex.data as any).msg ? String((ex.data as any).msg) : cloudErrorText(ex));
      return;
    }
    await finishLogin(ex.data.token);
  }, 1500);
}

async function openRegister() {
  resetForm('register');
  const r = await cloudDocumentsApi();
  if (r.ok) docs.value = r.data;
  else ElMessage.error(cloudErrorText(r));
}

async function sendRegisterCode() {
  if (!identifier.value.trim()) return ElMessage.warning('请输入手机号或邮箱');
  if (!docs.value) return ElMessage.error('条款版本获取失败，请检查网络后重试');
  if (!accepted.value) return ElMessage.warning('请先勾选并同意服务条款和隐私政策');
  busy.value = true;
  const r = await cloudRegisterStartApi({
    identifier: identifier.value.trim(),
    acceptedTerms: true,
    termsVersion: docs.value.termsVersion,
    privacyVersion: docs.value.privacyVersion,
  });
  busy.value = false;
  if (!r.ok) {
    if (r.status === 409 && /版本|刷新/.test(r.message)) {
      const d = await cloudDocumentsApi();
      if (d.ok) docs.value = d.data;
    }
    return ElMessage.error(cloudErrorText(r));
  }
  challengeId.value = r.data.challengeId;
  maskedTo.value = r.data.maskedIdentifier || '';
  startCooldown(Number(r.data.resendAfterSeconds || 0));
  step.value = 2;
}

async function completeRegister() {
  if (!/^\d{6}$/.test(code.value.trim())) return ElMessage.warning('请输入 6 位验证码');
  const bad = passwordProblem(password.value);
  if (bad) return ElMessage.warning(bad);
  if (password.value !== password2.value) return ElMessage.warning('两次输入的密码不一致');
  if (!docs.value) return;
  busy.value = true;
  const r = await cloudRegisterCompleteApi({
    challengeId: challengeId.value,
    identifier: identifier.value.trim(),
    code: code.value.trim(),
    password: password.value,
    displayName: nickName.value.trim() || undefined,
    consents: {
      accepted: true,
      marketing: false,
      privacyVersion: docs.value.privacyVersion,
      termsVersion: docs.value.termsVersion,
    },
  });
  busy.value = false;
  if (!r.ok) return ElMessage.error(cloudErrorText(r));
  ElMessage.success('注册成功，请登录');
  const keep = identifier.value;
  resetForm('home');
  identifier.value = keep;
}

async function sendForgotCode() {
  if (!identifier.value.trim()) return ElMessage.warning('请输入注册时用的手机号或邮箱');
  busy.value = true;
  const r = await cloudForgotApi(identifier.value.trim());
  busy.value = false;
  if (!r.ok) return ElMessage.error(cloudErrorText(r));
  challengeId.value = r.data?.challengeId || '';
  startCooldown(Number(r.data?.resendAfterSeconds || 0));
  step.value = 2;
  ElMessage.success('如果该账号存在，验证码已发送');
}

async function resetPassword() {
  if (!/^\d{6}$/.test(code.value.trim())) return ElMessage.warning('请输入 6 位验证码');
  const bad = passwordProblem(password.value);
  if (bad) return ElMessage.warning(bad);
  if (password.value !== password2.value) return ElMessage.warning('两次输入的密码不一致');
  busy.value = true;
  const r = await cloudResetApi({
    challengeId: challengeId.value,
    identifier: identifier.value.trim(),
    code: code.value.trim(),
    newPassword: password.value,
  });
  busy.value = false;
  if (!r.ok) return ElMessage.error(cloudErrorText(r));
  ElMessage.success('密码已重置，所有设备已登出，请用新密码登录');
  const keep = identifier.value;
  resetForm('home');
  identifier.value = keep;
}
</script>

<template>
  <div class="cloud-login">
    <!-- 登录 -->
    <template v-if="mode === 'home'">
      <h2 class="cloud-login__title">欢迎回来 👋</h2>
      <template v-if="otpSession">
        <p class="cloud-login__sub">该账号已开启二次验证，请输入验证器（Authenticator）里的 6 位验证码</p>
        <el-input v-model="otpCode" size="large" maxlength="8" placeholder="6 位验证码" autofocus @keyup.enter="submitOtp" />
        <el-button class="cloud-login__go" type="primary" size="large" :loading="busy" @click="submitOtp">验证并登录</el-button>
        <el-button link @click="otpSession = ''">返回</el-button>
      </template>
      <template v-else>
        <p class="cloud-login__sub">请输入平台账号信息，开始管理您的设备和任务</p>
        <el-radio-group v-model="realm" class="cloud-login__realm" @change="identifier = ''">
          <el-radio-button value="consumer">个人账号</el-radio-button>
          <el-radio-button value="business">企业账号</el-radio-button>
        </el-radio-group>
        <p v-if="boundAccount" class="cloud-login__hint">
          上次登录：{{ boundAccount }}（{{ boundRealm === 'business' ? '企业账号' : '个人账号' }}）。
          可直接用其他账号登录，登录后即切换到新账号。
        </p>
        <el-input
          v-model="identifier"
          size="large"
          :placeholder="realm === 'business' ? '登录名@企业标识，或邮箱' : '手机号或邮箱'"
          clearable
          autocomplete="username"
          @keyup.enter="passwordLogin"
        />
        <el-input
          v-model="loginPassword"
          size="large"
          type="password"
          show-password
          placeholder="密码"
          autocomplete="current-password"
          @keyup.enter="passwordLogin"
        />
        <el-checkbox v-model="rememberAccount" class="cloud-login__terms" @change="onRememberChange">记住账号，下次打开自动填好</el-checkbox>
        <el-checkbox v-model="loginConsent" class="cloud-login__terms">我已阅读并同意服务条款和隐私政策</el-checkbox>
        <el-button class="cloud-login__go" type="primary" size="large" :loading="busy" @click="passwordLogin">登录</el-button>
      </template>
      <div class="cloud-login__links">
        <template v-if="realm === 'consumer'">
          <el-button link type="primary" @click="openRegister">注册账号</el-button>
          <el-button link type="primary" @click="resetForm('forgot')">忘记密码</el-button>
        </template>
        <span v-else class="cloud-login__hint">企业账号由租户管理员创建，忘记密码请联系管理员重置</span>
        <el-button link :disabled="browserWaiting" @click="browserLogin">用浏览器登录</el-button>
      </div>
      <div v-if="browserWaiting" class="cloud-login__wait">
        <span>已在浏览器打开平台登录页，登录完成后这里会自动完成登录…</span>
        <el-button link @click="stopBrowserPoll">取消</el-button>
      </div>
    </template>

    <!-- 注册 -->
    <template v-else-if="mode === 'register'">
      <h2 class="cloud-login__title">注册平台账号</h2>
      <template v-if="step === 1">
        <p class="cloud-login__sub">输入手机号或邮箱，我们会发送 6 位验证码</p>
        <el-input v-model="identifier" size="large" placeholder="手机号或邮箱" clearable @keyup.enter="sendRegisterCode" />
        <el-checkbox v-model="accepted" class="cloud-login__terms">我已阅读并同意服务条款和隐私政策</el-checkbox>
        <el-button class="cloud-login__go" type="primary" size="large" :loading="busy" @click="sendRegisterCode">发送验证码</el-button>
      </template>
      <template v-else>
        <p class="cloud-login__sub">验证码已发送至 {{ maskedTo || identifier }}，5 分钟内有效</p>
        <el-input v-model="code" size="large" maxlength="6" placeholder="6 位验证码" />
        <el-input v-model="nickName" size="large" maxlength="30" placeholder="昵称（可选）" />
        <el-input v-model="password" size="large" type="password" show-password placeholder="密码（10 位以上，含大小写字母、数字和符号）" />
        <el-input v-model="password2" size="large" type="password" show-password placeholder="再次输入密码" @keyup.enter="completeRegister" />
        <el-button class="cloud-login__go" type="primary" size="large" :loading="busy" @click="completeRegister">完成注册</el-button>
        <el-button link :disabled="cooldown > 0" @click="sendRegisterCode">
          {{ cooldown > 0 ? `${cooldown} 秒后可重新发送` : '重新发送验证码' }}
        </el-button>
      </template>
      <el-button link @click="resetForm('home')">返回登录</el-button>
    </template>

    <!-- 找回密码 -->
    <template v-else>
      <h2 class="cloud-login__title">找回密码</h2>
      <template v-if="step === 1">
        <p class="cloud-login__sub">输入注册时用的手机号或邮箱</p>
        <el-input v-model="identifier" size="large" placeholder="手机号或邮箱" clearable @keyup.enter="sendForgotCode" />
        <el-button class="cloud-login__go" type="primary" size="large" :loading="busy" @click="sendForgotCode">发送验证码</el-button>
      </template>
      <template v-else>
        <p class="cloud-login__sub">输入收到的验证码并设置新密码</p>
        <el-input v-model="code" size="large" maxlength="6" placeholder="6 位验证码" />
        <el-input v-model="password" size="large" type="password" show-password placeholder="新密码（10 位以上，含大小写字母、数字和符号）" />
        <el-input v-model="password2" size="large" type="password" show-password placeholder="再次输入新密码" @keyup.enter="resetPassword" />
        <el-button class="cloud-login__go" type="primary" size="large" :loading="busy" @click="resetPassword">重置密码</el-button>
        <el-button link :disabled="cooldown > 0" @click="sendForgotCode">
          {{ cooldown > 0 ? `${cooldown} 秒后可重新发送` : '重新发送验证码' }}
        </el-button>
      </template>
      <el-button link @click="resetForm('home')">返回登录</el-button>
    </template>
  </div>
</template>

<style scoped>
.cloud-login {
  display: flex;
  flex-direction: column;
  gap: 14px;
  width: 100%;
  max-width: 420px;
  margin: 0 auto;
}
.cloud-login__title {
  margin: 0;
  font-size: 30px;
  font-weight: 700;
  line-height: 1.2;
}
.cloud-login__sub {
  margin: 0 0 6px;
  color: hsl(var(--muted-foreground));
  font-size: 14px;
}
.cloud-login__go {
  width: 100%;
  margin: 4px 0 0;
}
.cloud-login__hint {
  margin: 0;
  color: hsl(var(--muted-foreground));
  font-size: 12px;
}
.cloud-login__realm {
  width: 100%;
}
.cloud-login__realm :deep(.el-radio-button) {
  flex: 1;
}
.cloud-login__realm :deep(.el-radio-button__inner) {
  width: 100%;
}
.cloud-login__links {
  display: flex;
  justify-content: space-between;
}
.cloud-login__terms {
  height: auto;
  white-space: normal;
}
.cloud-login__wait {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 12px;
  border-radius: 8px;
  background: hsl(var(--primary) / 8%);
  color: hsl(var(--muted-foreground));
  font-size: 12px;
  line-height: 1.6;
}
</style>
