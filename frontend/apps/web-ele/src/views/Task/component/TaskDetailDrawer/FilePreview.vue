<script lang="ts" setup>
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';

import { renderAsync } from 'docx-preview';
import { ElMessage } from 'element-plus';
import MarkdownIt from 'markdown-it';
import * as XLSX from 'xlsx';

import { formatProcessUrl } from '#/utils/asset-url';

interface UploadDocument {
  file?: string;
  fileName?: string;
  fileOriginalName?: string;
}

const props = defineProps<{
  document: null | UploadDocument;
  modelValue: boolean;
}>();

const emit = defineEmits<{
  'update:modelValue': [value: boolean];
}>();

type PreviewKind =
  | ''
  | 'docx'
  | 'image'
  | 'markdown'
  | 'pdf'
  | 'sheet'
  | 'text'
  | 'unsupported';

const IMAGE_EXTS = new Set(['bmp', 'gif', 'jpeg', 'jpg', 'png', 'svg', 'webp']);
const SHEET_EXTS = new Set(['csv', 'xls', 'xlsx']);
const TEXT_EXTS = new Set(['json', 'log', 'txt']);
/** 表格类文档最多预览的行数，避免大文件卡死页面 */
const MAX_SHEET_ROWS = 200;

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value),
});

const markdown = new MarkdownIt({ breaks: true, html: false, linkify: true });

// 将报告内的相对引用按文件地址解析，旧的内网证据链接走当前站点网关。
markdown.core.ruler.push('local-evidence-links', ({ env, tokens }) => {
  const reportUrl = env?.reportUrl;
  if (!reportUrl) return;
  for (const token of tokens) {
    for (const child of token.children ?? []) {
      const attribute = child.type === 'link_open' ? 'href' : child.type === 'image' ? 'src' : null;
      const value = attribute && child.attrGet(attribute);
      if (!attribute || !value || value.startsWith('#')) continue;

      try {
        const url = new URL(value, reportUrl);
        if (url.protocol !== 'http:' && url.protocol !== 'https:') continue;
        if (url.hostname === '172.25.0.30' && !url.username && !url.password) {
          child.attrSet(attribute, `${window.location.origin}${url.pathname}${url.search}${url.hash}`);
        } else if (!/^(?:[a-z][a-z\d+.-]*:|\/\/)/i.test(value)) {
          child.attrSet(attribute, url.href);
        }
      } catch {
        // Markdown 仍按原值渲染无法解析的地址。
      }
    }
  }
});

const loading = ref(false);
const errorMessage = ref('');
const kind = ref<PreviewKind>('');
const textContent = ref('');
const markdownHtml = ref('');
const headers = ref<string[]>([]);
const rows = ref<string[][]>([]);
const truncated = ref(false);
const blobRef = ref<Blob | null>(null);
const docxContainer = ref<HTMLElement | null>(null);

/** 直接使用文档 file 字段拼出的地址，不走 oss/download 接口 */
const fileUrl = computed(
  () => formatProcessUrl(props.document?.file || '') || '',
);

const fileName = computed(() => {
  const explicit = props.document?.fileName?.trim() || props.document?.fileOriginalName?.trim();
  if (explicit) {
    return explicit;
  }
  const url = fileUrl.value.split('?')[0] || '';
  return url.split('/').pop() || '';
});

/** 预览层右上角的类型标签，与原型一致：图片 / 表格 / 文档 */
const tagText = computed(() => {
  if (kind.value === 'image') {
    return $t('task.previewTagImage');
  }
  if (kind.value === 'sheet') {
    return $t('task.previewTagSheet');
  }
  return $t('task.previewTagDoc');
});

/** 优先取原始文件名后缀，其次从 file 地址推断 */
function resolveExtension() {
  const candidates = [
    props.document?.fileName,
    props.document?.fileOriginalName,
    props.document?.file,
  ];
  for (const raw of candidates) {
    if (!raw) continue;
    const clean = raw.split('?')[0] || '';
    const base = clean.split('#')[0] || '';
    const name = base.slice(base.lastIndexOf('/') + 1);
    if (name.includes('.')) {
      return name.split('.').pop()!.toLowerCase();
    }
  }
  return '';
}

function resetPreview() {
  if (docxContainer.value) {
    docxContainer.value.innerHTML = '';
  }
  loading.value = false;
  errorMessage.value = '';
  kind.value = '';
  textContent.value = '';
  markdownHtml.value = '';
  headers.value = [];
  rows.value = [];
  truncated.value = false;
  blobRef.value = null;
}

