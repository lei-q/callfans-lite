<script lang="ts" setup>
/**
 * AI 机器人的模型配置（参考 cc-switch 的供应商表单）：
 * 选常用服务商预设 → 填 API Key → 点「获取模型列表」按类型（OpenAI 协议 / Anthropic 协议 / 语音识别）选择模型。
 * API key 只提交给本机后端，保存在本机 0600 文件里，保存后不再显示（留空 = 不修改）。
 */
import type {
  AiCatalogModel,
  AiModel,
  AiModelList,
  AiModelTestResult,
} from '#/api/core/ai-bot';

import { computed, onMounted, reactive, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  activateAiModel,
  deleteAiModel,
  fetchAiCatalog,
  listAiModels,
  saveAiModel,
  testAiModel,
} from '#/api/core/ai-bot';

import {
  baseUrlForProtocol,
  formatContext,
  groupCatalog,
  PRESETS,
} from './ai-models-utils';

const loading = ref(false);
const saving = ref(false);
const testing = ref(false);
const loadingCatalog = ref(false);
const data = ref<AiModelList | null>(null);
const editing = ref(false);
const testResult = ref<AiModelTestResult | null>(null);
const catalog = ref<AiCatalogModel[]>([]);
const activePreset = ref('');

const form = reactive({
  apiKey: '',
  baseUrl: 'https://api.callfansai.com/v1',
  id: '',
  model: '',
  name: '',
  protocol: 'openai' as 'anthropic' | 'openai',
  remark: '',
  sttModel: '',
  useForVoice: false,
  website: '',
});

const groups = computed(() => groupCatalog(catalog.value));
const keyUrl = computed(
  () => PRESETS.find((p) => p.key === activePreset.value)?.keyUrl || '',
);
const urlHint = computed(() =>
  form.protocol === 'anthropic'
    ? $t('aiBot.settings.urlHintAnthropic')
    : $t('aiBot.settings.urlHintOpenai'),
);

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

function applyPreset(key: string) {
  const p = PRESETS.find((x) => x.key === key);
  if (!p) return;
  activePreset.value = key;
  form.name = form.name || p.name;
  form.baseUrl = p.baseUrl;
  form.protocol = p.protocol;
  form.website = p.website ?? p.keyUrl ?? '';
  catalog.value = [];
  testResult.value = null;
}

function startEdit(m?: AiModel) {
  testResult.value = null;
  catalog.value = [];
  activePreset.value = '';
  form.id = m?.id ?? '';
  form.name = m?.name ?? '';
  form.baseUrl = m?.baseUrl ?? 'https://api.callfansai.com/v1';
  form.model = m?.model ?? '';
  form.apiKey = '';
  form.protocol = m?.provider === 'anthropic' ? 'anthropic' : 'openai';
  form.remark = m?.remark ?? '';
  form.website = m?.website ?? '';
  form.sttModel = m?.sttModel ?? '';
  form.useForVoice = !!m && data.value?.voiceId === m.id;
  editing.value = true;
  if (!m) applyPreset('callfans');
}

function payload() {
  return {
    apiKey: form.apiKey.trim(),
    baseUrl: form.baseUrl.trim(),
    id: form.id || undefined,
    model: form.model.trim(),
    name: form.name.trim(),
    provider: form.protocol,
    remark: form.remark.trim(),
    sttModel: form.protocol === 'openai' ? form.sttModel.trim() : '',
    useForVoice: form.protocol === 'openai' && form.useForVoice,
    website: form.website.trim(),
  };
}

function validate(): boolean {
  if (!form.name.trim() || !form.baseUrl.trim() || !form.model.trim()) {
    ElMessage.warning($t('aiBot.settings.required'));
    return false;
  }
  return true;
}

async function loadCatalog() {
  if (!form.baseUrl.trim()) {
    ElMessage.warning($t('aiBot.settings.required'));
    return;
  }
  loadingCatalog.value = true;
  try {
    catalog.value = await fetchAiCatalog({
      apiKey: form.apiKey.trim(),
      baseUrl: form.baseUrl.trim(),
      id: form.id || undefined,
    });
    ElMessage.success(
      $t('aiBot.settings.catalogLoaded', { n: catalog.value.length }),
    );
  } catch {
    // 业务错误由请求拦截器弹出（可以直接手动填模型名）
  } finally {
    loadingCatalog.value = false;
  }
}

/** 选了对话模型：若目录标明了协议，自动切换接口类型并调整地址 */
function onPickModel(id: string) {
  const m = catalog.value.find((x) => x.id === id);
  if (!m?.protocol) return;
  form.protocol = m.protocol;
  form.baseUrl = baseUrlForProtocol(form.baseUrl, m.protocol);
}

