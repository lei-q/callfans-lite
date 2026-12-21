<script setup lang="ts">
import type { ComplianceItem } from '#/compliance/items';

import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';

import { socialClient } from '#/api/request';
import AIGCText from '#/components/AIGC/text/index.vue';
import ComplianceChecker from '#/compliance/components/ComplianceChecker.vue';
import { displayLevel } from '#/compliance/items';
import AppIcon from '#/components/AppIcon/index.vue';
import { resolveRequestPath, splitHttpUrl } from '#/utils/dynamic-form-http';

import UploadExtend from './UploadExtend.vue';

const props = withDefaults(
  defineProps<{
    aigc?: boolean;
    allowClear?: boolean;
    autoSize?: boolean | { maxRows?: number; minRows?: number };
    /** 是否显示合规检测入口，默认关闭 */
    compliance?: boolean;
    /** 合规结果面板排序序号，按字段顺序传入 */
    complianceOrder?: number;
    disabled?: boolean;
    /** 入口标识，随合规反馈回传 */
    entry?: string;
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
    /** 投放平台名，用于合规检测的规则域路由 */
    platform?: string;
    /** 固定行数，autoSize 为 false 时生效，用于保持原有输入框高度 */
    rows?: number;
    textareaUpload?: boolean;
    /** 是否显示字数统计，默认显示 */
    wordLimit?: boolean;
  }>(),
  {
    aigc: false,
    allowClear: true,
    autoSize: () => ({ minRows: 2, maxRows: 6 }),
    compliance: false,
    complianceOrder: undefined,
    disabled: false,
    entry: '',
    fileFormat: '.txt',
    httpMethods: 'POST',
    httpMethodsTemp: 'GET',
    httpUrl: '',
    httpUrlTemp: '',
    isNum: false,
    label: '',
    modelValue: '',
    platform: '',
    rows: 2,
    textareaUpload: false,
    wordLimit: true,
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

/** 合规检测：输入框就地高亮镜像层 + 右侧面板 */
const checkerRef = ref<InstanceType<typeof ComplianceChecker>>();
const inputRef = ref<any>();
const fieldRef = ref<HTMLElement>();
const mirrorRef = ref<HTMLElement>();
const complianceItems = ref<ComplianceItem[]>([]);
const mirrorStyle = ref<Record<string, string>>({});
let textareaEl: HTMLTextAreaElement | null = null;
let resizeObserver: ResizeObserver | undefined;

/** 只高亮有效且未过期的区间 */
const highlightItems = computed(() =>
  complianceItems.value
    .filter(
      (item) =>
        !item.expired &&
        item.start >= 0 &&
        item.start < item.end &&
        item.end <= internalValue.value.length,
    )
    .sort((a, b) => a.start - b.start),
);

interface MirrorSegment {
  key: string;
  level?: ComplianceItem['level'];
  text: string;
}

/** 按区间切分文本，供镜像层渲染背景高亮，保证不改变原文与光标 */
const segments = computed<MirrorSegment[]>(() => {
  const source = internalValue.value;
  if (!source || !highlightItems.value.length) return [];
  const result: MirrorSegment[] = [];
  let cursor = 0;
  for (const item of highlightItems.value) {
    if (item.start < cursor) continue;
    if (item.start > cursor) {
      result.push({
        key: `t${cursor}`,
        text: source.slice(cursor, item.start),
      });
    }
    result.push({
      key: `h${item.start}-${item.end}`,
      level: displayLevel(item.level),
      text: source.slice(item.start, item.end),
    });
    cursor = item.end;
  }
  if (cursor < source.length) {
    result.push({ key: `t${cursor}`, text: source.slice(cursor) });
  }
  return result;
});

function resolveTextarea(): HTMLTextAreaElement | null {
  const instance = inputRef.value as any;
  if (!instance) return null;
  if (instance.textarea instanceof HTMLTextAreaElement)
    return instance.textarea;
  const root = instance.$el as HTMLElement | undefined;
  return root?.querySelector('textarea') ?? null;
}

function syncMirror() {
  const textarea = textareaEl;
  const field = fieldRef.value;
  const mirror = mirrorRef.value;
  if (!textarea || !field || !mirror) return;
  const textareaRect = textarea.getBoundingClientRect();
  const fieldRect = field.getBoundingClientRect();
  const style = window.getComputedStyle(textarea);
  const copied = [
    'borderRadius',
    'borderTopWidth',
    'borderRightWidth',
    'borderBottomWidth',
    'borderLeftWidth',
    'direction',
    'fontFamily',
    'fontFeatureSettings',
    'fontKerning',
    'fontSize',
    'fontStretch',
    'fontStyle',
    'fontVariant',
    'fontWeight',
    'hyphens',
    'letterSpacing',
    'lineHeight',
    'overflowWrap',
    'paddingBottom',
    'paddingLeft',
    'paddingRight',
    'paddingTop',
    'tabSize',
    'textAlign',
    'textIndent',
    'textTransform',
    'whiteSpace',
    'wordBreak',
    'wordSpacing',
  ] as const;
  const borderLeft = Number.parseFloat(style.borderLeftWidth) || 0;
  const borderRight = Number.parseFloat(style.borderRightWidth) || 0;
  const borderTop = Number.parseFloat(style.borderTopWidth) || 0;
  const borderBottom = Number.parseFloat(style.borderBottomWidth) || 0;
  // offsetWidth/clientWidth 是整数，文本域实际宽度可能带亚像素；滚动条宽度需要单独扣除
  const gutterWidth =
    textarea.offsetWidth - textarea.clientWidth - borderLeft - borderRight;
  const gutterHeight =
    textarea.offsetHeight - textarea.clientHeight - borderTop - borderBottom;
  const next: Record<string, string> = {
    overflow: 'hidden',
    pointerEvents: 'none',
    color: 'transparent',
    background: 'transparent',
    borderStyle: 'solid',
    borderColor: 'transparent',
    position: 'absolute',
    boxSizing: 'border-box',
    // 用小数尺寸对齐文本域内容盒：clientWidth/Height 取整后与文本域实际换行宽度不一致，
    // 会让镜像层的换行位置与文本域错开，表现为高亮跑到对应文字的下方
    width: `${textareaRect.width - gutterWidth}px`,
    height: `${textareaRect.height - gutterHeight}px`,
    left: `${textareaRect.left - fieldRect.left}px`,
    top: `${textareaRect.top - fieldRect.top}px`,
  };
  for (const key of copied) {
    next[key] = (style as any)[key];
  }
  mirrorStyle.value = next;
  // 样式要等本次渲染完成后才生效，滚动位置需在其后同步
  void nextTick(syncScroll);
}

function syncScroll() {
  if (!mirrorRef.value || !textareaEl) return;
  mirrorRef.value.scrollTop = textareaEl.scrollTop;
  mirrorRef.value.scrollLeft = textareaEl.scrollLeft;
}

function onTextareaClick() {
  if (!textareaEl || !highlightItems.value.length) return;
  const position = textareaEl.selectionStart ?? 0;
  const hit = highlightItems.value.find(
    (item) => position >= item.start && position < item.end,
  );
  if (hit) checkerRef.value?.focusItem(hit.key, { open: false });
}

function setupTextarea() {
  teardownTextarea();
  if (!props.compliance) return;
  const textarea = resolveTextarea();
  if (!textarea) return;
  textareaEl = textarea;
  textarea.addEventListener('scroll', syncScroll, { passive: true });
  textarea.addEventListener('click', onTextareaClick);
  textarea.addEventListener('input', syncMirror);
  window.addEventListener('resize', syncMirror);
  if (typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(() => syncMirror());
    resizeObserver.observe(textarea);
  }
  syncMirror();
}

function teardownTextarea() {
  if (textareaEl) {
    textareaEl.removeEventListener('scroll', syncScroll);
    textareaEl.removeEventListener('click', onTextareaClick);
    textareaEl.removeEventListener('input', syncMirror);
  }
  resizeObserver?.disconnect();
  resizeObserver = undefined;
  window.removeEventListener('resize', syncMirror);
  textareaEl = null;
}

function onItemsChange(items: ComplianceItem[]) {
  complianceItems.value = items;
}

function onLocate(range: { end: number; start: number }) {
  const textarea = textareaEl;
  if (!textarea) return;
  textarea.focus();
  textarea.setSelectionRange(range.start, range.end);
  const lineHeight =
    Number.parseFloat(window.getComputedStyle(textarea).lineHeight) || 20;
  const lines = textarea.value.slice(0, range.start).split('\n').length - 1;
  textarea.scrollTop = Math.max(
    0,
    lines * lineHeight - textarea.clientHeight / 2,
  );
  syncScroll();
}

watch(
  () => props.compliance,
  async (value) => {
    if (!value) {
      teardownTextarea();
      complianceItems.value = [];
      return;
    }
    await nextTick();
    setupTextarea();
  },
);

watch(
  () => [internalValue.value, segments.value.length],
  async () => {
    if (!props.compliance) return;
    await nextTick();
    syncMirror();
  },
);

onMounted(async () => {
  if (!props.compliance) return;
  await nextTick();
  setupTextarea();
});

onBeforeUnmount(() => {
  teardownTextarea();
});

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
  <div class="textarea-wrap" :class="{ extend: showToolbar }">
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
        <AppIcon name="icon-aigc" class="iconfont icon" @click="openAIGC" />
      </div>
    </div>

    <div ref="fieldRef" class="textarea-field">
      <div
        v-if="segments.length"
        ref="mirrorRef"
        class="textarea-mirror"
        :style="mirrorStyle"
        aria-hidden="true"
      >
        <span
          v-for="segment in segments"
          :key="segment.key"
          :class="segment.level ? ['hl', `hl-${segment.level}`] : undefined"
          >{{ segment.text }}</span
        >
      </div>
      <el-input
        ref="inputRef"
        v-model="internalValue"
        type="textarea"
        :autosize="autoSize"
        :clearable="allowClear !== false"
        :disabled="disabled"
        :maxlength="maxLength || 100"
        :placeholder="placeholder"
        :rows="rows"
        :show-word-limit="wordLimit"
        style="width: 100%"
        @blur="onBlur"
      />
    </div>

    <ComplianceChecker
      v-if="compliance"
      ref="checkerRef"
      v-model="internalValue"
      :entry="entry"
      :label="label"
      :platform="platform"
      :sort-order="complianceOrder"
      @itemsChange="onItemsChange"
      @locate="onLocate"
    />

    <div v-if="isNum" class="num">
      <span class="label">{{ label }}{{ t('common.quantity', '数量') }}：</span>
      <span class="value">{{ textNum }}</span>
    </div>

    <AIGCText ref="aigcTextRef" @submit-after="submitAfter" />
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

.textarea-field {
  position: relative;
  width: 100%;
  background: var(--el-fill-color-blank, #fff);
  border-radius: 4px;

  :deep(.el-textarea__inner) {
    background: transparent;
  }
}

.textarea-mirror {
  position: absolute;
  top: 0;
  left: 0;
  margin: 0;
  overflow: hidden;
  pointer-events: none;
}

.hl {
  border-radius: 2px;
}

.hl-critical,
.hl-high {
  background: rgb(245 108 108 / 28%);
}

.hl-medium {
  background: rgb(230 162 60 / 28%);
}

.hl-low {
  background: rgb(144 147 153 / 28%);
}
</style>
