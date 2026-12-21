<script lang="ts" setup>
import { ref, watch } from 'vue';

import { ElMessage } from 'element-plus';

import { batchUpdateAssetProxyApi } from '#/api/core/platform-asset';
import { fetchEnumOptions, type EnumOption } from '../enum-options';

const props = defineProps<{ modelValue: boolean; proxyIds: string[] }>();
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void;
  (e: 'success'): void;
}>();

const form = ref<{ agreement: string; area: string; expirationTime: string }>({
  agreement: '',
  area: '',
  expirationTime: '',
});
const loading = ref(false);
const PROTOCOL_FALLBACK: EnumOption[] = [
  { label: 'HTTP', value: 'HTTP' },
  { label: 'SOCKS5', value: 'SOCKS5' },
  { label: 'VMESS', value: 'VMESS' },
];
const agreementOptions = ref<EnumOption[]>(PROTOCOL_FALLBACK);

async function loadAgreementOptions() {
  agreementOptions.value = await fetchEnumOptions('PROTOCOL_TYPE', PROTOCOL_FALLBACK);
}
watch(
  () => props.modelValue,
  (v) => {
    if (v) {
      form.value = { agreement: '', area: '', expirationTime: '' };
      void loadAgreementOptions();
    }
  },
);

async function submit() {
  const f = form.value;
  if (!f.area.trim() && !f.agreement.trim() && !f.expirationTime)
    return ElMessage.warning('请至少填写一项修改内容');
  loading.value = true;
  try {
    await batchUpdateAssetProxyApi({
      agreement: f.agreement.trim() || undefined,
      area: f.area.trim() || undefined,
      expirationTime: f.expirationTime || undefined,
      proxyIds: props.proxyIds,
    });
    ElMessage.success('批量编辑成功');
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
    title="批量编辑"
    width="520px"
    :close-on-click-modal="false"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <el-form :model="form" label-width="90px">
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
      <el-form-item label="到期时间">
        <el-date-picker
          v-model="form.expirationTime"
          placeholder="请选择到期时间"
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
