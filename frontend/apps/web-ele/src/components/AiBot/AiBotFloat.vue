<script lang="ts" setup>
/**
 * 悬浮的 AI 机器人：右下角可拖动的悬浮球，点击展开悬浮聊天窗口（不遮挡页面，可边操作边对话）。
 * 位置记在 localStorage；拖动超过 4px 视为拖动，不触发点击。
 */
import { onBeforeUnmount, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import { Close, Setting } from '@element-plus/icons-vue';

import AiModelCard from '#/views/Platform/pages/system/AiModelCard.vue';

import AiBotAvatar from './AiBotAvatar.vue';
import AiBotChat from './AiBotChat.vue';
import { registerAiBot } from './bot-bus';

const POS_KEY = 'callfans.aibot.pos';
const SIZE = 56;

const open = ref(false);
const settingsOpen = ref(false);
const chat = ref<InstanceType<typeof AiBotChat> | null>(null);
const pos = ref({ x: 0, y: 0 });
let drag: null | {
  moved: boolean;
  ox: number;
  oy: number;
  sx: number;
  sy: number;
} = null;

function clamp(x: number, y: number) {
  return {
    x: Math.min(Math.max(0, x), window.innerWidth - SIZE),
    y: Math.min(Math.max(0, y), window.innerHeight - SIZE),
  };
}

function onDown(e: PointerEvent) {
  drag = {
    moved: false,
    ox: pos.value.x,
    oy: pos.value.y,
    sx: e.clientX,
    sy: e.clientY,
  };
  (e.currentTarget as HTMLElement).setPointerCapture?.(e.pointerId);
}

function onMove(e: PointerEvent) {
  if (!drag) return;
  const dx = e.clientX - drag.sx;
  const dy = e.clientY - drag.sy;
  if (Math.abs(dx) + Math.abs(dy) > 4) drag.moved = true;
  if (drag.moved) pos.value = clamp(drag.ox + dx, drag.oy + dy);
}

function onUp() {
  if (!drag) return;
  const moved = drag.moved;
  drag = null;
  if (moved) {
    avoidProjectionObstruction();
    try {
      localStorage.setItem(POS_KEY, JSON.stringify(pos.value));
    } catch {
      /* ignore */
    }
  } else {
    open.value = !open.value;
  }
}

function onResize() {
  pos.value = clamp(pos.value.x, pos.value.y);
  avoidProjectionObstruction();
}

/** 投屏/设备画面所在容器：悬浮球不能压在这些区域上，避免遮挡设备画面 */
const OBSTRUCTION_SELECTOR = [
  '#matrix-detail-scrcpy-host',
  '.lite-large',
  '.gy-drag-modal',
  '.scrcpy-overlay',
].join(',');

function obstructionRects(): DOMRect[] {
  if (typeof document === 'undefined') return [];
  const out: DOMRect[] = [];
  document.querySelectorAll<HTMLElement>(OBSTRUCTION_SELECTOR).forEach((el) => {
    const style = window.getComputedStyle(el);
    if (style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0')
      return;
    const r = el.getBoundingClientRect();
    if (r.width < 20 || r.height < 20) return;
    if (r.bottom <= 0 || r.right <= 0 || r.top >= window.innerHeight || r.left >= window.innerWidth) return;
    out.push(r);
  });
  return out;
}

function hitObstruction(x: number, y: number, rects: DOMRect[]): DOMRect | null {
  const box = { left: x, right: x + SIZE, top: y, bottom: y + SIZE };
  for (const r of rects) {
    if (
      box.right <= r.left ||
      box.left >= r.right ||
      box.bottom <= r.top ||
      box.top >= r.bottom
    )
      continue;
    return r;
  }
  return null;
}

function avoidProjectionObstruction() {
  if (drag || typeof window === 'undefined') return;
  const rects = obstructionRects();
  if (rects.length === 0) return;
  const cur = clamp(pos.value.x, pos.value.y);
  const blocker = hitObstruction(cur.x, cur.y, rects);
  if (!blocker) {
    if (cur.x !== pos.value.x || cur.y !== pos.value.y) pos.value = cur;
    return;
  }
  const candidates = [
    // 优先挪到遮挡物左侧（矩阵右侧详情栏/投屏面板时留在设备列表区域）
    { x: blocker.left - SIZE - 12, y: cur.y },
    { x: blocker.left - SIZE - 12, y: window.innerHeight - SIZE - 80 },
    { x: 16, y: window.innerHeight - SIZE - 80 },
    { x: 16, y: 72 },
    { x: window.innerWidth - SIZE - 24, y: 72 },
    { x: window.innerWidth - SIZE - 24, y: window.innerHeight - SIZE - 80 },
    { x: cur.x, y: blocker.top - SIZE - 12 },
    { x: cur.x, y: blocker.bottom + 12 },
  ];
  for (const c of candidates) {
    const p = clamp(c.x, c.y);
    if (!hitObstruction(p.x, p.y, rects)) {
      pos.value = p;
      return;
    }
  }
}

/** 页面入口（AI 诊断 / AI 问数）拿到打开通道：展开窗口，有 prompt 就直接发 */
function openWithPrompt(prompt?: string) {
  open.value = true;
  if (prompt) void chat.value?.sendText(prompt);
}

let unregisterBus: (() => void) | null = null;
let obstructionTimer: ReturnType<typeof setInterval> | null = null;

onMounted(() => {
  let p = {
    x: window.innerWidth - SIZE - 24,
    y: window.innerHeight - SIZE - 80,
  };
  try {
    const saved = JSON.parse(localStorage.getItem(POS_KEY) || 'null');
    if (saved && typeof saved.x === 'number' && typeof saved.y === 'number')
      p = saved;
  } catch {
    /* ignore */
  }
  pos.value = clamp(p.x, p.y);
  window.addEventListener('resize', onResize);
  unregisterBus = registerAiBot(openWithPrompt);
  // 详情栏/投屏面板打开后 DOM 变化不一定触发 resize，定时轻量检查是否压住设备画面
  setTimeout(avoidProjectionObstruction, 300);
  obstructionTimer = setInterval(avoidProjectionObstruction, 800);
});
onBeforeUnmount(() => {
  window.removeEventListener('resize', onResize);
  unregisterBus?.();
  if (obstructionTimer) clearInterval(obstructionTimer);
});

/** 直接在窗口里弹出模型配置（不跳转页面，没有菜单权限也能配） */
function openSettings() {
  settingsOpen.value = true;
}

function onSettingsClosed() {
  void chat.value?.loadModels();
}

/** 面板贴着悬浮球：球在屏幕下半部分就向上展开，右半部分就向左展开 */
function panelStyle() {
  const w = Math.min(400, window.innerWidth - 16);
  const h = Math.min(560, window.innerHeight - 16);
  const left = Math.min(
    Math.max(8, pos.value.x + SIZE - w),
    window.innerWidth - w - 8,
  );
  const below = pos.value.y < window.innerHeight / 2;
  const top = below
    ? Math.min(pos.value.y + SIZE + 8, window.innerHeight - h - 8)
    : Math.max(8, pos.value.y - h - 8);
  return {
    height: `${h}px`,
    left: `${left}px`,
    top: `${top}px`,
    width: `${w}px`,
  };
}
</script>

<template>
  <Teleport to="body">
    <!-- 用 v-show：关闭窗口只是隐藏，对话不会丢 -->
    <div
      v-show="open"
      class="ai-float-panel"
      :style="panelStyle()"
      data-testid="ai-float-panel"
    >
      <div class="ai-float-head">
        <span class="ai-float-title">
          <AiBotAvatar :size="26" />
          {{ $t('aiBot.title') }}
        </span>
        <span>
          <button
            type="button"
            class="ai-float-close"
            :aria-label="$t('aiBot.chat.configure')"
            data-testid="ai-float-settings"
            @click="openSettings"
          >
            <el-icon><Setting /></el-icon>
          </button>
          <button
            type="button"
            class="ai-float-close"
            :aria-label="$t('aiBot.chat.close')"
            @click="open = false"
          >
            <el-icon><Close /></el-icon>
          </button>
        </span>
      </div>
      <div class="ai-float-body">
        <AiBotChat ref="chat" @open-settings="openSettings" />
      </div>
    </div>
    <button
      type="button"
      class="ai-float-ball"
      :style="{ left: `${pos.x}px`, top: `${pos.y}px` }"
      :aria-label="$t('aiBot.title')"
      :title="$t('aiBot.title')"
      data-testid="ai-float-ball"
      @pointerdown="onDown"
      @pointermove="onMove"
      @pointerup="onUp"
    >
      <AiBotAvatar :size="56" />
    </button>
    <el-dialog
      v-model="settingsOpen"
      :title="$t('aiBot.settings.title')"
      width="640px"
      append-to-body
      @closed="onSettingsClosed"
    >
      <AiModelCard />
    </el-dialog>
  </Teleport>
</template>

<style scoped>
.ai-float-ball {
  position: fixed;
  z-index: 2100;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 56px;
  height: 56px;
  padding: 0;
  cursor: grab;
  touch-action: none;
  user-select: none;
  background: transparent;
  border: 0;
  border-radius: 9999px;
  box-shadow: 0 4px 14px rgb(0 0 0 / 28%);
}

.ai-float-ball:active {
  cursor: grabbing;
}

.ai-float-panel {
  position: fixed;
  z-index: 2099;
  display: flex;
  flex-direction: column;
  background: var(--el-bg-color-overlay, #fff);
  border: 1px solid var(--el-border-color-light);
  border-radius: 12px;
  box-shadow: 0 8px 28px rgb(0 0 0 / 22%);
}

.ai-float-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 14px;
  font-weight: 600;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.ai-float-title {
  display: inline-flex;
  gap: 8px;
  align-items: center;
}

.ai-float-close {
  margin-left: 4px;
  padding: 2px;
  color: inherit;
  cursor: pointer;
  background: transparent;
  border: 0;
}

.ai-float-body {
  flex: 1;
  min-height: 0;
  padding: 10px 12px 12px;
}
</style>
