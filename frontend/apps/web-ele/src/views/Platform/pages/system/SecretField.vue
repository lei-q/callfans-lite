<script lang="ts" setup>
/**
 * 凭据输入框：已设置时只显示「已设置」，不回显明文；可「修改」（清空后输入新值）、「清除」（保存时清除）。
 * v-model：'******' = 保持不变；'' = 未设置 / 清除；其它 = 新值。
 */
import { computed } from 'vue';

import { $t } from '@vben/locales';

import { SECRET_MASK, secretState } from './highPerformance-utils';

const props = defineProps<{
  /** 保存的配置里这个凭据原本是否已设置 */
  configured: boolean;
  disabled?: boolean;
  modelValue: string;
  placeholder?: string;
}>();
const emit = defineEmits<{ 'update:modelValue': [value: string] }>();

const state = computed(() => secretState(props.modelValue, props.configured));
const model = computed({
  get: () => (props.modelValue === SECRET_MASK ? '' : props.modelValue),
  set: (v: string) => emit('update:modelValue', v),
});
</script>

<template>
  <div class="secret-field">
    <template v-if="state === 'kept'">
      <el-tag type="success" effect="plain">{{ $t('highPerformance.secret.set') }}</el-tag>
      <el-button link type="primary" :disabled="disabled" @click="emit('update:modelValue', '')">
        {{ $t('highPerformance.secret.change') }}
      </el-button>
      <el-button link type="danger" :disabled="disabled" @click="emit('update:modelValue', '')">
        {{ $t('highPerformance.secret.clear') }}
      </el-button>
    </template>
    <template v-else>
      <el-input
        v-model="model"
        autocomplete="new-password"
        :disabled="disabled"
        :placeholder="state === 'cleared' ? $t('highPerformance.secret.willClear') : placeholder"
        show-password
        type="password"
      />
      <el-button v-if="configured" link type="primary" :disabled="disabled" @click="emit('update:modelValue', SECRET_MASK)">
        {{ $t('highPerformance.secret.keep') }}
      </el-button>
    </template>
  </div>
</template>

<style scoped>
.secret-field {
  display: flex;
  gap: 8px;
  align-items: center;
  width: 100%;
  min-width: 0;
}
.secret-field :deep(.el-input) {
  flex: 1 1 0;
  min-width: 0;
}
</style>
