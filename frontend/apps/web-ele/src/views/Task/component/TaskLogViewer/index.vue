<script setup lang="ts">
import { python } from '@codemirror/lang-python';
import { EditorState } from '@codemirror/state';
import { oneDark } from '@codemirror/theme-one-dark';
import { EditorView, lineNumbers } from '@codemirror/view';
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { getRpaJobTaskLogChunk } from '#/api';

const props = defineProps<{ taskId?: number | string }>();
const loading = ref(false);
const logText = ref('');
const editorHost = ref<HTMLElement | null>(null);

let editorView: EditorView | undefined;

const taskId = computed(() => (props.taskId == null ? '' : String(props.taskId)));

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
});

onMounted(() => {
  void loadLog();
});

onBeforeUnmount(() => {
  stopPolling();
  destroyEditor();
});
</script>

<template>
  <div class="task-log-viewer">
    <div v-if="live" class="task-log-viewer__live">实时更新中</div>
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
</style>
