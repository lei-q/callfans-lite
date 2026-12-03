<script lang="ts" setup>
/** 设备文件管理（抽屉）：浏览 / 下载 / 上传 / 新建文件夹 / 重命名 / 删除。写操作只允许 /sdcard、/storage/emulated/0、/data/local/tmp。 */
import { computed, ref, watch } from 'vue';

import { ElMessage, ElMessageBox } from 'element-plus';

import { deviceBase, downloadBlob, toolsGet, toolsPost, toolsUpload } from './tools-api';

interface Entry {
  dir: boolean;
  link: boolean;
  name: string;
  size: number;
  time: string;
}

const props = defineProps<{ deviceId: number | string; modelValue: boolean; title?: string }>();
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>();

const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) });
const path = ref('/sdcard');
const entries = ref<Entry[]>([]);
const loading = ref(false);
const error = ref('');
const uploading = ref(false);
const fileInput = ref<HTMLInputElement | null>(null);

const crumbs = computed(() => {
  const parts = path.value.split('/').filter(Boolean);
  return [{ name: '/', path: '/' }, ...parts.map((p, i) => ({ name: p, path: `/${parts.slice(0, i + 1).join('/')}` }))];
});

const join = (name: string) => (path.value === '/' ? `/${name}` : `${path.value}/${name}`);

function size(n: number) {
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  if (n < 1024 ** 3) return `${(n / 1024 / 1024).toFixed(1)} MB`;
  return `${(n / 1024 ** 3).toFixed(2)} GB`;
}

async function load(p = path.value) {
  loading.value = true;
  error.value = '';
  try {
    const r = await toolsGet<Entry[]>(props.deviceId, '/files', { path: p });
    if (r.code === 200) {
      entries.value = r.data ?? [];
      path.value = p;
    } else {
      error.value = r.msg;
    }
  } catch (error_: any) {
    error.value = error_?.message || '读取失败';
  } finally {
    loading.value = false;
  }
}

watch(visible, (v) => { if (v) void load(path.value); });

function open(e: Entry) {
  if (e.dir) void load(join(e.name));
}

function up() {
  const i = path.value.lastIndexOf('/');
  void load(i <= 0 ? '/' : path.value.slice(0, i));
}

async function download(e: Entry) {
  try {
    ElMessage.info(`开始下载 ${e.name}…`);
    await downloadBlob(`${deviceBase(props.deviceId)}/files/download?path=${encodeURIComponent(join(e.name))}`, e.name);
  } catch (error_: any) {
    ElMessage.error(error_?.message || '下载失败');
  }
}

async function run(label: string, p: Promise<{ code: number; msg: string }>) {
  const r = await p;
  if (r.code === 200) {
    ElMessage.success(r.msg || `${label}成功`);
    await load();
  } else {
    ElMessage.error(r.msg || `${label}失败`);
  }
}

async function mkdir() {
  const { value } = await ElMessageBox.prompt('文件夹名称', '新建文件夹', { inputPattern: /^[^/\0\n]{1,200}$/, inputErrorMessage: '名称不能为空，也不能含 /' }).catch(() => ({ value: '' }));
  if (value) await run('新建', toolsPost(props.deviceId, '/files/mkdir', { path: join(value) }));
}

async function rename(e: Entry) {
  const { value } = await ElMessageBox.prompt('新名称', '重命名', { inputPattern: /^[^/\0\n]{1,200}$/, inputValue: e.name, inputErrorMessage: '名称不能为空，也不能含 /' }).catch(() => ({ value: '' }));
  if (value && value !== e.name) await run('重命名', toolsPost(props.deviceId, '/files/rename', { name: value, path: join(e.name) }));
}

async function remove(e: Entry) {
  const ok = await ElMessageBox.confirm(`确定删除「${e.name}」${e.dir ? '及其中所有内容' : ''}吗？此操作不能撤销。`, '删除', { confirmButtonText: '删除', type: 'warning' }).then(() => true).catch(() => false);
  if (ok) await run('删除', toolsPost(props.deviceId, '/files/delete', { path: join(e.name) }));
}

async function onPick(ev: Event) {
  const input = ev.target as HTMLInputElement;
  const files = [...(input.files ?? [])];
  input.value = '';
  if (files.length === 0) return;
  uploading.value = true;
  try {
    for (const f of files) {
      const form = new FormData();
      form.append('dir', path.value);
      form.append('file', f);
      const r = await toolsUpload(props.deviceId, '/files/upload', form);
      if (r.code === 200) ElMessage.success(r.msg);
      else {
        ElMessage.error(`${f.name}：${r.msg}`);
        break;
      }
    }
  } finally {
    uploading.value = false;
    await load();
  }
}
</script>

<template>
  <el-drawer v-model="visible" append-to-body destroy-on-close direction="rtl" size="min(720px, 92vw)" :title="title || '文件管理'">
    <div class="df">
      <div class="df__bar">
        <nav class="df__crumbs" aria-label="当前位置">
          <button v-for="c in crumbs" :key="c.path" type="button" @click="load(c.path)">{{ c.name }}</button>
        </nav>
        <div class="df__acts">
          <el-button size="small" :disabled="path === '/'" @click="up">上一级</el-button>
          <el-button size="small" @click="load()">刷新</el-button>
          <el-button size="small" @click="mkdir">新建文件夹</el-button>
          <el-button :loading="uploading" size="small" type="primary" @click="fileInput?.click()">上传文件</el-button>
          <input ref="fileInput" hidden multiple type="file" @change="onPick" />
        </div>
      </div>
      <p v-if="error" class="df__err">{{ error }}</p>
      <el-table v-loading="loading" class="df__table" :data="entries" empty-text="这个文件夹是空的" height="calc(100vh - 170px)" size="small" @row-dblclick="open">
        <el-table-column label="名称" min-width="240">
          <template #default="{ row }">
            <span class="df__name" :class="{ 'is-dir': row.dir }" @click="open(row)">
              {{ row.dir ? '📁' : '📄' }} {{ row.name }}<em v-if="row.link"> ↪</em>
            </span>
          </template>
        </el-table-column>
        <el-table-column label="大小" width="90"><template #default="{ row }">{{ row.dir ? '' : size(row.size) }}</template></el-table-column>
        <el-table-column label="修改时间" prop="time" width="130" />
        <el-table-column label="操作" width="170">
          <template #default="{ row }">
            <el-button v-if="!row.dir" link size="small" type="primary" @click="download(row)">下载</el-button>
            <el-button link size="small" @click="rename(row)">重命名</el-button>
            <el-button link size="small" type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>
  </el-drawer>
</template>

<style scoped>
.df__bar { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; justify-content: space-between; margin-bottom: 8px; }
.df__crumbs { display: flex; flex-wrap: wrap; gap: 2px; align-items: center; font-size: 13px; }
.df__crumbs button { padding: 2px 6px; border: 0; border-radius: 4px; background: transparent; color: var(--el-color-primary); cursor: pointer; }
.df__crumbs button:not(:last-child)::after { margin-left: 6px; color: var(--el-text-color-placeholder); content: '/'; }
.df__crumbs button:hover { background: var(--el-fill-color); }
.df__acts { display: flex; gap: 6px; }
.df__err { margin: 6px 0; color: var(--el-color-danger); font-size: 13px; }
.df__name { cursor: default; }
.df__name.is-dir { color: var(--el-color-primary); cursor: pointer; }
.df__name em { color: var(--el-text-color-secondary); font-style: normal; }
</style>
