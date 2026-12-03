<script setup lang="ts">
import { computed, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { socialClient } from '#/api/request';
import AIGCText from '#/components/AIGC/text/index.vue';
import { resolveRequestPath, splitHttpUrl } from '#/utils/dynamic-form-http';

import UploadExtend from './UploadExtend.vue';

const props = withDefaults(
  defineProps<{
    aigc?: boolean;
    allowClear?: boolean;
    autoSize?: boolean | { maxRows?: number; minRows?: number };
    disabled?: boolean;
    fileFormat?: string;
    httpMethods?: string;
    httpMethodsTemp?: string;
    httpUrl?: string;
    httpUrlTemp?: string;
    isNum?: boolean;
    label?: string;
    maxLength?: number;
    modelValue?: string;
    placeholder?: string;
    textareaUpload?: boolean;
  }>(),
  {
    aigc: false,
    allowClear: true,
    autoSize: () => ({ minRows: 2, maxRows: 6 }),
    disabled: false,
    fileFormat: '.txt',
    httpMethods: 'POST',
    httpMethodsTemp: 'GET',
    httpUrl: '',
    httpUrlTemp: '',
    isNum: false,
    label: '',
    modelValue: '',
    textareaUpload: false,
  },
);

const emit = defineEmits<{
  'update:modelValue': [value: string];
  validateField: [];
}>();

function t(key: string, fallback: string) {
  const v = $t(key as never) as string;
  return v && v !== key ? v : fallback;
}

const internalValue = ref('');
const aigcTextRef = ref<InstanceType<typeof AIGCText>>();

const showToolbar = computed(
  () => !props.disabled && (props.textareaUpload || props.aigc),
);

const textNum = computed(() => {
  if (!internalValue.value) return 0;
  return internalValue.value
    .split('\n')
    .filter((line) => line.trim().length > 0).length;
});

function cleanTextData(text: string) {
  if (!text) return '';
  return text.replace(/\r\n/g, '');
}

watch(
  () => props.modelValue,
  (val) => {
    const next = val == null ? '' : String(val);
    internalValue.value = next.includes('\r\n') ? cleanTextData(next) : next;
  },
  { immediate: true },
);

watch(internalValue, (val) => {
  emit('update:modelValue', val);
});

async function downloadTemplate() {
  if (!props.httpUrlTemp) return;
  try {
    const { params, path } = splitHttpUrl(props.httpUrlTemp);
    const requestPath = resolveRequestPath(path);
    const response: any = await socialClient.request(requestPath, {
      method: (props.httpMethodsTemp || 'GET').toUpperCase(),
      params,
      responseType: 'blob',
    });
    const blob = response?.data ?? response;
    const contentDisposition = response?.headers?.['content-disposition'] || '';
    const deContentDisposition = decodeURI(contentDisposition);
    let fileName = 'template.csv';
    if (deContentDisposition.includes('filename=')) {
      fileName = deContentDisposition.split(';')[1]?.split('=')[1] || fileName;
    }
    if (!/\.csv$/i.test(fileName)) {
      fileName = `${fileName.replace(/\.[^.]+$/, '') || 'template'}.csv`;
    }
    const a = document.createElement('a');
    a.href = URL.createObjectURL(new Blob([blob]));
    a.download = fileName;
    document.body.append(a);
    a.click();
    a.remove();
  } catch (error) {
    console.error(error);
  }
}

function onImportUpdate(val: string) {
  internalValue.value = val;
}

function openAIGC() {
  aigcTextRef.value?.open();
}

function submitAfter(text: string) {
  const cur = internalValue.value || '';
  internalValue.value = cur.length ? `${cur}\n${text}` : text;
}

function onBlur() {
  emit('validateField');
}
</script>

<template>
  <div
    class="textarea-wrap"
    :class="{ extend: showToolbar }"
  >
    <div v-if="showToolbar" class="flex-box">
      <div class="left flex">
        <template v-if="textareaUpload">
          <a href="javascript:;" @click.prevent="downloadTemplate">
            {{ t('common.downloadTemplate', '下载模板') }}
          </a>
          <UploadExtend
            :label="label"
            :file-format="fileFormat"
            :http-url="httpUrl"
            :http-methods="httpMethods"
            @update="onImportUpdate"
          />
        </template>
      </div>
      <div v-if="aigc" class="right flex">
        <i class="icon iconfont icon-aigc" @click="openAIGC"></i>
      </div>
    </div>

    <el-input
      v-model="internalValue"
      type="textarea"
      :autosize="autoSize"
      :clearable="allowClear !== false"
      :disabled="disabled"
      :maxlength="maxLength || 100"
      :placeholder="placeholder"
      show-word-limit
      style="width: 100%"
      @blur="onBlur"
    />

    <div v-if="isNum" class="num">
      <span class="label">{{ label }}{{ t('common.quantity', '数量') }}：</span>
      <span class="value">{{ textNum }}</span>
    </div>

    <AIGCText
      ref="aigcTextRef"
      @submit-after="submitAfter"
    />
  </div>
</template>

<style scoped lang="less">
.textarea-wrap {
  width: 100%;
  position: relative;

  &.extend {
    margin-top: 22px;
  }

  .flex-box {
    display: flex;
    justify-content: space-between;
    align-items: center;
    width: 100%;
    position: absolute;
    top: -24px;
    left: 0;
    line-height: normal;

    .left {
      display: flex;
      align-items: center;
      gap: 15px;

      :deep(a) {
        color: var(--el-color-primary);
        font-size: 14px;
        text-decoration: none;
        cursor: pointer;
        transition: color 0.2s;

        &:hover {
          color: var(--el-color-primary-light-3);
        }
      }
    }

    .right {
      color: var(--el-color-primary);
      cursor: pointer;

      &:hover {
        color: var(--el-color-primary-light-3);
      }
    }
  }

  .num {
    line-height: normal;
    margin-top: 8px;
    margin-bottom: 4px;
    font-size: 13px;
    color: var(--el-text-color-regular);

    .label {
      color: var(--el-text-color-secondary);
    }
  }
}
</style>
