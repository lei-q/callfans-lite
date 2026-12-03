<script lang="ts" setup>
/** 设备分组：选择已有分组或输入新分组名，把所选设备放入分组。 */
import { computed, reactive, ref } from 'vue';

import { ElMessage } from 'element-plus';

import { addAssetDeviceGroupApi } from '#/api/core/platform-asset';

const props = defineProps<{ groups: any[]; mobiles: any[] }>();
const emit = defineEmits<{ done: [] }>();
const visible = defineModel<boolean>({ default: false });
const form = reactive({ suiteDesc: '', suiteName: '' });
const saving = ref(false);
const found = computed(() =>
  props.groups.find((g) => g.suiteName === form.suiteName),
);

function onSelect(name: string) {
  form.suiteName = name;
  form.suiteDesc =
    props.groups.find((g) => g.suiteName === name)?.suiteDesc ?? '';
}
function fetchSuggestions(q: string, cb: (r: any[]) => void) {
  cb(
    props.groups
      .filter((g) => !q || String(g.suiteName).includes(q))
      .map((g) => ({ value: g.suiteName })),
  );
}
async function submit() {
  const name = form.suiteName.trim();
  if (!name) return ElMessage.warning('请选择或输入设备分组');
  if (props.mobiles.length === 0) return ElMessage.warning('请先勾选设备');
  saving.value = true;
  try {
    await addAssetDeviceGroupApi({
      mobiles: props.mobiles,
      suiteDesc: form.suiteDesc || found.value?.suiteDesc || '',
      suiteId: found.value?.id ?? '',
      suiteName: name,
    });
    ElMessage.success('设备分组设置成功');
    visible.value = false;
    emit('done');
  } finally {
    saving.value = false;
  }
}
function reset() {
  form.suiteName = '';
  form.suiteDesc = '';
}
</script>

<template>
  <el-dialog
    v-model="visible"
    title="设备分组"
    width="520px"
    :close-on-click-modal="false"
    @open="reset"
  >
    <el-form label-width="90px">
      <el-form-item label="分组名称" required>
        <el-autocomplete
          v-model="form.suiteName"
          :fetch-suggestions="fetchSuggestions"
          clearable
          maxlength="50"
          placeholder="请选择或输入设备分组"
          style="width: 100%"
          trigger-on-focus
          @select="(i: any) => onSelect(i.value)"
        />
      </el-form-item>
      <el-form-item label="分组描述">
        <el-input
          v-model="form.suiteDesc"
          maxlength="200"
          placeholder="请输入分组描述"
          :rows="3"
          show-word-limit
          type="textarea"
        />
      </el-form-item>
      <div style="color: #909399; font-size: 12px; margin-left: 90px">
        已选 {{ mobiles.length }} 台设备
      </div>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button :loading="saving" type="primary" @click="submit">
        确定
      </el-button>
    </template>
  </el-dialog>
</template>
