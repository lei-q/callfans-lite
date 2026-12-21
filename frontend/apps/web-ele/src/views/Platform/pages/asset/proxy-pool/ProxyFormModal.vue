<script lang="ts" setup>
import { ref, watch } from 'vue';

import { ElMessage } from 'element-plus';

import {
  addAssetProxyApi,
  getAssetDeviceListApi,
  recognizeAssetProxyApi,
} from '#/api/core/platform-asset';
import { fetchEnumOptions, type EnumOption } from '../enum-options';

const props = defineProps<{ modelValue: boolean }>();
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void;
  (e: 'success'): void;
}>();

const empty = () => ({
  agreement: '',
  area: '',
  expirationTime: '',
  ip: '',
  networkLink: '',
  networkStatus: 'LEISURE',
  password: '',
  phoneIds: [] as string[],
  proxyLinkIp: '',
  proxyLinkPort: '' as number | string,
  smart: '',
  username: '',
});
const form = ref(empty());
const PROTOCOL_FALLBACK: EnumOption[] = [
  { label: 'HTTP', value: 'HTTP' },
  { label: 'SOCKS5', value: 'SOCKS5' },
  { label: 'VMESS', value: 'VMESS' },
];
const agreementOptions = ref<EnumOption[]>(PROTOCOL_FALLBACK);

async function loadAgreementOptions() {
  agreementOptions.value = await fetchEnumOptions('PROTOCOL_TYPE', PROTOCOL_FALLBACK);
}
const loading = ref(false);
const devices = ref<any[]>([]);
const recognized = ref(false);

const IP_RE = /^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)(?:\.(?!$)|$)){4}$/;
const HOST_RE =
  /^(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,}$/i;

watch(
  () => props.modelValue,
  async (v) => {
    if (!v) return;
    form.value = empty();
    recognized.value = false;
    void loadAgreementOptions();
    try {
      const r = await getAssetDeviceListApi({ current: 1, size: 500 });
      devices.value = r.records;
    } catch {
      devices.value = [];
    }
  },
);

async function recognize() {
  const link = form.value.networkLink.trim();
  if (!link) return;
  try {
    const res = await recognizeAssetProxyApi(link);
    const d = res?.data;
    if (d) {
      form.value.proxyLinkIp = d.proxyLinkIp ?? '';
      form.value.proxyLinkPort = d.proxyLinkPort ?? '';
      form.value.username = d.username ?? '';
      form.value.password = d.password ?? '';
      if (!form.value.ip && d.proxyLinkIp) form.value.ip = d.proxyLinkIp;
      recognized.value = true;
    }
  } catch {
    recognized.value = false;
  }
}

async function submit() {
  const f = form.value;
  const ip = f.ip.trim();
  if (!ip) return ElMessage.warning('请输入IP/域名');
  if (!IP_RE.test(ip) && !HOST_RE.test(ip))
    return ElMessage.warning(
      '格式错误，请输入正确的 IP 或域名（例如 192.168.1.1 或 proxy.example.com）',
    );
  if (f.networkLink.trim() && !recognized.value && !f.proxyLinkPort)
    return ElMessage.warning(
      '请先输入链接并失焦完成识别，以填充端口、用户名和密码',
    );
  loading.value = true;
  try {
    await addAssetProxyApi({
      agreement: f.agreement.trim() || undefined,
      area: f.area.trim() || undefined,
      expirationTime: f.expirationTime || undefined,
      ip,
      networkLink: f.networkLink.trim() || undefined,
      networkStatus: f.networkStatus || undefined,
      password: f.password || undefined,
      phones: f.phoneIds.map((id) => {
        const d = devices.value.find((x) => String(x.deviceId) === id);
        return { phoneId: id, phoneIp: d?.deviceIp ?? '' };
      }),
      proxyLinkIp: f.proxyLinkIp || undefined,
      proxyLinkPort: f.proxyLinkPort ? Number(f.proxyLinkPort) : undefined,
      username: f.username || undefined,
    });
    ElMessage.success('新增代理成功');
    emit('update:modelValue', false);
    emit('success');
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="新增网络配置"
    width="640px"
    :close-on-click-modal="false"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <el-form :model="form" label-width="100px">
      <el-form-item label="链接">
        <el-input
          v-model="form.networkLink"
          clearable
          placeholder="请输入 链接=代理IP:端口:用户名:密码"
          @blur="recognize"
        />
      </el-form-item>
      <el-form-item label="IP/域名" required>
        <el-input v-model="form.ip" clearable placeholder="请输入IP/域名" />
      </el-form-item>
      <el-form-item label="端口">
        <el-input
          v-model="form.proxyLinkPort"
          placeholder="由链接识别自动填充"
        />
      </el-form-item>
      <el-form-item label="用户名">
        <el-input v-model="form.username" placeholder="由链接识别自动填充" />
      </el-form-item>
      <el-form-item label="密码">
        <el-input v-model="form.password" placeholder="由链接识别自动填充" />
      </el-form-item>
      <el-form-item label="地区">
        <el-input v-model="form.area" clearable placeholder="请输入地区" />
      </el-form-item>
      <el-form-item label="协议">
        <el-select
          v-model="form.agreement"
          clearable
          filterable
          placeholder="请选择协议"
          style="width: 100%"
        >
          <el-option
            v-for="o in agreementOptions"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="节点IP">
        <el-select
          v-model="form.phoneIds"
          clearable
          collapse-tags
          collapse-tags-tooltip
          filterable
          multiple
          placeholder="请选择节点IP"
          style="width: 100%"
        >
          <el-option
            v-for="d in devices"
            :key="d.deviceId"
            :disabled="d.disabled"
            :label="d.deviceIp + (d.disabled ? '（已绑定）' : '')"
            :value="String(d.deviceId)"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="网络状态">
        <el-select
          v-model="form.networkStatus"
          placeholder="请选择网络状态"
          style="width: 100%"
        >
          <el-option label="空闲" value="LEISURE" />
          <el-option label="已绑定" value="BINDING" />
          <el-option label="欠费" value="ARREARAGE" />
          <el-option label="无效" value="INVALID" />
        </el-select>
      </el-form-item>
      <el-form-item label="到期时间">
        <el-date-picker
          v-model="form.expirationTime"
          placeholder="请选择日期"
          style="width: 100%"
          type="datetime"
          value-format="YYYY-MM-DD HH:mm:ss"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button :loading="loading" type="primary" @click="submit">
        确定
      </el-button>
    </template>
  </el-dialog>
</template>
