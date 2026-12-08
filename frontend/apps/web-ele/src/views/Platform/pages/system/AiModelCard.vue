<script lang="ts" setup>
/**
 * AI 机器人的模型配置：可配置多个 OpenAI 兼容模型（接口地址 + 模型名 + API key），切换当前模型、测试连接。
 * API key 只提交给本机后端，保存在本机 0600 文件里，保存后不再显示（留空 = 不修改）。
 */
import type {
  AiModel,
  AiModelList,
  AiModelTestResult,
} from '#/api/core/ai-bot';

import { onMounted, reactive, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  activateAiModel,
  deleteAiModel,
  listAiModels,
  saveAiModel,
  testAiModel,
} from '#/api/core/ai-bot';

const loading = ref(false);
const saving = ref(false);
const testing = ref(false);
const data = ref<AiModelList | null>(null);
const editing = ref(false);
const testResult = ref<AiModelTestResult | null>(null);

const form = reactive({
  apiKey: '',
  baseUrl: 'https://api.openai.com/v1',
  id: '',
  model: '',
  name: '',
  provider: 'openai',
  sttModel: '',
  useForVoice: false,
});

const PRESETS = [
  { baseUrl: 'https://api.openai.com/v1', label: 'OpenAI' },
  { baseUrl: 'https://api.deepseek.com/v1', label: 'DeepSeek' },
  {
    baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    label: 'Qwen',
  },
  { baseUrl: 'http://127.0.0.1:11434/v1', label: 'Ollama' },
  {
    baseUrl: 'https://api.anthropic.com',
    label: 'Anthropic',
    provider: 'anthropic',
  },
];

async function load() {
  loading.value = true;
  try {
    data.value = await listAiModels();
  } catch {
    data.value = null;
  } finally {
    loading.value = false;
  }
}

function startEdit(m?: AiModel) {
  testResult.value = null;
  form.id = m?.id ?? '';
  form.name = m?.name ?? '';
  form.baseUrl = m?.baseUrl ?? 'https://api.openai.com/v1';
  form.model = m?.model ?? '';
  form.apiKey = '';
  form.provider = m?.provider ?? 'openai';
  form.sttModel = m?.sttModel ?? '';
  form.useForVoice = !!m && data.value?.voiceId === m.id;
  editing.value = true;
}

function payload() {
  return {
    apiKey: form.apiKey.trim(),
    baseUrl: form.baseUrl.trim(),
    id: form.id || undefined,
    model: form.model.trim(),
    name: form.name.trim(),
    provider: form.provider,
    sttModel: form.sttModel.trim(),
    useForVoice: form.useForVoice,
  };
}

function validate(): boolean {
  if (!form.name.trim() || !form.baseUrl.trim() || !form.model.trim()) {
    ElMessage.warning($t('aiBot.settings.required'));
    return false;
  }
  return true;
}

async function onSave() {
  if (!validate()) return;
  saving.value = true;
  try {
    data.value = await saveAiModel(payload());
    form.apiKey = '';
    editing.value = false;
    ElMessage.success($t('aiBot.settings.saved'));
  } catch {
    // 业务错误由请求拦截器弹出
  } finally {
    saving.value = false;
  }
}

async function onTest() {
  if (!form.baseUrl.trim() || !form.model.trim()) {
    ElMessage.warning($t('aiBot.settings.required'));
    return;
  }
  testing.value = true;
  testResult.value = null;
  try {
    const p = payload();
    testResult.value = await testAiModel(p);
  } catch {
    // 业务错误由请求拦截器弹出
  } finally {
    testing.value = false;
  }
}

async function onActivate(m: AiModel) {
  try {
    data.value = await activateAiModel(m.id);
  } catch {
    // 拦截器已提示
  }
}

async function onDelete(m: AiModel) {
  try {
    await ElMessageBox.confirm(
      $t('aiBot.settings.deleteConfirm', { name: m.name }),
      $t('aiBot.settings.title'),
      { type: 'warning' },
    );
  } catch {
    return;
  }
  try {
    data.value = await deleteAiModel(m.id);
  } catch {
    // 拦截器已提示
  }
}

onMounted(load);
</script>

