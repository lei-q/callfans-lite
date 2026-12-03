<script lang="ts" setup>
import { ref, watch } from 'vue';

import { ElMessage } from 'element-plus';

import { addAssetProxyGroupApi } from '#/api/core/platform-asset';

const props = defineProps<{
  groups: any[];
  modelValue: boolean;
  proxyIds: string[];
}>();
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void;
  (e: 'success'): void;
}>();

const form = ref({ suiteDesc: '', suiteName: '' });
const loading = ref(false);

watch(
  () => props.modelValue,
  (v) => {
    if (v) form.value = { suiteDesc: '', suiteName: '' };
  },
);

function onPick(name: string) {
  const g = props.groups.find((x) => x.suiteName === name);
  if (g) form.value.suiteDesc = g.suiteDesc ?? '';
}
function fetchSuggest(q: string, cb: (r: any[]) => void) {
  cb(
    props.groups
      .filter((g) => !q || String(g.suiteName).includes(q))
      .map((g) => ({ value: g.suiteName })),
  );
}
async function submit() {
  const name = form.value.suiteName.trim();
  if (!name) return ElMessage.warning('请输入分组名称');
  if (props.proxyIds.length === 0)
    return ElMessage.warning('请先选择要分组的代理');
  const g = props.groups.find((x) => x.suiteName === name);
  loading.value = true;
  try {
    await addAssetProxyGroupApi({
      proxyIds: props.proxyIds,
      suiteDesc: form.value.suiteDesc || g?.suiteDesc || '',
      suiteId: g?.id ?? '',
      suiteName: name,
    });
    ElMessage.success('代理分组成功');
    emit('update:modelValue', false);
    emit('success');
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="代理分组"
    width="560px"
    :close-on-click-modal="false"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <el-form :model="form" label-width="100px">
      <el-form-item label="分组名称" required>
        <el-autocomplete
          v-model="form.suiteName"
          :fetch-suggestions="fetchSuggest"
          :maxlength="50"
          clearable
          placeholder="请选择或输入分组名称"
          style="width: 100%"
          trigger-on-focus
          @select="(i: any) => onPick(i.value)"
          @change="onPick"
        />
      </el-form-item>
      <el-form-item label="分组描述">
        <el-input
          v-model="form.suiteDesc"
          :maxlength="200"
          :rows="3"
          placeholder="请输入分组描述"
          show-word-limit
          type="textarea"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button :loading="loading" type="primary" @click="submit">
        确定
      </el-button>
    </template>
  </el-dialog>
</template>