async function fetchPreview(url: string, signal?: AbortSignal) {
  const response = await fetch(url, { signal });
  if (response.status === 404) {
    throw new Error($t('task.previewMissing'));
  }
  if (!response.ok) {
    throw new Error($t('task.previewFailed'));
  }
  return response;
}

async function fetchBlob(url: string, signal?: AbortSignal) {
  const blob = await (await fetchPreview(url, signal)).blob();
  signal?.throwIfAborted();
  return blob;
}

function isMarkdown(extension: string) {
  return extension === 'markdown' || extension === 'md';
}

async function fetchMarkdown(url: string, signal?: AbortSignal) {
  const response = await fetchPreview(url, signal);
  const contentType = response.headers.get('content-type')?.split(';')[0]?.trim().toLowerCase();
  if (contentType?.endsWith('/json') || contentType?.endsWith('+json')) {
    const error = await response.json().catch(() => undefined);
    // 旧版文件预览接口可能用 HTTP 200 包装业务异常。
    if (
      error?.code === 500510 &&
      typeof error.msg === 'string' &&
      error.msg.includes('文件不存在或已被清理')
    ) {
      throw new Error($t('task.previewMissing'));
    }
    throw new Error($t('task.previewFailed'));
  }
  if (contentType === 'text/html') {
    throw new Error($t('task.previewFailed'));
  }
  const blob = await response.blob();
  signal?.throwIfAborted();
  return blob;
}

async function loadSheet(blob: Blob, signal: AbortSignal) {
  const buffer = await blob.arrayBuffer();
  signal.throwIfAborted();
  const workbook = XLSX.read(buffer, { type: 'array' });
  const sheetName = workbook.SheetNames[0];
  const sheet = sheetName ? workbook.Sheets[sheetName] : null;
  if (!sheet) {
    kind.value = 'unsupported';
    return;
  }
  const matrix = XLSX.utils.sheet_to_json<any[]>(sheet, {
    blankrows: false,
    defval: '',
    header: 1,
    raw: false,
  });
  headers.value = (matrix[0] || []).map((cell) => String(cell ?? ''));
  const body = matrix.slice(1);
  truncated.value = body.length > MAX_SHEET_ROWS;
  rows.value = body
    .slice(0, MAX_SHEET_ROWS)
    .map((row) => headers.value.map((_, index) => String(row[index] ?? '')));
  kind.value = 'sheet';
}

async function loadPreview(signal: AbortSignal) {
  const url = fileUrl.value;
  if (!url) {
    errorMessage.value = $t('task.previewFailed');
    return;
  }
  const ext = resolveExtension();
  loading.value = true;
  try {
    if (IMAGE_EXTS.has(ext)) {
      kind.value = 'image';
    } else if (ext === 'pdf') {
      kind.value = 'pdf';
    } else if (ext === 'docx') {
      const blob = await fetchBlob(url, signal);
      blobRef.value = blob;
      kind.value = 'docx';
      await nextTick();
      signal.throwIfAborted();
      if (docxContainer.value) {
        await renderAsync(blob, docxContainer.value, undefined, {
          breakPages: true,
          className: 'docx-preview-body',
          inWrapper: true,
        });
      }
    } else if (SHEET_EXTS.has(ext)) {
      const blob = await fetchBlob(url, signal);
      blobRef.value = blob;
      await loadSheet(blob, signal);
    } else if (isMarkdown(ext)) {
      const blob = await fetchMarkdown(url, signal);
      const content = await blob.text();
      signal.throwIfAborted();
      blobRef.value = blob;
      markdownHtml.value = markdown.render(content, { reportUrl: new URL(url, window.location.href).href });
      kind.value = 'markdown';
    } else if (TEXT_EXTS.has(ext)) {
      const response = await fetchPreview(url, signal);
      const content = await response.text();
      signal.throwIfAborted();
      textContent.value = content;
      kind.value = 'text';
    } else {
      kind.value = 'unsupported';
    }
  } catch (error) {
    if (!signal.aborted) {
      errorMessage.value = error instanceof Error ? error.message : $t('task.previewFailed');
    }
  } finally {
    if (!signal.aborted) loading.value = false;
  }
}

