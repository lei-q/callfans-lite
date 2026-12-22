<script lang="ts" setup>
/**
 * 平台 AI 机器人的聊天面板。
 * 写操作（绑定账号、下发任务）不会直接执行：机器人返回「待确认操作」卡片，用户点「确认执行」后才真正执行。
 * 卡片内容由后端按实际数据生成，不是模型写的文字。
 */
import type {
  AiModelList,
  AiPendingAction,
  AiStep,
  AiTurn,
} from '#/api/core/ai-bot';

import { nextTick, onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { Microphone } from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';

import {
  activateAiModel,
  confirmAiAction,
  listAiModels,
  resetAiConversation,
  sendAiMessage,
} from '#/api/core/ai-bot';

import AiBotAvatar from './AiBotAvatar.vue';
import { renderMarkdown } from './markdown';
import { useVoiceInput } from './useVoiceInput';

interface ChatItem {
  error?: boolean;
  pending?: AiPendingAction[];
  role: 'assistant' | 'user';
  steps?: AiStep[];
  text: string;
}

const emit = defineEmits<{ openSettings: [] }>();

const HISTORY_KEY = 'callfans.aibot.history';

/** 读取上次的对话记录（只恢复文字；待确认卡片和后端会话不恢复，旧的卡片不能再执行） */
function loadHistory(): ChatItem[] {
  try {
    const raw = JSON.parse(localStorage.getItem(HISTORY_KEY) || '[]');
    if (!Array.isArray(raw)) return [];
    return raw
      .filter(
        (i) =>
          i &&
          typeof i.text === 'string' &&
          (i.role === 'user' || i.role === 'assistant'),
      )
      .map((i) => ({ error: !!i.error, role: i.role, text: i.text }));
  } catch {
    return [];
  }
}

const items = ref<ChatItem[]>(loadHistory());
const input = ref('');
const busy = ref(false);
const conversationId = ref('');
const models = ref<AiModelList | null>(null);
const box = ref<HTMLElement | null>(null);
/** 已处理（确认/取消）的待确认卡片 id → 结果 */
const resolved = ref<Record<string, 'approved' | 'declined'>>({});

watch(
  items,
  (v) => {
    try {
      const keep = v
        .filter((i) => i.text)
        .slice(-100)
        .map((i) => ({
          error: !!i.error,
          role: i.role,
          text: i.text.slice(0, 8000),
        }));
      localStorage.setItem(HISTORY_KEY, JSON.stringify(keep));
    } catch {
      /* 存储不可用就只保留在内存里 */
    }
  },
  { deep: true },
);

const voice = useVoiceInput(
  (t) => {
    input.value = (input.value ? `${input.value} ` : '') + t;
  },
  (kind, msg) =>
    ElMessage.error(
      kind === 'denied'
        ? $t('aiBot.chat.voiceNoMic')
        : `${$t('aiBot.chat.voiceFailed')}${msg ? `：${msg}` : ''}`,
    ),
);

/** 点示例/提示：填进输入框（不自动发送），用户可改一下再发 */
function fill(text: string) {
  input.value = text;
}

async function loadModels() {
  try {
    models.value = await listAiModels();
  } catch {
    models.value = null;
  }
}

async function scrollDown() {
  await nextTick();
  if (box.value) box.value.scrollTop = box.value.scrollHeight;
}

function errorText(code: string): string {
  if (code === 'max_rounds') return $t('aiBot.chat.tooManySteps');
  if (code === 'timeout') return $t('aiBot.chat.timeout');
  return code;
}

function applyTurn(t: AiTurn) {
  conversationId.value = t.conversationId;
  const steps = (t.steps ?? []).filter((s) => s.tool);
  if (t.reply || t.pending?.length || steps.length > 0) {
    items.value.push({
      pending: t.pending ?? [],
      role: 'assistant',
      steps,
      text: t.reply ?? '',
    });
  }
  if (t.error)
    items.value.push({
      error: true,
      role: 'assistant',
      text: errorText(t.error),
    });
}

async function send() {
  const text = input.value.trim();
  if (!text || busy.value) return;
  input.value = '';
  items.value.push({ role: 'user', text });
  busy.value = true;
  void scrollDown();
  try {
    applyTurn(await sendAiMessage(text, conversationId.value || undefined));
  } catch {
    // 业务错误由请求拦截器弹出；对话失效时开新对话
    if (!items.value.some((i) => i.error))
      items.value.push({
        error: true,
        role: 'assistant',
        text: $t('aiBot.chat.failed'),
      });
  } finally {
    busy.value = false;
    void scrollDown();
  }
}

async function decide(a: AiPendingAction, approve: boolean) {
  if (busy.value || resolved.value[a.id]) return;
  busy.value = true;
  resolved.value = {
    ...resolved.value,
    [a.id]: approve ? 'approved' : 'declined',
  };
  try {
    applyTurn(await confirmAiAction(conversationId.value, a.id, approve));
  } catch {
    ElMessage.error($t('aiBot.chat.failed'));
  } finally {
    busy.value = false;
    void scrollDown();
  }
}

async function newChat() {
  if (conversationId.value)
    void resetAiConversation(conversationId.value).catch(() => {});
  conversationId.value = '';
  items.value = [];
  resolved.value = {};
}

async function onSwitch(id: string) {
  try {
    models.value = await activateAiModel(id);
  } catch {
    // 拦截器已提示
  }
}

function onKey(e: KeyboardEvent) {
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault();
    void send();
  }
}