function onProtocol(p: 'anthropic' | 'openai') {
  form.protocol = p;
  form.baseUrl = baseUrlForProtocol(form.baseUrl, p);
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
    testResult.value = await testAiModel(payload());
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

function openUrl(u: string) {
  if (/^https:\/\//i.test(u)) window.open(u, '_blank', 'noopener');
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
          <span class="ai-row-sub">
            {{ row.provider === 'anthropic' ? 'Anthropic' : 'OpenAI' }} ·
            {{ row.model }} · {{ row.baseUrl }}
            <template v-if="row.remark"> · {{ row.remark }}</template>
          </span>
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
      <div class="ai-presets" data-testid="ai-presets">
        <el-button
          v-for="p in PRESETS"
          :key="p.key"
          size="small"
          round
          :type="activePreset === p.key ? 'primary' : 'default'"
          :data-testid="`ai-preset-${p.key}`"
          @click="applyPreset(p.key)"
        >
          {{ p.label }}
          <el-tag
            v-if="p.recommended"
            size="small"
            type="success"
            effect="plain"
            class="ai-rec"
          >
            {{ $t('aiBot.settings.recommended') }}
          </el-tag>
        </el-button>
      </div>

      <div class="ai-grid">
        <el-form-item :label="$t('aiBot.settings.providerName')">
          <el-input
            v-model="form.name"
            maxlength="40"
            placeholder="CallFans AI"
          />
        </el-form-item>
        <el-form-item :label="$t('aiBot.settings.remark')">
          <el-input
            v-model="form.remark"
            maxlength="100"
            :placeholder="$t('aiBot.settings.remarkPh')"
          />
        </el-form-item>
      </div>

      <el-form-item :label="$t('aiBot.settings.key')">
        <el-input
          v-model="form.apiKey"
          autocomplete="new-password"
          data-testid="ai-key-input"
          show-password
          type="password"
          :placeholder="form.id ? $t('aiBot.settings.keyKeep') : 'sk-...'"
        />
        <div class="hp-desc">
          {{ $t('aiBot.settings.keyHint') }}
          <el-link
            v-if="keyUrl"
            type="primary"
            underline="never"
            @click="openUrl(keyUrl)"
          >
            {{ $t('aiBot.settings.getKey') }}
          </el-link>
        </div>
      </el-form-item>

      <el-form-item :label="$t('aiBot.settings.baseUrl')">
        <el-input
          v-model="form.baseUrl"
          data-testid="ai-url-input"
          placeholder="https://api.callfansai.com/v1"
        />
        <div class="ai-tip">{{ urlHint }}</div>
      </el-form-item>

      <el-form-item :label="$t('aiBot.settings.protocol')">
        <el-radio-group
          :model-value="form.protocol"
          data-testid="ai-protocol"
          @update:model-value="onProtocol"
        >
          <el-radio-button value="openai">
            OpenAI Chat Completions
          </el-radio-button>
          <el-radio-button value="anthropic">
            Anthropic Messages
          </el-radio-button>
        </el-radio-group>
      </el-form-item>

      <el-form-item :label="$t('aiBot.settings.model')">
        <div class="ai-model-row">
          <el-select
            v-model="form.model"
            filterable
            allow-create
            default-first-option
            clearable
            class="ai-model-select"
            data-testid="ai-model-select"
            :placeholder="$t('aiBot.settings.modelPh')"
            @change="onPickModel"
          >
            <el-option-group
              v-if="groups.chatOpenai.length > 0"
              :label="$t('aiBot.settings.groupOpenai')"
            >
              <el-option
                v-for="m in groups.chatOpenai"
                :key="m.id"
                :label="m.id"
                :value="m.id"
              >
                <span>{{ m.id }}</span>
                <span class="ai-opt-sub">{{
                  formatContext(m.contextWindow)
                }}</span>
              </el-option>
            </el-option-group>
            <el-option-group
              v-if="groups.chatAnthropic.length > 0"
              :label="$t('aiBot.settings.groupAnthropic')"
            >
              <el-option
                v-for="m in groups.chatAnthropic"
                :key="m.id"
                :label="m.id"
                :value="m.id"
              >
                <span>{{ m.id }}</span>
                <span class="ai-opt-sub">{{
                  formatContext(m.contextWindow)
                }}</span>
              </el-option>
            </el-option-group>
          </el-select>
          <el-button
            :loading="loadingCatalog"
            data-testid="ai-catalog"
            @click="loadCatalog"
          >
            {{ $t('aiBot.settings.fetchModels') }}
          </el-button>
        </div>
        <div v-if="catalog.length > 0" class="ai-tip">
          {{
            $t('aiBot.settings.catalogSummary', {
              chat: groups.chatOpenai.length + groups.chatAnthropic.length,
              asr: groups.transcription.length,
              other: groups.other,
            })
          }}
        </div>
      </el-form-item>

      <el-form-item
        v-if="form.protocol === 'openai'"
        :label="$t('aiBot.settings.sttModel')"
      >
        <el-select
          v-model="form.sttModel"
          filterable
          allow-create
          default-first-option
          clearable
          style="width: 100%"
          data-testid="ai-stt-select"
          placeholder="whisper-1"
        >
          <el-option-group
            v-if="groups.transcription.length > 0"
            :label="$t('aiBot.settings.groupAsr')"
          >
            <el-option
              v-for="m in groups.transcription"
              :key="m.id"
              :label="m.id"
              :value="m.id"
            />
          </el-option-group>
        </el-select>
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
  padding: 0;
  margin: 0;
  list-style: none;
}
.ai-row {
  display: flex;
  gap: 8px;
  align-items: center;
  padding: 8px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.ai-row-main {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}
.ai-row-sub {
  overflow: hidden;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ai-form {
  margin-top: 12px;
}
.ai-presets {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}
.ai-rec {
  margin-left: 4px;
}
.ai-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
}
.ai-tip {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-color-warning);
}
.ai-model-row {
  display: flex;
  gap: 8px;
  width: 100%;
}
.ai-model-select {
  flex: 1;
}
.ai-opt-sub {
  float: right;
  margin-left: 12px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.ai-actions {
  display: flex;
  gap: 8px;
  margin-top: 12px;
}
</style>
