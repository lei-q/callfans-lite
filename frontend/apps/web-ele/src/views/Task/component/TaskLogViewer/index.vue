<script setup lang="ts">
import { python } from '@codemirror/lang-python';
import { EditorState } from '@codemirror/state';
import { oneDark } from '@codemirror/theme-one-dark';
import { EditorView, lineNumbers } from '@codemirror/view';
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { getRpaJobTaskLogChunk } from '#/api';
import {
  listTaskRecordingsByRpa,
  type TaskRecording,
} from '#/api/core/task-recording';

const props = defineProps<{ taskId?: number | string }>();
const loading = ref(false);
const logText = ref('');
const editorHost = ref<HTMLElement | null>(null);

let editorView: EditorView | undefined;

const taskId = computed(() => (props.taskId == null ? '' : String(props.taskId)));

// ---------------- 录屏与日志联动 ----------------
/** 这条子任务（rpaTaskId）的录像分段 */
const recordings = ref<TaskRecording[]>([]);
const activePart = ref(0);
const videoEl = ref<HTMLVideoElement | null>(null);
const seekHint = ref('');
const currentRecording = computed(
  () => recordings.value[activePart.value] ?? null,
);

async function loadRecordings() {
  recordings.value = [];
  activePart.value = 0;
  seekHint.value = '';
  if (!/^[A-Za-z0-9_.:-]{1,80}$/.test(taskId.value)) return;
  try {
    recordings.value = await listTaskRecordingsByRpa(taskId.value);
  } catch {
    recordings.value = [];
  }
}

function switchPart(index: number) {
  activePart.value = index;
  seekHint.value = '';
}

/** 日志行首的时间（MM-DD HH:mm:ss 或 yyyy-MM-dd HH:mm:ss）→ 毫秒时间戳 */
function lineTimeMs(text: string): null | number {
  const m =
    /^(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2}):(\d{2})/.exec(text.trim()) ??
    /^(\d{2})-(\d{2}) (\d{2}):(\d{2}):(\d{2})/.exec(text.trim());
  if (!m) return null;
  let year: number;
  let month: number;
  let day: number;
  let hour: number;
  let minute: number;
  let second: number;
  if (m.length === 7) {
    year = Number(m[1]);
    month = Number(m[2]);
    day = Number(m[3]);
    hour = Number(m[4]);
    minute = Number(m[5]);
    second = Number(m[6]);
  } else {
    // MM-DD：年份取当前录像的开始时间，没有就用今年
    const base = recordings.value.find((r) => r.startedAt)?.startedAt;
    year = base ? Number(base.slice(0, 4)) : new Date().getFullYear();
    month = Number(m[1]);
    day = Number(m[2]);
    hour = Number(m[3]);
    minute = Number(m[4]);
    second = Number(m[5]);
  }
  return new Date(year, month - 1, day, hour, minute, second).getTime();
}

/** 点日志行：找到覆盖该时间的录像分段并跳到对应进度 */
function seekToLogLine(text: string) {
  if (recordings.value.length === 0) return;
  const t = lineTimeMs(text);
  if (t == null) return;
  const index = recordings.value.findIndex((r) => {
    if (!r.startedAt || r.durationMs == null) return false;
    const start = new Date(r.startedAt.replace(' ', 'T')).getTime();
    return t >= start - 1000 && t <= start + r.durationMs + 1000;
  });
  if (index < 0) {
    const hasTime = recordings.value.some((r) => r.startedAt);
    seekHint.value = hasTime
      ? $t('task.recording.logOutOfRange')
      : $t('task.recording.logNoTime');
    return;
  }
  activePart.value = index;
  seekHint.value = '';
  const rec = recordings.value[index]!;
  const offset = Math.max(
    0,
    (t - new Date(rec.startedAt!.replace(' ', 'T')).getTime()) / 1000,
  );
  void nextTick(() => {
    const v = videoEl.value;
    if (!v) return;
    try {
      v.currentTime = Math.min(offset, Number.isFinite(v.duration) ? v.duration : offset);
    } catch {
      /* 元数据还没加载好时忽略，用户可再点一次 */
    }
  });
}

function destroyEditor() {
  editorView?.destroy();
  editorView = undefined;
}

function mountEditor() {
  destroyEditor();
  const parent = editorHost.value;
  if (!parent) return;

  const doc = logText.value || '';
  const state = EditorState.create({
    doc,
    extensions: [
      lineNumbers(),
      python(),
      oneDark,
      EditorState.readOnly.of(true),
      EditorView.editable.of(false),
      // 点日志行：如果这一行带时间、且这条子任务有录屏，就跳到录屏对应进度
      EditorView.domEventHandlers({
        click(event, view) {
          const pos = view.posAtCoords({
            x: event.clientX,
            y: event.clientY,
          });
          if (pos == null) return false;
          seekToLogLine(view.state.doc.lineAt(pos).text);
          return false;
        },
      }),
      EditorView.theme({
        '&': {
          height: '100%',
          minHeight: 'min(75vh, 720px)',
        },
        '.cm-scroller': {
          overflow: 'auto',
          fontFamily:
            'ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, "Liberation Mono", "Courier New", monospace',
          fontSize: '13px',
          lineHeight: '1.5',
        },
        '.cm-content': {
          paddingBlock: '12px',
          paddingInline: '4px',
        },
        '.cm-gutters': {
          borderRight: '1px solid rgb(255 255 255 / 12%)',
        },
      }),
    ],
  });

  editorView = new EditorView({ parent, state });
}

