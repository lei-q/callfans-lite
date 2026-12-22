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

import { formatContext, groupCatalog, PROVIDER } from './ai-models-utils';

const loading = ref(false);
const saving = ref(false);
const testing = ref(false);
const loadingCatalog = ref(false);
const data = ref<AiModelList | null>(null);
const editing = ref(false);
const testResult = ref<AiModelTestResult | null>(null);
const catalog = ref<AiCatalogModel[]>([]);

const form = reactive({
  apiKey: '',
  baseUrl: PROVIDER.apiBase,
  id: '',
  model: '',
  name: '',
  protocol: 'openai' as 'anthropic' | 'openai',
  remark: '',
  sttModel: '',
  useForVoice: false,
});

const groups = computed(() => groupCatalog(catalog.value));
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
  catalog.value = [];
  form.id = m?.id ?? '';
  form.name = PROVIDER.name;
  form.baseUrl = PROVIDER.apiBase;
  form.model = m?.model ?? '';
  form.apiKey = '';
  form.protocol = m?.provider === 'anthropic' ? 'anthropic' : 'openai';
  form.remark = m?.remark ?? '';
  form.sttModel = m?.sttModel ?? '';
  form.useForVoice = !!m && data.value?.voiceId === m.id;
  editing.value = true;
  void loadCatalog(true); // 模型目录是公开接口，打开表单就自动获取
}

function payload() {
  return {
    apiKey: form.apiKey.trim(),
    baseUrl: PROVIDER.apiBase,
    id: form.id || undefined,
    model: form.model.trim(),
    name: form.name.trim(),
    provider: form.protocol,
    remark: form.remark.trim(),
    sttModel: form.protocol === 'openai' ? form.sttModel.trim() : '',
    useForVoice: form.protocol === 'openai' && form.useForVoice,
  };
}

function validate(): boolean {
  if (!form.name.trim() || !form.baseUrl.trim() || !form.model.trim()) {
    ElMessage.warning($t('aiBot.settings.required'));
    return false;
  }
  return true;
}

/** 获取 CallFans AI 的模型目录（公开接口，不需要 key） */
async function loadCatalog(silent = false) {
  loadingCatalog.value = true;
  try {
    catalog.value = await fetchAiCatalog();
    if (!silent)
      ElMessage.success(
        $t('aiBot.settings.catalogLoaded', { n: catalog.value.length }),
      );
  } catch {
    // 业务错误由请求拦截器弹出（可以直接手动填模型名）
  } finally {
    loadingCatalog.value = false;
  }
}

/** 选了对话模型：按目录标明的协议自动切换接口类型 */
function onPickModel(id: string) {
  const m = catalog.value.find((x) => x.id === id);
  if (m?.protocol) form.protocol = m.protocol;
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
      <el-alert
        :closable="false"
        show-icon
        type="info"
        :title="$t('aiBot.settings.singleProvider')"
        style="margin-bottom: 12px"
      />

      <el-form-item :label="$t('aiBot.settings.remark')">
        <el-input
          v-model="form.remark"
          maxlength="100"
          :placeholder="$t('aiBot.settings.remarkPh')"
        />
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
        <div class="hp-desc">
          {{ $t('aiBot.settings.keyHint') }}
          <el-link
            type="primary"
            underline="never"
            data-testid="ai-get-key"
            @click="openUrl(PROVIDER.keyPage)"
          >
            {{ $t('aiBot.settings.getKey') }}
          </el-link>
        </div>
      </el-form-item>

      <el-form-item :label="$t('aiBot.settings.protocol')">
        <el-tag
          :type="form.protocol === 'anthropic' ? 'warning' : 'primary'"
          effect="plain"
          data-testid="ai-protocol"
        >
          {{
            form.protocol === 'anthropic'
              ? 'Anthropic Messages'
              : 'OpenAI Chat Completions'
          }}
        </el-tag>
        <span class="ai-tip-inline">{{
          $t('aiBot.settings.protocolAuto')
        }}</span>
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
          placeholder="qwen-audio-3.0-asr-flash"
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