function saveBlob(blob: Blob, name: string) {
  const link = document.createElement('a');
  link.href = URL.createObjectURL(blob);
  link.download = name;
  document.body.append(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(link.href);
}

async function downloadFile() {
  const url = fileUrl.value;
  const name = fileName.value;
  if (!url) {
    ElMessage.warning($t('common.downloadFailed'));
    return;
  }
  try {
    const blob = blobRef.value ?? await (isMarkdown(resolveExtension()) ? fetchMarkdown(url) : fetchBlob(url));
    saveBlob(blob, name);
  } catch (error) {
    ElMessage.warning(error instanceof Error ? error.message : $t('common.downloadFailed'));
  }
}

/** Esc 关闭报告预览，保留任务详情页 */
function onKeydown(event: KeyboardEvent) {
  if (event.key !== 'Escape' || !props.modelValue) return;
  event.preventDefault();
  event.stopImmediatePropagation();
  visible.value = false;
}

onMounted(() => window.addEventListener('keydown', onKeydown, true));
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown, true));

watch(
  [visible, fileUrl],
  ([isOpen], _previous, onCleanup) => {
    resetPreview();
    if (!isOpen) return;
    const controller = new AbortController();
    onCleanup(() => controller.abort());
    void loadPreview(controller.signal);
  },
);
</script>

<template>
  <div v-if="visible" class="fp-layer">
    <div class="fp-head">
      <span class="fp-name" :title="fileName">{{ fileName }}</span>
      <span class="fp-tag">{{ tagText }}</span>
      <div class="fp-actions">
        <el-button size="small" @click="downloadFile">
          {{ $t('task.previewDownload') }}
        </el-button>
        <el-button size="small" @click="visible = false">
          {{ $t('common.close') }}
        </el-button>
      </div>
    </div>

    <div
      v-loading="loading"
      class="fp-body"
      :class="{ 'fp-body--pdf': kind === 'pdf' }"
    >
      <div v-if="errorMessage" class="fp-paper fp-state">
        <p>{{ errorMessage }}</p>
        <el-button type="primary" @click="downloadFile">
          {{ $t('task.previewDownload') }}
        </el-button>
      </div>

      <div v-else-if="kind === 'image'" class="fp-paper fp-paper--image">
        <img :src="fileUrl" :alt="fileName" class="fp-image" />
      </div>

      <iframe
        v-else-if="kind === 'pdf'"
        :src="fileUrl"
        :title="fileName"
        class="fp-pdf"
      ></iframe>

      <div
        v-else-if="kind === 'docx'"
        ref="docxContainer"
        class="fp-paper fp-docx"
      ></div>

      <div v-else-if="kind === 'sheet'" class="fp-paper fp-paper--sheet">
        <div v-if="truncated" class="fp-hint">
          {{ $t('task.previewSheetTruncated') }}
        </div>
        <table class="fp-table">
          <thead>
            <tr>
              <th v-for="(header, index) in headers" :key="index">
                {{ header }}
              </th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(row, rowIndex) in rows" :key="rowIndex">
              <td v-for="(cell, cellIndex) in row" :key="cellIndex">
                {{ cell }}
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <!-- eslint-disable vue/no-v-html -- markdown-it 已关闭原始 HTML -->
      <div
        v-else-if="kind === 'markdown'"
        class="fp-paper fp-markdown"
        v-html="markdownHtml"
      ></div>
      <!-- eslint-enable vue/no-v-html -->

      <pre v-else-if="kind === 'text'" class="fp-paper fp-text">{{
        textContent
      }}</pre>

      <div v-else-if="kind === 'unsupported'" class="fp-paper fp-state">
        <p>{{ $t('task.previewUnsupported') }}</p>
        <el-button type="primary" @click="downloadFile">
          {{ $t('task.previewDownload') }}
        </el-button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.fp-layer {
  position: absolute;
  inset: 0;
  z-index: 9;
  display: flex;
  flex-direction: column;
  background: var(--el-bg-color-page);
}

