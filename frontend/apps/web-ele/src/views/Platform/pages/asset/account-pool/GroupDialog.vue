<script lang="ts" setup>
import { reactive, ref } from 'vue';

import { ElMessage } from 'element-plus';

import { addAssetAccountGroupApi } from '#/api';

const emit = defineEmits<{ success: [] }>();
const visible = ref(false);
const submitting = ref(false);
const ids = ref<string[]>([]);
const groups = ref<any[]>([]);
const formRef = ref();
const form = reactive({ suiteDesc: '', suiteName: '' });

function open(accountIds: string[], groupOptions: any[]) {
  ids.value = accountIds;
  groups.value = groupOptions;
  Object.assign(form, { suiteDesc: '', suiteName: '' });
  visible.value = true;
}

function onNameChange(name: string) {
  const g = groups.value.find((x) => x.suiteName === name);
  form.suiteDesc = g?.suiteDesc ?? '';
}

async function submit() {
  await formRef.value?.validate();
  const g = groups.value.find((x) => x.suiteName === form.suiteName);
  submitting.value = true;
  try {
    await addAssetAccountGroupApi({
      accountIds: ids.value,
      suiteDesc: form.suiteDesc || g?.suiteDesc || '',
      suiteId: g?.id ?? '',
      suiteName: form.suiteName,
    });
    ElMessage.success('账号分组成功');
    visible.value = false;
    emit('success');
  } finally {
    submitting.value = false;
  }
}
defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    title="账号分组"
    width="560px"
    :close-on-click-modal="false"
    destroy-on-close
  >
    <el-form ref="formRef" :model="form" label-width="110px">
      <el-form-item
        label="分组名称"
        prop="suiteName"
        :rules="[
          {
            message: '请选择或输入分组名称',
            required: true,
            trigger: 'change',
          },
        ]"
      >
        <el-select
          v-model="form.suiteName"
          filterable
          allow-create
          default-first-option
          clearable
          placeholder="请选择账号分组"
          style="width: 100%"
          @change="onNameChange"
        >
          <el-option
            v-for="g in groups"
            :key="g.id"
            :label="g.suiteName"
            :value="g.suiteName"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="分组描述">
        <el-input
          v-model="form.suiteDesc"
          type="textarea"
          :rows="3"
          maxlength="200"
          show-word-limit
          placeholder="请输入分组描述"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">
        确定
      </el-button>
    </template>
  </el-dialog>
</template>
