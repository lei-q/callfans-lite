<script setup lang="ts">
import { python } from '@codemirror/lang-python';
import { EditorState } from '@codemirror/state';
import { oneDark } from '@codemirror/theme-one-dark';
import { EditorView, lineNumbers } from '@codemirror/view';
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useRoute } from 'vue-router';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { socialClient } from '#/api/request';

const route = useRoute();
const loading = ref(false);
const content = ref('');
const editorHost = ref<HTMLElement | null>(null);
let editorView: EditorView | undefined;

function tr(key: string, fallback: string) {
  const text = String($t(key as any));
  return text && text !== key ? text : fallback;
}

const pageTitle = computed(() => tr('viewFile.fileInformation', '文件信息'));
const noDataText = computed(() => tr('viewFile.noData', '暂无数据'));
const loadFailedText = computed(() => tr('viewFile.loadFailed', '文件加载失败'));

const fileUrl = computed(() => {
  const queryValue = route.query.fileUrl;
  if (typeof queryValue !== 'string' || !queryValue) return '';
  try {
    return decodeURIComponent(queryValue);
  } catch {
    return queryValue;
  }
});

function destroyEditor() {
  editorView?.destroy();
  editorView = undefined;
}

function mountEditor() {
  destroyEditor();
  const host = editorHost.value;
  if (!host) return;
  const state = EditorState.create({
    doc: content.value || '',
    extensions: [
      lineNumbers(),
      python(),
      oneDark,
      EditorState.readOnly.of(true),
      EditorView.editable.of(false),
      EditorView.lineWrapping,
      EditorView.theme({
        '&': {
          height: '100%',
          minHeight: 'min(75vh, 720px)',
        },
        '.cm-scroller': {
          overflowY: 'auto',
          overflowX: 'hidden',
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
  editorView = new EditorView({ parent: host, state });
}

function resolveRequestPath(rawUrl: string) {
  if (!rawUrl) return '';
  try {
    const urlObj = new URL(rawUrl);
    const pathWithQuery = `${urlObj.pathname}${urlObj.search || ''}`;
    return pathWithQuery.startsWith('/social/')
      ? pathWithQuery.replace(/^\/social/, '')
      : pathWithQuery;
  } catch {
    const pathWithQuery = rawUrl.startsWith('/') ? rawUrl : `/${rawUrl}`;
    return pathWithQuery.startsWith('/social/')
      ? pathWithQuery.replace(/^\/social/, '')
      : pathWithQuery;
  }
}

/** 统一从 socialClient 响应中取出文本（兼容 string / axios response / arraybuffer） */
function extractResponseText(result: unknown): string {
  if (typeof result === 'string') {
    return result;
  }
  if (result instanceof ArrayBuffer) {
    return new TextDecoder('utf-8', { fatal: false }).decode(result);
  }
  if (result instanceof Uint8Array) {
    return new TextDecoder('utf-8', { fatal: false }).decode(result);
  }
  if (result && typeof result === 'object' && 'data' in result) {
    return extractResponseText((result as { data?: unknown }).data);
  }
  return '';
}

async function loadFileContent() {
  if (!fileUrl.value) {
    content.value = noDataText.value;
    return;
  }
  loading.value = true;
  try {
    const requestPath = resolveRequestPath(fileUrl.value);
    const raw = await socialClient.request(requestPath, {
      method: 'GET',
      responseType: 'text',
    });
    const text = extractResponseText(raw);
    content.value = text.length > 0 ? text : noDataText.value;
  } catch {
    content.value = noDataText.value;
    ElMessage.error(loadFailedText.value);
  } finally {
    loading.value = false;
  }
}

watch([content, loading], async () => {
  if (loading.value) return;
  await nextTick();
  mountEditor();
});

onMounted(() => {
  void loadFileContent();
});

onBeforeUnmount(() => {
  destroyEditor();
});
</script>

<template>
  <div class="log">
    <div class="title">{{ pageTitle }}</div>
    <div v-loading="loading" class="panel">
      <div ref="editorHost" class="host"></div>
    </div>
  </div>
</template>

<style scoped>
.log {
  box-sizing: border-box;
  min-height: 100vh;
  padding: 24px 40px 40px;
  background: var(--el-bg-color-page);
}

.title {
  margin: 0 0 16px;
  color: rgb(0 0 0 / 85%);
  font-size: 16px;
  font-weight: 500;
  line-height: 22px;
}

.panel {
  min-height: 200px;
  overflow: hidden;
  border: 1px solid var(--el-border-color);
  border-radius: var(--el-border-radius-base);
}

.host {
  min-height: min(75vh, 720px);
}

.host :deep(.cm-editor) {
  height: 100%;
  min-height: min(75vh, 720px);
}

.host :deep(.cm-editor.cm-focused) {
  outline: none;
}
</style>