.fp-head {
  display: flex;
  flex: 0 0 auto;
  gap: 10px;
  align-items: center;
  padding: 12px 20px;
  background: var(--el-bg-color);
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.fp-name {
  overflow: hidden;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.fp-tag {
  flex: 0 0 auto;
  padding: 1px 8px;
  font-size: 11px;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border-radius: 10px;
}

.fp-actions {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-left: auto;
}

.fp-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  padding: 20px;
  overflow: auto;
}

.fp-body--pdf {
  align-items: stretch;
  padding: 12px;
}

.fp-paper {
  width: 100%;
  min-width: 320px;
  background: var(--el-bg-color);
  border-radius: 4px;
  box-shadow: 0 2px 14px rgb(15 23 42 / 10%);
}

.fp-paper--image {
  width: auto;
  padding: 12px;
}

.fp-paper--sheet {
  width: 100%;
  padding: 16px;
}

.fp-state {
  width: 560px;
  padding: 48px 32px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
  text-align: center;
}

.fp-image {
  display: block;
  max-width: 100%;
  max-height: 68vh;
  margin: 0 auto;
  border-radius: 4px;
}

.fp-pdf {
  width: 100%;
  height: 100%;
  min-height: 60vh;
  border: none;
}

.fp-docx {
  width: 100%;
  padding: 20px 24px;
  overflow: auto;
}

.fp-docx :deep(.docx-wrapper) {
  padding: 0;
  background: transparent;
}

.fp-docx :deep(.docx-wrapper > section.docx) {
  margin-bottom: 12px;
  box-shadow: none;
}

.fp-hint {
  margin-bottom: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.fp-table {
  width: 100%;
  font-size: 12px;
  border-collapse: collapse;
}

.fp-table th,
.fp-table td {
  padding: 6px 8px;
  text-align: left;
  word-break: break-all;
  border: 1px solid var(--el-border-color);
}

.fp-table th {
  font-weight: 600;
  color: var(--el-text-color-regular);
  background: var(--el-fill-color-light);
}

.fp-markdown {
  padding: 32px 40px;
  font-size: 13px;
  line-height: 1.9;
  color: var(--el-text-color-primary);
  word-break: break-word;
  overflow-wrap: break-word;
}

.fp-markdown :deep(h1),
.fp-markdown :deep(h2),
.fp-markdown :deep(h3),
.fp-markdown :deep(h4),
.fp-markdown :deep(h5),
.fp-markdown :deep(h6) {
  margin: 20px 0 10px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--el-text-color-primary);
}

.fp-markdown :deep(h1) {
  padding-bottom: 6px;
  font-size: 20px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.fp-markdown :deep(h2) {
  padding-bottom: 5px;
  font-size: 16px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.fp-markdown :deep(h3) {
  font-size: 14px;
}

.fp-markdown :deep(h4),
.fp-markdown :deep(h5),
.fp-markdown :deep(h6) {
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.fp-markdown :deep(p) {
  margin-bottom: 10px;
  color: var(--el-text-color-regular);
}

.fp-markdown :deep(a) {
  color: var(--el-color-primary);
  text-decoration: none;
  word-break: break-all;
}

.fp-markdown :deep(a:hover) {
  text-decoration: underline;
}

.fp-markdown :deep(strong) {
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.fp-markdown :deep(del),
.fp-markdown :deep(s) {
  color: var(--el-text-color-secondary);
  text-decoration: line-through;
}

.fp-markdown :deep(ul),
.fp-markdown :deep(ol) {
  padding-left: 22px;
  margin: 0 0 10px;
  color: var(--el-text-color-regular);
}

.fp-markdown :deep(ul) {
  list-style: disc;
}

.fp-markdown :deep(ul ul) {
  list-style: circle;
}

.fp-markdown :deep(ul ul ul) {
  list-style: square;
}

.fp-markdown :deep(ol) {
  list-style: decimal;
}

.fp-markdown :deep(li) {
  margin: 2px 0;
}

.fp-markdown :deep(li > ul),
.fp-markdown :deep(li > ol) {
  margin-bottom: 0;
}

.fp-markdown :deep(li > p) {
  margin-bottom: 4px;
}

.fp-markdown :deep(blockquote) {
  padding: 6px 12px;
  margin: 10px 0;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
  border-left: 3px solid var(--el-border-color);
}

.fp-markdown :deep(blockquote p) {
  margin-bottom: 0;
  color: inherit;
}

.fp-markdown :deep(code) {
  padding: 1px 4px;
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
  background: var(--el-fill-color-light);
  border-radius: 3px;
}

.fp-markdown :deep(pre) {
  padding: 12px;
  margin: 10px 0;
  overflow-x: auto;
  line-height: 1.6;
  background: var(--el-fill-color-light);
  border-radius: 4px;
}

.fp-markdown :deep(pre code) {
  padding: 0;
  background: transparent;
}

.fp-markdown :deep(hr) {
  margin: 16px 0;
  border: none;
  border-top: 1px solid var(--el-border-color-light);
}

.fp-markdown :deep(img) {
  max-width: 100%;
  height: auto;
}

.fp-markdown :deep(table) {
  width: 100%;
  border-collapse: collapse;
  margin: 10px 0;
}

.fp-markdown :deep(th),
.fp-markdown :deep(td) {
  padding: 6px 8px;
  vertical-align: top;
  border: 1px solid var(--el-border-color);
}

.fp-markdown :deep(th) {
  font-weight: 600;
  background: var(--el-fill-color-light);
}

.fp-text {
  padding: 32px 40px;
  margin: 0;
  overflow: auto;
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