<template>
  <el-card
    v-loading="loading"
    class="hp-card"
    shadow="never"
    data-testid="ai-model-card"
  >
    <template #header>
      <div class="hp-card-head">
        <span class="hp-card-title">{{ $t('aiBot.settings.title') }}</span>
        <el-button
          size="small"
          type="primary"
          plain
          data-testid="ai-add"
          @click="startEdit()"
        >
          {{ $t('aiBot.settings.add') }}
        </el-button>
      </div>
    </template>
    <p class="hp-desc">{{ $t('aiBot.settings.desc') }}</p>
    <el-alert
      v-if="data?.fileState === 'INSECURE'"
      :closable="false"
      show-icon
      type="error"
      :title="$t('aiBot.settings.insecure')"
    />
    <el-alert
      v-if="data?.fileState === 'CORRUPT'"
      :closable="false"
      show-icon
      type="error"
      :title="$t('aiBot.settings.corrupt')"
    />

    <el-empty
      v-if="data && data.models.length === 0 && !editing"
      :description="$t('aiBot.settings.empty')"
      :image-size="60"
    />

    <ul
      v-if="data && data.models.length > 0"
      class="ai-list"
      data-testid="ai-model-table"
    >
      <li v-for="row in data.models" :key="row.id" class="ai-row">
        <div class="ai-row-main">
          <strong>{{ row.name }}</strong>
          <span class="ai-row-sub">{{ row.model }} · {{ row.baseUrl }}</span>
        </div>
        <el-tag
          :type="row.keyConfigured ? 'success' : 'info'"
          size="small"
          effect="plain"
        >
          {{
            row.keyConfigured
              ? $t('aiBot.settings.keySet')
              : $t('aiBot.settings.keyNone')
          }}
        </el-tag>
        <el-tag v-if="row.id === data?.voiceId" size="small" effect="plain">
          {{ $t('aiBot.settings.voiceInUse') }}
        </el-tag>
        <el-tag v-if="row.id === data?.activeId" type="success" size="small">
          {{ $t('aiBot.settings.inUse') }}
        </el-tag>
        <el-button
          v-else
          link
          type="primary"
          size="small"
          data-testid="ai-activate"
          @click="onActivate(row)"
        >
          {{ $t('aiBot.settings.use') }}
        </el-button>
        <el-button link type="primary" size="small" @click="startEdit(row)">
          {{ $t('aiBot.settings.edit') }}
        </el-button>
        <el-button link type="danger" size="small" @click="onDelete(row)">
          {{ $t('aiBot.settings.delete') }}
        </el-button>
      </li>
    </ul>

    <el-form
      v-if="editing"
      label-position="top"
      class="ai-form"
      @submit.prevent
    >
      <el-form-item :label="$t('aiBot.settings.name')">
        <el-input
          v-model="form.name"
          maxlength="40"
          placeholder="GPT-4o mini"
        />
      </el-form-item>
      <el-form-item :label="$t('aiBot.settings.baseUrl')">
        <el-input
          v-model="form.baseUrl"
          placeholder="https://api.openai.com/v1"
        >
          <template #append>
            <el-dropdown
              trigger="click"
              @command="
                (p: any) => {
                  form.baseUrl = p.baseUrl;
                  form.provider = p.provider ?? 'openai';
                }
              "
            >
              <el-button>{{ $t('aiBot.settings.preset') }}</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item
                    v-for="p in PRESETS"
                    :key="p.label"
                    :command="p"
                  >
                    {{ p.label }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </el-input>
      </el-form-item>
      <el-form-item :label="$t('aiBot.settings.model')">
        <el-input v-model="form.model" placeholder="gpt-4o-mini" />
      </el-form-item>
      <el-form-item :label="$t('aiBot.settings.key')">
        <el-input
          v-model="form.apiKey"
          autocomplete="new-password"
          data-testid="ai-key-input"
          show-password
          type="password"
          :placeholder="form.id ? $t('aiBot.settings.keyKeep') : 'sk-...'"
        />
        <div class="hp-desc">{{ $t('aiBot.settings.keyHint') }}</div>
      </el-form-item>
      <el-form-item
        v-if="form.provider === 'openai'"
        :label="$t('aiBot.settings.sttModel')"
      >
        <el-input
          v-model="form.sttModel"
          placeholder="whisper-1"
          data-testid="ai-stt-input"
        />
        <div class="hp-desc">{{ $t('aiBot.settings.sttHint') }}</div>
        <el-checkbox
          v-if="form.sttModel.trim()"
          v-model="form.useForVoice"
          data-testid="ai-use-voice"
        >
          {{ $t('aiBot.settings.useForVoice') }}
        </el-checkbox>
      </el-form-item>
      <el-alert
        v-if="testResult"
        :closable="false"
        show-icon
        :type="testResult.ok ? 'success' : 'error'"
        :title="testResult.message"
        data-testid="ai-test-result"
      />
      <div class="ai-actions">
        <el-button :loading="testing" data-testid="ai-test" @click="onTest">
          {{ $t('aiBot.settings.test') }}
        </el-button>
        <el-button
          type="primary"
          :loading="saving"
          data-testid="ai-save"
          @click="onSave"
        >
          {{ $t('aiBot.settings.save') }}
        </el-button>
        <el-button @click="editing = false">
          {{ $t('aiBot.settings.cancel') }}
        </el-button>
      </div>
    </el-form>
  </el-card>
</template>

<style scoped>
.ai-list {
  list-style: none;
  margin: 0;
  padding: 0;
}
.ai-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.ai-row-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.ai-row-sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ai-form {
  margin-top: 12px;
}
.ai-actions {
  display: flex;
  gap: 8px;
  margin-top: 12px;
}
</style>
