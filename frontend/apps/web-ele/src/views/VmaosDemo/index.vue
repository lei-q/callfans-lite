<script setup lang="ts">
import type { RawVmaosTicket } from '#/api/core/vmaos-ticket';
import type { VmaosConnectionState } from '#/components/Vmaos/types';

import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';

import { extractTicketFromSocialResponse } from '#/api/core/vmaos-ticket';
import Vmaos from '#/components/Vmaos/index.vue';

const viewerRef = ref<InstanceType<typeof Vmaos> | null>(null);
const connectionState = ref<VmaosConnectionState>('idle');
const aspectRatio = ref<number | null>(null);

// 模式：backend（后端取票据） | manual（手动粘贴）
const mode = ref<'backend' | 'manual'>('manual');

// ── 后端模式 ──
// 设备 ID 是 19 位雪花 ID（> Number.MAX_SAFE_INTEGER），必须全程按 string 处理，
// 绝不能用 type="number" / v-model.number，否则会被转成 Number 而丢精度。
const inputDeviceId = ref<string>('');
const currentDeviceId = computed(() => inputDeviceId.value.trim());

/** 传给 Vmaos 的设备对象：手动票据模式下不带 deviceId，只保留云机标识 */
const demoDevice = computed(() => ({
  chipCode: 'CLOUD_PHONE',
  deviceId: mode.value === 'backend' ? currentDeviceId.value : undefined,
}));

// ── 手动票据模式 ──
/** 粘贴任意一层 JSON：social 响应、官方 data 层、或 ticket 层本身都行 */
const rawTicketText = ref<string>('');
const parsedManualTicket = ref<RawVmaosTicket | null>(null);
const manualError = ref<string>('');

function tryParseManualTicket() {
  manualError.value = '';
  parsedManualTicket.value = null;
  if (!rawTicketText.value.trim()) return;
  let obj: any;
  try {
    obj = JSON.parse(rawTicketText.value);
  } catch {
    manualError.value = 'JSON 解析失败，请检查语法';
    return;
  }
  try {
    // 尝试三层兼容提取
    let ticket: RawVmaosTicket | undefined;
    // 1) social 响应层 { code:200, data:{ main:{ ticket:{...} } } }
    if (obj.code === 200 && obj?.data?.main?.ticket) {
      ticket = extractTicketFromSocialResponse(obj);
    }
    // 2) 官方 data 层 { signalServerUrl, roomId, token, ... }
    else if (
      typeof obj.signalServerUrl === 'string' &&
      typeof obj.roomId === 'string' &&
      typeof obj.token === 'string'
    ) {
      ticket = obj as RawVmaosTicket;
    }
    // 3) 官方 envelope { code:200000000, data:{ ... } }
    else if (obj.code === 200000000 && obj.data) {
      ticket = obj.data as RawVmaosTicket;
    }
    if (!ticket) {
      manualError.value = '无法识别的票据 JSON 结构，请粘贴完整响应';
      return;
    }
    // 基本字段校验
    for (const k of ['signalServerUrl', 'roomId', 'token', 'expiresAt']) {
      if (!ticket[k as keyof RawVmaosTicket]) {
        manualError.value = `票据缺少字段：${k}`;
        return;
      }
    }
    if (!Array.isArray(ticket.turnServerUris) || ticket.turnServerUris.length === 0) {
      manualError.value = '票据缺少 turnServerUris';
      return;
    }
    parsedManualTicket.value = ticket;
  } catch (e) {
    manualError.value = e instanceof Error ? e.message : '票据校验失败';
  }
}

watch(rawTicketText, tryParseManualTicket, { immediate: false });

// ── 生命周期 ──
onMounted(() => {
  document.title = 'VMAOS WebRTC 投屏验证';
});

onBeforeUnmount(() => {
  viewerRef.value?.destroy();
});

function handleReconnect() {
  if (viewerRef.value) {
    viewerRef.value.reconnect();
  } else {
    ElMessage.warning('尚未连接');
  }
}
</script>

