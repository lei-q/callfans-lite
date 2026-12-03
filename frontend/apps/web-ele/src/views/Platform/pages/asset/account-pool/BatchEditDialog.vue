<script lang="ts" setup>
import type { Opt } from './util';

import { reactive, ref } from 'vue';

import { ElMessage } from 'element-plus';

import { batchUpdateAssetAccountApi } from '#/api';

const emit = defineEmits<{ success: [] }>();
const visible = ref(false);
const submitting = ref(false);
const ids = ref<string[]>([]);
const riskOptions = ref<Opt[]>([]);
const loginOptions = ref<Opt[]>([]);
const form = reactive({ loginStatus: '', remark: '', riskLevel: '' });

function open(accountIds: string[], risk: Opt[], login: Opt[]) {
  ids.value = accountIds;
  riskOptions.value = risk;
  loginOptions.value = login;
  Object.assign(form, { loginStatus: '', remark: '', riskLevel: '' });
  visible.value = true;
}

async function submit() {
  const remark = form.remark.trim();
  if (!form.riskLevel && !form.loginStatus && !remark) {
    ElMessage.warning('请至少填写风险提示、登录状态或备注中的一项');
    return;
  }
  const body: Record<string, any> = { accountIds: ids.value };
  if (form.riskLevel) body.riskLevel = form.riskLevel;
  if (form.loginStatus) body.loginStatus = form.loginStatus;
  if (remark) body.remark = remark;
  submitting.value = true;
  try {
    await batchUpdateAssetAccountApi(body as any);
    ElMessage.success(`成功批量编辑 ${ids.value.length} 个账号`);
    visible.value = false;
    emit('success');
  } finally {
    submitting.value = false;
  }
}
defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    title="批量编辑"
    width="560px"
    :close-on-click-modal="false"
    destroy-on-close
  >
    <el-form :model="form" label-width="110px">
      <el-form-item label="风险提示">
        <el-select
          v-model="form.riskLevel"
          clearable
          placeholder="请选择风险等级"
          style="width: 100%"
        >
          <el-option
            v-for="o in riskOptions"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="登录状态">
        <el-select
          v-model="form.loginStatus"
          clearable
          placeholder="请选择登录状态"
          style="width: 100%"
        >
          <el-option
            v-for="o in loginOptions"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="备注">
        <el-input
          v-model="form.remark"
          type="textarea"
          :rows="3"
          maxlength="50"
          show-word-limit
          placeholder="请输入备注"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">
        确定
      </el-button>
    </template>
  </el-dialog>
</template>