function detailLabel(k: string) {
  return $t(`aiBot.detail.${k}`);
}

onMounted(loadModels);

/** 外部入口（任务「AI 诊断」、数据中心「AI 问数」）直接发一条消息 */
async function sendText(text: string) {
  if (busy.value || !text.trim()) return;
  input.value = text;
  await send();
}

defineExpose({ loadModels, sendText });
</script>

<template>
  <div class="ai-chat" data-testid="ai-chat">
    <div class="ai-chat-top">
      <el-select
        v-if="models && (models.models.length > 0 || (models.platformModels?.length ?? 0) > 0)"
        :model-value="models.activeModelKey ?? models.activeId ?? undefined"
        size="small"
        style="width: 200px"
        data-testid="ai-model-select"
        @change="onSwitch"
      >
        <el-option
          v-for="m in models.models"
          :key="m.id"
          :disabled="!m.keyConfigured"
          :label="m.remark ? `${m.model} · ${m.remark}` : (m.model || m.name)"
          :value="m.id"
        />
        <el-option
          v-for="pm in models.platformModels || []"
          :key="`platform:${pm}`"
          :label="`平台模型 · ${pm}`"
          :value="`platform:${pm}`"
        />
      </el-select>
      <el-button
        v-else
        size="small"
        type="primary"
        data-testid="ai-go-settings"
        @click="emit('openSettings')"
      >
        {{ $t('aiBot.chat.configure') }}
      </el-button>
      <span class="ai-chat-spacer"></span>
      <el-button size="small" text @click="newChat">
        {{ $t('aiBot.chat.newChat') }}
      </el-button>
    </div>

    <div ref="box" class="ai-chat-body">
      <div v-if="items.length === 0" class="ai-chat-hint">
        <AiBotAvatar :size="64" class="ai-hint-avatar" />
        <p>{{ $t('aiBot.chat.welcome') }}</p>
        <ul>
          <li
            class="ai-example"
            data-testid="ai-example"
            @click="fill($t('aiBot.chat.example1'))"
          >
            {{ $t('aiBot.chat.example1') }}
          </li>
          <li
            class="ai-example"
            data-testid="ai-example"
            @click="fill($t('aiBot.chat.example2'))"
          >
            {{ $t('aiBot.chat.example2') }}
          </li>
          <li
            class="ai-example"
            data-testid="ai-example"
            @click="fill($t('aiBot.chat.example3'))"
          >
            {{ $t('aiBot.chat.example3') }}
          </li>
        </ul>
      </div>
      <div
        v-for="(it, i) in items"
        :key="i"
        class="ai-msg"
        :class="[`ai-msg-${it.role}`, { 'ai-msg-error': it.error }]"
      >
        <div v-if="it.steps?.length" class="ai-steps">
          <el-tag
            v-for="(s, j) in it.steps"
            :key="j"
            size="small"
            effect="plain"
            :type="s.ok ? 'info' : 'danger'"
          >
            {{ $t(`aiBot.tool.${s.tool}`) }}
          </el-tag>
        </div>
        <!-- 助手文本经 renderMarkdown 整体转义后才还原少量格式，不会注入标签 -->
        <!-- eslint-disable-next-line vue/no-v-html -->
        <div
          v-if="it.text && it.role === 'assistant' && !it.error"
          class="ai-text ai-md"
          data-testid="ai-text"
          v-html="renderMarkdown(it.text)"
        ></div>
        <div v-else-if="it.text" class="ai-text" data-testid="ai-text">
          {{ it.text }}
        </div>
        <div
          v-for="a in it.pending"
          :key="a.id"
          class="ai-pending"
          data-testid="ai-pending"
        >
          <div class="ai-pending-title">
            {{ $t('aiBot.confirm.title') }}：{{ $t(`aiBot.tool.${a.tool}`) }}
          </div>
          <dl>
            <template v-for="(v, k) in a.details" :key="k">
              <dt>{{ detailLabel(String(k)) }}</dt>
              <dd>{{ v }}</dd>
            </template>
          </dl>
          <details class="ai-args">
            <summary>{{ $t('aiBot.confirm.params') }}</summary>
            <pre>{{ JSON.stringify(a.args, null, 2) }}</pre>
          </details>
          <div v-if="!resolved[a.id]" class="ai-pending-actions">
            <el-button
              size="small"
              type="primary"
              :disabled="busy"
              data-testid="ai-confirm"
              @click="decide(a, true)"
            >
              {{ $t('aiBot.confirm.ok') }}
            </el-button>
            <el-button
              size="small"
              :disabled="busy"
              data-testid="ai-decline"
              @click="decide(a, false)"
            >
              {{ $t('aiBot.confirm.cancel') }}
            </el-button>
          </div>
          <el-tag
            v-else
            size="small"
            :type="resolved[a.id] === 'approved' ? 'success' : 'info'"
          >
            {{
              resolved[a.id] === 'approved'
                ? $t('aiBot.confirm.approved')
                : $t('aiBot.confirm.declined')
            }}
          </el-tag>
        </div>
      </div>
      <div v-if="busy" class="ai-msg ai-msg-assistant ai-thinking">
        <AiBotAvatar :size="22" thinking />
        {{ $t('aiBot.chat.thinking') }}
      </div>
    </div>

    <div v-if="voice.recording.value" class="ai-recording">
      {{ $t('aiBot.chat.voiceRecording') }}
    </div>
    <div class="ai-chat-input">
      <el-input
        v-model="input"
        :autosize="{ minRows: 1, maxRows: 5 }"
        :disabled="busy"
        :placeholder="$t('aiBot.chat.placeholder')"
        data-testid="ai-input"
        maxlength="4000"
        type="textarea"
        @keydown="onKey"
      />
      <el-button
        v-if="voice.supported"
        circle
        :loading="voice.transcribing.value"
        :type="voice.recording.value ? 'danger' : 'default'"
        :title="
          voice.recording.value
            ? $t('aiBot.chat.voiceStop')
            : $t('aiBot.chat.voice')
        "
        :disabled="busy"
        data-testid="ai-voice"
        @click="voice.toggle()"
      >
        <el-icon><Microphone /></el-icon>
      </el-button>
      <el-button
        type="primary"
        :disabled="busy || !input.trim()"
        data-testid="ai-send"
        @click="send"
      >
        {{ $t('aiBot.chat.send') }}
      </el-button>
    </div>
  </div>
