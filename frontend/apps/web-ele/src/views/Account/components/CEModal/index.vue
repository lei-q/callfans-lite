<script setup lang="ts">
import { computed, reactive, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { updateAccountApi } from '#/api';
import { useDictStore } from '#/store';

// @ts-ignore js config for vue schema
import validator from '#/utils/validator';

import { getFormSchema } from './config.js';

const emit = defineEmits<{
  (event: 'success'): void;
}>();

const dictStore = useDictStore();
const visible = ref(false);
const confirmLoading = ref(false);
const submitData = ref<Record<string, any>>({});
const formRef = ref();

function getFieldRules(item: Record<string, any>) {
  const rules: Array<Record<string, any>> = [];
  if (item.required) {
    rules.push({
      required: true,
      message: `${$t('common.pleaseInput')}${item.label}`,
    });
  }
  if (item.prop === 'emailAddr' || item.prop === 'safeEmailAddr') {
    rules.push({ ...validator('email'), trigger: 'blur' });
  }
  return rules;
}

const loginStatusOptions = computed(
  () => dictStore.dictInfo?.LOGIN_STATUS?.children || [],
);
const riskLevelOptions = computed(
  () => dictStore.dictInfo?.ACCOUNT_RISK_LEVEL?.children || [],
);
const isEdit = computed(() => !!submitData.value?.id);
const schema = computed(() =>
  getFormSchema(loginStatusOptions.value, riskLevelOptions.value, isEdit.value),
);

/**
 * 禁止浏览器自动填充：
 * 1. 密码字段始终 type="text" + CSS -webkit-text-security 掩码 → Chrome 检测不到 password
 * 2. autocomplete="new-password" → 告诉 Chrome 这是新密码设置场景，不匹配已保存凭据
 * 3. 随机 name 前缀 → 每次弹窗字段名都不同，Chrome 无法匹配历史记录
 */
const passwordMasked = reactive<Record<string, boolean>>({});
const namePrefix = ref('');

function togglePasswordMask(prop: string) {
  passwordMasked[prop] = !passwordMasked[prop];
}

function getInputName(prop: string) {
  return namePrefix.value + '_' + prop;
}

function open(params: Record<string, any>) {
  submitData.value = {
    riskLevel: 'LOW',
    ...params,
  };
  // 重置所有密码掩码状态
  Object.keys(passwordMasked).forEach((k) => delete passwordMasked[k]);
  // 随机前缀，确保 Chrome 无法按 name 匹配历史字段
  namePrefix.value = 'f_' + Math.random().toString(36).slice(2, 10);
  visible.value = true;
}

function close() {
  visible.value = false;
  confirmLoading.value = false;
  submitData.value = {};
}

async function submit() {
  confirmLoading.value = true;
  try {
    const valid = await formRef.value?.validate?.().catch(() => false);
    if (!valid) return;
    const response: any = await updateAccountApi({ ...submitData.value });
    ElMessage.success($t('common.operationSuccess'));
    close();
    emit('success');
  } finally {
    confirmLoading.value = false;
  }
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="isEdit ? $t('account.modal.editTitle') : $t('account.modal.addTitle')"
    width="700px"
    destroy-on-close
    :close-on-click-modal="false"
    @closed="close"
  >
    <el-form ref="formRef" :model="submitData" label-width="150px" autocomplete="off">
      <el-form-item
        v-for="item in schema"
        v-show="item.show !== false"
        :key="item.prop"
        :label="item.label"
        :prop="item.prop"
        :rules="getFieldRules(item)"
      >
        <el-select
          v-if="item.type === 'select'"
          v-model="submitData[item.prop]"
          style="width: 100%"
          clearable
          filterable
        >
          <el-option v-for="op in item.options || []" :key="op.value" :label="op.label" :value="op.value" />
        </el-select>
        <el-input
          v-else
          v-model="submitData[item.prop]"
          :type="item.type === 'password' ? 'text' : (item.type || 'text')"
          :disabled="!!item.disabled"
          :maxlength="item.type === 'password' ? 20 : 80"
          :class="{ 'password-masked': item.type === 'password' && passwordMasked[item.prop] !== false }"
          :name="getInputName(item.prop)"
          autocomplete="new-password"
          clearable
        >
          <template v-if="item.type === 'password'" #suffix>
            <span
              class="pwd-toggle"
              @click.stop="togglePasswordMask(item.prop)"
              :title="passwordMasked[item.prop] !== false ? $t('account.modal.showPassword') : $t('account.modal.hidePassword')"
            >
              <svg
                v-if="passwordMasked[item.prop] !== false"
                xmlns="http://www.w3.org/2000/svg"
                width="16"
                height="16"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
              >
                <path d="M17.94 17.94A10.07 10.07 0 0 1 12 20c-7 0-11-8-11-8a18.45 18.45 0 0 1 5.06-5.94M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 8 11 8a18.5 18.5 0 0 1-2.16 3.19m-6.72-1.07a3 3 0 1 1-4.24-4.24"></path>
                <line x1="1" y1="1" x2="23" y2="23"></line>
              </svg>
              <svg
                v-else
                xmlns="http://www.w3.org/2000/svg"
                width="16"
                height="16"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
              >
                <path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z"></path>
                <circle cx="12" cy="12" r="3"></circle>
              </svg>
            </span>
          </template>
        </el-input>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="close">{{ $t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="confirmLoading" @click="submit">{{ $t('common.confirm') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
/* 密码掩码：始终 type="text" 防止 Chrome 检测到 password 类型而触发自动填充 */
.password-masked :deep(.el-input__inner) {
  -webkit-text-security: disc;
}

.pwd-toggle {
  display: flex;
  align-items: center;
  cursor: pointer;
  color: var(--el-text-color-placeholder);
  transition: color 0.2s;
}

.pwd-toggle:hover {
  color: var(--el-color-primary);
}
</style>