/** 实时日志：每 2 秒按字节偏移拉取新增内容，追加到编辑器并滚到底；任务结束后停止 */
let pollTimer: ReturnType<typeof setTimeout> | undefined;
let offset = 0;
let polling = 0;
const live = ref(false);

function stopPolling() {
  polling += 1;
  live.value = false;
  if (pollTimer) clearTimeout(pollTimer);
  pollTimer = undefined;
}

function appendLog(chunk: string) {
  if (!chunk) return;
  logText.value += chunk;
  const v = editorView;
  if (!v) return;
  const nearBottom =
    v.scrollDOM.scrollHeight - v.scrollDOM.scrollTop - v.scrollDOM.clientHeight < 80;
  v.dispatch({ changes: { from: v.state.doc.length, insert: chunk } });
  if (nearBottom) v.scrollDOM.scrollTop = v.scrollDOM.scrollHeight;
}

async function loadLog() {
  stopPolling();
  offset = 0;
  logText.value = '';
  if (!taskId.value) {
    logText.value = $t('task.runningLogEmpty');
    return;
  }
  const gen = polling;
  loading.value = true;
  let first = true;
  const tick = async () => {
    if (gen !== polling) return;
    try {
      const r = await getRpaJobTaskLogChunk(taskId.value, offset);
      if (gen !== polling) return;
      offset = r.offset;
      if (first) {
        first = false;
        logText.value = r.log;
        loading.value = false;
        await nextTick();
        mountEditor();
        const v = editorView;
        if (v) v.scrollDOM.scrollTop = v.scrollDOM.scrollHeight;
      } else {
        appendLog(r.log);
      }
      if (r.finished) {
        live.value = false;
        if (!logText.value) {
          logText.value = $t('task.runningLogEmpty');
          await nextTick();
          mountEditor();
        }
        return;
      }
      live.value = true;
    } catch {
      if (first) {
        first = false;
        loading.value = false;
        logText.value = $t('task.runningLogEmpty');
        return;
      }
    }
    pollTimer = setTimeout(tick, 2000);
  };
  await tick();
}

watch(taskId, () => {
  void loadLog();
  void loadRecordings();
});

onMounted(() => {
  void loadLog();
  void loadRecordings();
});

onBeforeUnmount(() => {
  stopPolling();
  destroyEditor();
});
</script>

<template>
  <div class="task-log-viewer">
    <div v-if="live" class="task-log-viewer__live">实时更新中</div>

    <div v-if="recordings.length > 0" class="tlv-rec">
      <div class="tlv-rec-head">
        <span class="tlv-rec-title">{{ $t('task.recording.logPlayerTitle') }}</span>
        <div v-if="recordings.length > 1" class="tlv-rec-parts">
          <button
            v-for="(r, i) in recordings"
            :key="r.id"
            class="tlv-rec-part"
            :class="{ 'tlv-rec-part--active': i === activePart }"
            type="button"
            @click="switchPart(i)"
          >
            {{ $t('task.recording.part', { n: r.partNo }) }}
          </button>
        </div>
        <span class="tlv-rec-hint">
          {{ seekHint || $t('task.recording.logSeekHint') }}
        </span>
      </div>
      <video
        ref="videoEl"
        class="tlv-rec-video"
        :src="currentRecording?.url || undefined"
        controls
        preload="metadata"
      ></video>
    </div>

    <div v-loading="loading" class="task-log-viewer__panel">
      <div ref="editorHost" class="task-log-viewer__host"></div>
    </div>
  </div>
</template>

<style scoped>
.task-log-viewer {
  position: relative;
  height: 100%;
}

.task-log-viewer__live {
  position: absolute;
  top: 8px;
  right: 14px;
  z-index: 2;
  padding: 1px 10px;
  border-radius: 999px;
  background: rgb(34 197 94 / 20%);
  color: #86efac;
  font-size: 12px;
}

.task-log-viewer__panel {
  height: 100%;
  min-height: 200px;
  border: 1px solid var(--el-border-color);
  border-radius: var(--el-border-radius-base);
  overflow: hidden;
}

.task-log-viewer__host {
  height: 100%;
  min-height: min(75vh, 720px);
}

.task-log-viewer__host :deep(.cm-editor) {
  height: 100%;
  min-height: min(75vh, 720px);
}

.task-log-viewer__host :deep(.cm-editor.cm-focused) {
  outline: none;
}

.tlv-rec {
  padding: 8px 10px 10px;
  margin-bottom: 10px;
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}

.tlv-rec-head {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-bottom: 8px;
}

.tlv-rec-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.tlv-rec-parts {
  display: flex;
  gap: 4px;
}

.tlv-rec-part {
  padding: 1px 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  cursor: pointer;
  background: transparent;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 999px;
}

.tlv-rec-part--active {
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-7);
}

.tlv-rec-hint {
  margin-left: auto;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.tlv-rec-video {
  width: 100%;
  max-height: 260px;
  background: #000;
  border-radius: 6px;
}
</style>
