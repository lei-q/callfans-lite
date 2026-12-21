<script lang="ts" setup>
/** 应用表单：基础信息 + 应用功能（脚本）列表。submit 事件带出和后端一致的提交数据。 */
import type { ProgramDetail } from './ProgramSelector.vue';

import { reactive, ref, watch } from 'vue';

import { fetchEnumOptions, type EnumOption } from '../asset/enum-options';
import LogoUpload from './LogoUpload.vue';
import ProgramSelector from './ProgramSelector.vue';

const props = defineProps<{
  modelValue: null | Record<string, any>;
  visible: boolean;
}>();
const emit = defineEmits<{ submit: [payload: Record<string, any>] }>();

const formRef = ref<any>();
const form = reactive<Record<string, any>>({
  activityName: '',
  appArea: '',
  applicationName: '',
  applicationStatus: undefined,
  id: undefined,
  logoPath: '',
  orderNum: undefined,
  packageName: '',
});
const programs = ref<ProgramDetail[]>([]);
const APP_AREA_FALLBACK: EnumOption[] = [
  { label: '国内', value: 'CN' },
  { label: '国外', value: 'OVERSEAS' },
];
const appAreaOptions = ref<EnumOption[]>(APP_AREA_FALLBACK);

async function loadAppAreaOptions() {
  appAreaOptions.value = await fetchEnumOptions('APP_AREA', APP_AREA_FALLBACK);
}
const rules = {
  applicationName: [
    { message: '请输入应用名称', required: true, trigger: 'blur' },
  ],
};

function reset() {
  Object.assign(form, {
    activityName: '',
    appArea: '',
    applicationName: '',
    applicationStatus: undefined,
    id: undefined,
    logoPath: '',
    orderNum: undefined,
    packageName: '',
  });
  programs.value = [];
  formRef.value?.clearValidate?.();
}

watch(
  () => [props.visible, props.modelValue] as const,
  ([visible, value]) => {
    if (!visible) return;
    void loadAppAreaOptions();
    if (!value) {
      reset();
      return;
    }
    Object.assign(form, {
      activityName: value.activityName ?? '',
      appArea: value.appArea ?? '',
      applicationName: value.applicationName ?? '',
      applicationStatus: value.applicationStatus,
      id: value.id,
      logoPath: value.logoPath ?? '',
      orderNum: value.orderNum,
      packageName: value.packageName ?? '',
    });
    programs.value = (
      Array.isArray(value.programType) ? value.programType : []
    ).map((p: any) => ({
      ...p,
      id: p.id === undefined || p.id === null ? p.id : String(p.id),
      scriptId:
        p.scriptId === undefined || p.scriptId === null
          ? p.scriptId
          : String(p.scriptId),
    }));
  },
  { immediate: true },
);

async function submitFn() {
  if (
    !(await formRef.value
      ?.validate()
      .then(() => true)
      .catch(() => false))
  )
    return;
  if (programs.value.length === 0) {
    formRef.value?.validateField?.('programType');
    return;
  }
  const programIds = programs.value.map((p) => String(p.id)).filter(Boolean);
  const programType = programs.value.map((p) => ({
    bizTypes: p.bizTypes ?? [],
    extendedColumn: p.extendedColumn ?? null,
    form: p.form ?? null,
    formTemplate: p.formTemplate ?? null,
    id: p.id,
    logoPath: p.logoPath,
    priority:
      p.priority === undefined || p.priority === null || p.priority === ''
        ? 4
        : Number(p.priority),
    programName: p.programName,
    scriptId: p.scriptId ?? null,
    systemConfig: p.systemConfig ?? 0,
  }));
  emit('submit', {
    activityName: form.activityName,
    appArea: form.appArea,
    applicationName: form.applicationName,
    applicationStatus:
      form.applicationStatus === undefined ||
      form.applicationStatus === null ||
      form.applicationStatus === ''
        ? 1
        : form.applicationStatus,
    id: form.id,
    logoPath: form.logoPath,
    orderNum: form.orderNum,
    packageName: form.packageName,
    programIds,
    programType,
  });
}

defineExpose({ reset, submitFn });
</script>

<template>
  <el-form ref="formRef" label-width="140px" :model="form" :rules="rules">
    <el-form-item label="应用名称" prop="applicationName">
      <el-input v-model="form.applicationName" maxlength="20" show-word-limit />
    </el-form-item>
    <el-form-item prop="logoPath">
      <template #label>
        <span>应用图标</span>
        <el-tooltip content="建议尺寸：16px * 16px" placement="top">
          <span class="tip">?</span>
        </el-tooltip>
      </template>
      <LogoUpload v-model="form.logoPath" />
    </el-form-item>
    <el-form-item label="应用包名" prop="packageName">
      <el-input v-model="form.packageName" maxlength="1000" />
    </el-form-item>
    <el-form-item label="应用启动页" prop="activityName">
      <el-input v-model="form.activityName" maxlength="1000" />
    </el-form-item>
    <el-form-item
      label="脚本列表"
      prop="programType"
      :rules="[
        {
          validator: (_r: any, _v: any, cb: any) =>
            programs.length > 0
              ? cb()
              : cb(new Error('请添加至少一个应用功能')),
          trigger: 'change',
        },
      ]"
    >
      <ProgramSelector
        v-model="programs"
        @change="formRef?.validateField?.('programType')"
      />
    </el-form-item>
    <el-form-item label="排序" prop="orderNum">
      <el-input-number
        v-model="form.orderNum"
        controls
        :max="999999"
        :min="0"
        :precision="0"
        :step="1"
        style="width: 100%"
      />
    </el-form-item>
    <el-form-item label="应用区域" prop="appArea">
      <el-select
        v-model="form.appArea"
        clearable
        placeholder="请选择应用区域"
        style="width: 100%"
      >
        <el-option
          v-for="o in appAreaOptions"
          :key="o.value"
          :label="o.label"
          :value="o.value"
        />
      </el-select>
    </el-form-item>
  </el-form>
</template>

<style scoped>
.tip {
  display: inline-block;
  width: 14px;
  height: 14px;
  margin-left: 4px;
  font-size: 11px;
  line-height: 14px;
  color: var(--el-text-color-secondary);
  text-align: center;
  cursor: help;
  border: 1px solid var(--el-border-color);
  border-radius: 50%;
}
</style>
