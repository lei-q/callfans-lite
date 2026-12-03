<script lang="ts" setup>
/** 专线配置：为所选设备设置路由地址。 */
import { ref } from 'vue';

import { ElMessage } from 'element-plus';

import { setAssetDedicatedLineApi } from '#/api/core/platform-asset';

const props = defineProps<{ deviceIds: string[] }>();
const emit = defineEmits<{ done: [] }>();
const visible = defineModel<boolean>({ default: false });
const routeIp = ref('');
const saving = ref(false);
const reg =
  /^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)(?:\.(?!$)|$)){4}$|^(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,}$/i;

async function submit() {
  const v = routeIp.value.trim();
  if (!v) return ElMessage.warning('请输入路由地址');
  if (!reg.test(v))
    return ElMessage.warning(
      '格式错误，请输入正确的 IP 或域名（例如 192.168.1.1 或 proxy.example.com）',
    );
  saving.value = true;
  try {
    await setAssetDedicatedLineApi({ deviceIds: props.deviceIds, routeIp: v });
    ElMessage.success('专线配置成功');
    visible.value = false;
    emit('done');
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    title="选择路由"
    width="480px"
    :close-on-click-modal="false"
    @open="routeIp = ''"
  >
    <el-form label-width="90px">
      <el-form-item label="路由地址" required>
        <el-input
          v-model="routeIp"
          clearable
          placeholder="请输入路由地址"
          @keyup.enter="submit"
        />
      </el-form-item>
      <div style="color: #909399; font-size: 12px; margin-left: 90px">
        已选 {{ deviceIds.length }} 台设备
      </div>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button :loading="saving" type="primary" @click="submit">
        确定
      </el-button>
    </template>
  </el-dialog>
</template>