</template>

<style scoped>
.ai-chat {
  display: flex;
  flex-direction: column;
  height: 100%;
}
.ai-chat-top {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-bottom: 8px;
}
.ai-chat-spacer {
  flex: 1;
}
.ai-chat-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 4px 2px;
}
.ai-chat-hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.ai-chat-hint ul {
  padding-left: 18px;
  margin: 6px 0;
}
.ai-msg {
  margin: 8px 0;
  max-width: 92%;
}
.ai-msg-user {
  margin-left: auto;
}
.ai-msg-user .ai-text {
  background: var(--el-color-primary-light-9);
}
.ai-text {
  white-space: pre-wrap;
  word-break: break-word;
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
  font-size: 13px;
  line-height: 1.55;
}
.ai-msg-error .ai-text {
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
}
.ai-steps {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-bottom: 4px;
}
.ai-pending {
  margin-top: 6px;
  padding: 8px 10px;
  border: 1px solid var(--el-color-warning-light-5);
  border-radius: 8px;
  background: var(--el-color-warning-light-9);
  font-size: 13px;
}
.ai-pending-title {
  font-weight: 600;
  margin-bottom: 4px;
}
.ai-pending dl {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 2px 10px;
  margin: 0;
}
.ai-pending dt {
  color: var(--el-text-color-secondary);
}
.ai-pending dd {
  margin: 0;
  word-break: break-all;
}
.ai-args {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.ai-args pre {
  margin: 4px 0 0;
  white-space: pre-wrap;
}
.ai-pending-actions {
  display: flex;
  gap: 8px;
  margin-top: 8px;
}
.ai-hint-avatar {
  margin: 8px auto 12px;
}

.ai-thinking {
  display: flex;
  gap: 8px;
  align-items: center;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.ai-chat-input {
  display: flex;
  gap: 8px;
  align-items: flex-end;
  padding-top: 8px;
}
.ai-example {
  cursor: pointer;
  color: var(--el-color-primary);
}

.ai-recording {
  padding-top: 6px;
  font-size: 12px;
  color: var(--el-color-danger);
}

.ai-md {
  white-space: normal;
}

.ai-md :deep(h3),
.ai-md :deep(h4),
.ai-md :deep(h5) {
  margin: 8px 0 4px;
  font-size: 13px;
  font-weight: 600;
}

.ai-md :deep(p) {
  margin: 0 0 6px;
}

.ai-md :deep(p:last-child) {
  margin-bottom: 0;
}

.ai-md :deep(ol),
.ai-md :deep(ul) {
  padding-left: 20px;
  margin: 4px 0;
}

.ai-md :deep(code) {
  padding: 0 4px;
  background: var(--el-fill-color);
  border-radius: 4px;
}
</style>
