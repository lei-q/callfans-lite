<script lang="ts" setup>
/** 设备文件上传（抽屉）：把文件拖入或选择，自动上传到设备 /sdcard/Movies 并触发媒体扫描，手机相册可直接看到。 */
import type { ToolsResult } from './tools-api';

import { computed, ref, watch } from 'vue';

import { ElMessage } from 'element-plus';

import { toolsUpload } from './tools-api';

interface UploadItem {
  id: string;
  message: string;
  name: string;
  size: number;
  state: 'done' | 'error' | 'uploading';
}

const props = defineProps<{
  deviceId: number | string;
  modelValue: boolean;
  title?: string;
}>();
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>();

const visible = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v),
});
const fileInput = ref<HTMLInputElement | null>(null);
const items = ref<UploadItem[]>([]);
const dragging = ref(false);
const uploading = ref(false);
let dragDepth = 0;

const doneCount = computed(
  () => items.value.filter((it) => it.state === 'done').length,
);

function size(n: number) {
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  if (n < 1024 ** 3) return `${(n / 1024 / 1024).toFixed(1)} MB`;
  return `${(n / 1024 ** 3).toFixed(2)} GB`;
}

function stateLabel(it: UploadItem) {
  if (it.state === 'done') return '已上传';
  if (it.state === 'error') return '上传失败';
  return '上传中…';
}

function pick() {
  if (!uploading.value) fileInput.value?.click();
}

function onInput(ev: Event) {
  const input = ev.target as HTMLInputElement;
  const files = [...(input.files ?? [])];
  input.value = '';
  if (files.length > 0) void uploadFiles(files);
}

function onDragEnter(ev: DragEvent) {
  ev.preventDefault();
  dragDepth += 1;
  dragging.value = true;
}

function onDragLeave(ev: DragEvent) {
  ev.preventDefault();
  dragDepth = Math.max(0, dragDepth - 1);
  if (dragDepth === 0) dragging.value = false;
}

function onDrop(ev: DragEvent) {
  ev.preventDefault();
  dragDepth = 0;
  dragging.value = false;
  if (uploading.value) {
    ElMessage.warning('文件正在上传，请稍候');
    return;
  }
  const files = [...(ev.dataTransfer?.files ?? [])];
  if (files.length > 0) void uploadFiles(files);
}

async function uploadFiles(files: File[]) {
  if (files.length === 0 || uploading.value) return;
  uploading.value = true;
  try {
    for (const file of files) {
      items.value.push({
        id: `${Date.now()}-${Math.random().toString(36).slice(2)}`,
        message: '',
        name: file.name,
        size: file.size,
        state: 'uploading',
      });
      const item = items.value[items.value.length - 1]!;
      const form = new FormData();
      form.append('file', file);
      try {
        const r: ToolsResult = await toolsUpload(
          props.deviceId,
          '/files/upload',
          form,
        );
        if (r.code === 200) {
          item.state = 'done';
          item.message = r.msg || '已上传到手机相册';
        } else {
          item.state = 'error';
          item.message = r.msg || '上传失败';
          ElMessage.error(`${file.name}：${item.message}`);
        }
      } catch (error: any) {
        item.state = 'error';
        item.message = error?.message || '上传失败';
        ElMessage.error(`${file.name}：${item.message}`);
      }
    }
  } finally {
    uploading.value = false;
  }
}

watch(visible, (v) => {
  if (v) {
    items.value = [];
    dragging.value = false;
    dragDepth = 0;
  }
});
</script>

<template>
  <el-drawer
    v-model="visible"
    append-to-body
    destroy-on-close
    direction="rtl"
    size="min(560px, 92vw)"
    :title="title || '文件上传'"
  >
    <div class="du">
      <div
        class="du__drop"
        :class="{ 'is-busy': uploading, 'is-dragging': dragging }"
        role="button"
        tabindex="0"
        @click="pick"
        @keydown.enter.prevent="pick"
        @keydown.space.prevent="pick"
        @dragenter.prevent="onDragEnter"
        @dragover.prevent
        @dragleave.prevent="onDragLeave"
        @drop.prevent="onDrop"
      >
        <div class="du__icon" aria-hidden="true">⇧</div>
        <strong v-if="uploading">
          正在上传（{{ doneCount }}/{{ items.length }}）…
        </strong>
        <strong v-else>把文件拖到这里，或点击选择文件</strong>
        <p>
          文件会自动保存到手机 <code>/sdcard/Movies</code>，并刷新媒体库，可在手机相册中直接查看。
        </p>
        <span class="du__hint">支持一次拖入或选择多个文件</span>
        <input
          ref="fileInput"
          hidden
          multiple
          type="file"
          @change="onInput"
          @click.stop
        />
      </div>

      <ul v-if="items.length" class="du__list">
        <li
          v-for="it in items"
          :key="it.id"
          class="du__item"
          :class="`is-${it.state}`"
        >
          <div class="du__row">
            <span class="du__name" :title="it.name">{{ it.name }}</span>
            <span class="du__size">{{ size(it.size) }}</span>
            <span class="du__state">{{ stateLabel(it) }}</span>
          </div>
          <p v-if="it.message" class="du__msg">{{ it.message }}</p>
        </li>
      </ul>
    </div>
  </el-drawer>
</template>

<style scoped>
.du__drop {
  display: flex;
  flex-direction: column;
  gap: 6px;
  align-items: center;
  justify-content: center;
  min-height: 220px;
  padding: 24px;
  text-align: center;
  cursor: pointer;
  border: 2px dashed var(--el-border-color);
  border-radius: 12px;
  background: var(--el-fill-color-lighter);
  transition:
    border-color 0.2s,
    background 0.2s;
}
.du__drop:hover,
.du__drop:focus-visible,
.du__drop.is-dragging {
  border-color: var(--el-color-primary);
  outline: none;
  background: var(--el-color-primary-light-9);
}
.du__drop.is-busy {
  cursor: progress;
  opacity: 0.8;
}
.du__icon {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  margin-bottom: 4px;
  font-size: 24px;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-8);
  border-radius: 50%;
}
.du__drop strong {
  font-size: 15px;
}
.du__drop p {
  max-width: 420px;
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.du__drop code {
  padding: 1px 4px;
  font-size: 12px;
  background: var(--el-fill-color);
  border-radius: 4px;
}
.du__hint {
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}
.du__list {
  margin: 16px 0 0;
  padding: 0;
  list-style: none;
}
.du__item {
  padding: 10px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}
.du__item + .du__item {
  margin-top: 8px;
}
.du__row {
  display: flex;
  gap: 10px;
  align-items: center;
  font-size: 13px;
}
.du__name {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.du__size {
  flex: none;
  margin-left: auto;
  color: var(--el-text-color-secondary);
}
.du__state {
  flex: none;
  color: var(--el-text-color-secondary);
}
.du__item.is-done .du__state {
  color: var(--el-color-success);
}
.du__item.is-error .du__state {
  color: var(--el-color-danger);
}
.du__msg {
  margin: 6px 0 0;
  font-size: 12px;
  word-break: break-all;
  color: var(--el-text-color-secondary);
}
.du__item.is-error .du__msg {
  color: var(--el-color-danger);
}
</style>