<template>
  <div class="vmaos-demo">
    <header class="vmaos-demo__header">
      <h1>VMAOS WebRTC 投屏验证</h1>
      <p class="vmaos-demo__hint">
        白名单页面，用于独立调试 components/Vmaos 云机组件。手动票据模式下不需要登录态。
      </p>
    </header>

    <!-- 模式切换 -->
    <div class="vmaos-demo__tabs">
      <button
        class="vmaos-demo__tab"
        :class="{ active: mode === 'manual' }"
        @click="mode = 'manual'"
      >
        手动粘贴票据（推荐）
      </button>
      <button
        class="vmaos-demo__tab"
        :class="{ active: mode === 'backend' }"
        @click="mode = 'backend'"
      >
        后端取票据（需要登录）
      </button>
    </div>

    <section class="vmaos-demo__panel">
      <!-- 手动模式 -->
      <div v-if="mode === 'manual'" class="vmaos-demo__manual">
        <textarea
          v-model="rawTicketText"
          class="vmaos-demo__textarea"
          placeholder='粘贴 connection-ticket 响应 JSON，例如：&#10;{"code":200000000,"data":{"signalServerUrl":"wss://...","roomId":"...","token":"...","turnServerUris":["turn:..."],"expiresAt":"..."}}&#10;或后端 social 响应、或直接 ticket 层字段'
        />
        <p v-if="manualError" class="vmaos-demo__error">{{ manualError }}</p>
        <p v-else-if="parsedManualTicket" class="vmaos-demo__ok">
          ✅ 票据有效，票据过期：{{ parsedManualTicket.expiresAt }}
        </p>
      </div>

      <!-- 后端模式 -->
      <label v-else class="vmaos-demo__label">
        设备 ID：
        <input
          v-model="inputDeviceId"
          type="text"
          inputmode="numeric"
          autocomplete="off"
          placeholder="例如 2117450746055131138"
        />
      </label>

      <div class="vmaos-demo__controls">
        <button
          type="button"
          class="btn btn-primary"
          :disabled="mode === 'manual' ? !parsedManualTicket : !currentDeviceId"
          @click="handleReconnect"
        >
          重连
        </button>
      </div>

      <div class="vmaos-demo__meta">
        <span>状态：<b>{{ connectionState }}</b></span>
        <span v-if="aspectRatio !== null">宽高比：{{ aspectRatio.toFixed(3) }}</span>
      </div>
    </section>

    <section class="vmaos-demo__stage">
      <Vmaos
        v-if="mode === 'manual' ? parsedManualTicket : currentDeviceId"
        ref="viewerRef"
        :device="demoDevice"
        :manual-ticket="
          mode === 'manual' ? (parsedManualTicket ?? undefined) : undefined
        "
        :readonly="false"
        @connection-state="(s) => (connectionState = s)"
        @aspect-ratio-change="(r) => (aspectRatio = r)"
      />
      <div v-else class="vmaos-demo__empty">
        {{
          mode === 'manual'
            ? '请粘贴有效的票据 JSON'
            : '请输入有效的设备 ID'
        }}
      </div>
    </section>
  </div>
</template>

<style scoped>
.vmaos-demo {
  min-height: 100vh;
  padding: 16px;
  background: #14161b;
  color: #e6e8eb;
  font-family: Inter, system-ui, sans-serif;
}

@media (min-width: 768px) {
  .vmaos-demo {
    padding: 24px;
  }
}

.vmaos-demo__header h1 {
  margin: 0 0 4px;
  font-size: 20px;
  font-weight: 600;
}

.vmaos-demo__hint {
  margin: 0 0 12px;
  font-size: 13px;
  color: #8b8f98;
}

.vmaos-demo__tabs {
  display: flex;
  gap: 4px;
  margin-bottom: 12px;
}

.vmaos-demo__tab {
  padding: 6px 14px;
  border: 1px solid #2d3139;
  border-radius: 6px;
  background: transparent;
  color: #8b8f98;
  cursor: pointer;
  font: inherit;
  font-size: 13px;

  &.active {
    background: #2a3b7a;
    border-color: #3d7aff;
    color: #fff;
  }
}

.vmaos-demo__panel {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  align-items: flex-start;
  padding: 14px 16px;
  margin-bottom: 16px;
  border-radius: 8px;
  background: #1f2228;
}

.vmaos-demo__manual {
  display: flex;
  flex-direction: column;
  gap: 6px;
  flex: 1 1 100%;
}

.vmaos-demo__textarea {
  width: 100%;
  min-height: 140px;
  padding: 10px 12px;
  border: 1px solid #2d3139;
  border-radius: 6px;
  background: #14161b;
  color: #c8cdd5;
  font: 12px/1.5 Menlo, Consolas, monospace;
  resize: vertical;
}

.vmaos-demo__error {
  margin: 0;
  font-size: 12px;
  color: #ff6b6b;
}

.vmaos-demo__ok {
  margin: 0;
  font-size: 12px;
  color: #5ee6a3;
}

.vmaos-demo__label {
  display: inline-flex;
  gap: 8px;
  align-items: center;
  font-size: 14px;

  input {
    min-width: 280px;
    padding: 6px 10px;
    border: 1px solid #2d3139;
    border-radius: 4px;
    background: #14161b;
    color: inherit;
    font: inherit;
  }
}

.vmaos-demo__controls {
  display: flex;
  gap: 8px;
}

.btn {
  padding: 6px 16px;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font: inherit;
}

.btn-primary {
  background: #3d7aff;
  color: #fff;

  &:disabled {
    background: #3b3f47;
    cursor: not-allowed;
  }
}

.vmaos-demo__meta {
  display: flex;
  gap: 16px;
  font-size: 13px;
  color: #8b8f98;
  flex: 1 1 auto;
  justify-content: flex-end;

  b {
    color: #e6e8eb;
  }
}

.vmaos-demo__stage {
  width: 100%;
  height: 70vh;
  min-height: 400px;
  border-radius: 8px;
  overflow: hidden;
  background: #000;
}

.vmaos-demo__empty {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  color: #5a5f6a;
}
</style>
