<script lang="ts" setup>
/**
 * AI 模型切换下拉：列出用户已有的模型（本机已配置的 CallFans AI 模型 + 企业账号平台模型），
 * 切换会写入全局当前模型，供异常分析、直接解决、AI 机器人等共用。
 */
import type { AiModelList } from '#/api/core/ai-bot';

import { computed, onMounted, ref } from 'vue';

import { ElMessage } from 'element-plus';

import { activateAiModel, listAiModels } from '#/api/core/ai-bot';

const props = withDefaults(
  defineProps<{
    showLabel?: boolean;
    size?: 'default' | 'large' | 'small';
    width?: number;
  }>(),
  { showLabel: false, size: 'small', width: 190 },
);
const emit = defineEmits<{ (e: 'changed', list: AiModelList): void }>();

const models = ref<AiModelList | null>(null);
const loading = ref(false);
const switching = ref(false);

const options = computed(() => models.value?.models ?? []);
const platformModels = computed(() => models.value?.platformModels ?? []);
const currentValue = computed(
  () => models.value?.activeModelKey ?? models.value?.activeId ?? '',
);
const hasOptions = computed(
  () => options.value.length > 0 || platformModels.value.length > 0,
);

function labelOf(id: string): string {
  if (id.startsWith('platform:')) return `平台模型 · ${id.slice(9)}`;
  const m = options.value.find((x) => x.id === id);
  if (!m) return id;
  return m.remark ? `${m.model} · ${m.remark}` : m.model || m.name;
}

async function load() {
  loading.value = true;
  try {
    models.value = await listAiModels();
  } catch {
    models.value = null;
  } finally {
    loading.value = false;
  }
}

async function onChange(id: string) {
  if (!id || id === currentValue.value || switching.value) return;
  switching.value = true;
  try {
    models.value = await activateAiModel(id);
    ElMessage.success(`已切换 AI 模型：${labelOf(id)}`);
    emit('changed', models.value);
  } catch (error: any) {
    ElMessage.error(
      error?.response?.data?.msg || error?.message || '切换模型失败',
    );
    await load();
  } finally {
    switching.value = false;
  }
}

defineExpose({ load });
onMounted(load);
</script>

<template>
  <div class="ai-model-select">
    <span v-if="showLabel" class="ai-model-select__label">AI 模型</span>
    <el-select
      :disabled="switching || loading || !hasOptions"
      :loading="loading"
      :model-value="currentValue || undefined"
      :placeholder="models ? '未配置模型' : '加载中…'"
      :size="props.size"
      :style="{ width: `${props.width}px` }"
      @change="onChange"
    >
      <el-option
        v-for="m in options"
        :key="m.id"
        :disabled="!m.keyConfigured"
        :label="m.remark ? `${m.model} · ${m.remark}` : m.model || m.name"
        :value="m.id"
      >
        <span>{{ m.model || m.name }}</span>
        <span v-if="m.remark" class="ai-model-option-remark">
          · {{ m.remark }}
        </span>
        <span v-if="!m.keyConfigured" class="ai-model-option-missing">
          未配置 Key
        </span>
      </el-option>
      <el-option
        v-for="pm in platformModels"
        :key="`platform:${pm}`"
        :label="`平台模型 · ${pm}`"
        :value="`platform:${pm}`"
      />
    </el-select>
  </div>
</template>

<style scoped>
.ai-model-select {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.ai-model-select__label {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  white-space: nowrap;
}
.ai-model-option-remark {
  margin-left: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.ai-model-option-missing {
  margin-left: 6px;
  color: var(--el-color-warning);
  font-size: 12px;
}
</style>
