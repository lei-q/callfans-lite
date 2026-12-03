<script setup lang="ts">
import { $t } from '@vben/locales';
import { computed } from 'vue';
import type { Component } from 'vue';

/** 元信息展示项：由父组件 children 传入，驱动 doubleRow 第二行渲染 */
export interface GroupMetaItem {
  key: string;
  label: string;
  icon?: Component;
}

/** 分组选项：其余字段通过 children 的 key 动态取值 */
export interface GroupItem {
  value?: string | number;
  label?: string;
  [key: string]: any;
}

interface Props {
  /** v-model 绑定的选中文本（对应 labelField/valueField 字段值） */
  modelValue?: string | number;
  options: GroupItem[];
  placeholder?: string;
  /** 展示标签对应的字段名，默认 'label' */
  labelField?: string;
  /** 选中值对应的字段名（即输入框回填的文本来源），默认与 labelField 一致 */
  valueField?: string;
  /** 元信息展示配置（未传时展示默认的设备/账号/代理数量） */
  children?: GroupMetaItem[];
  disabled?: boolean;
  clearable?: boolean;
  /** 是否在聚焦时触发建议（与 el-autocomplete 一致） */
  triggerOnFocus?: boolean;
  maxlength?: number;
}

const props = withDefaults(defineProps<Props>(), {
  placeholder: '',
  labelField: 'label',
  valueField: 'label',
  disabled: false,
  clearable: true,
  triggerOnFocus: true,
  maxlength: 50,
});

const emit = defineEmits<{
  (e: 'update:modelValue', value: string | number): void;
  (e: 'change', value: string | number): void;
  (e: 'select', item: Record<string, any>): void;
}>();

/** 默认元信息：设备/账号/代理数量（doubleRow 第二行） */
const defaultOptions = computed<GroupMetaItem[]>(() => [
  { key: 'amount', label: $t('common.groupSelect.device') },
  { key: 'accAmount', label: $t('common.groupSelect.account') },
  { key: 'proxyAmount', label: $t('common.groupSelect.proxy') },
]);

const metaItems = computed<GroupMetaItem[]>(
  () => props.children ?? defaultOptions.value,
);

/**
 * 旧 el-autocomplete 语义：自由输入分组名，按 labelField 模糊匹配已有分组，
 * 返回带 value（= 分组名文本）的完整项，选中后输入框回填名称文本。
 */
function fetchSuggestions(queryString: string, cb: (list: GroupItem[]) => void) {
  const kw = String(queryString || '').trim().toLowerCase();
  const result = props.options
    .filter((item) => {
      const label = String(item[props.labelField] ?? '').toLowerCase();
      return !kw || label.includes(kw);
    })
    .map((item) => ({
      ...item,
      value: item[props.valueField] ?? item[props.labelField],
    }));
  cb(result);
}
</script>

<template>
  <el-autocomplete
    :model-value="modelValue"
    :fetch-suggestions="fetchSuggestions"
    :placeholder="placeholder"
    :disabled="disabled"
    :clearable="clearable"
    :trigger-on-focus="triggerOnFocus"
    :maxlength="maxlength"
    popper-class="group-autocomplete-popper"
    style="width: 100%"
    @update:model-value="emit('update:modelValue', $event)"
    @change="emit('change', $event)"
    @select="emit('select', $event)"
  >
    <template #default="{ item }">
      <div class="option-double-row">
        <div class="option-name">{{ item[labelField] }}</div>
        <div class="option-meta-double">
          <template v-for="(meta, index) in metaItems" :key="meta.key">
            <span v-if="index > 0" class="divider">|</span>
            <span
              class="meta-double-item"
              :class="{ zero: item[meta.key] === 0 }"
            >
              {{ meta.label }} {{ item[meta.key] }}
            </span>
          </template>
        </div>
      </div>
    </template>
  </el-autocomplete>
</template>

<style lang="scss" scoped>
.option-double-row {
  display: block;
  width: 100%;
  line-height: 1.25;

  .option-name {
    font-size: 14px;
    color: var(--el-text-color-primary);
    line-height: 1.25;
    margin-bottom: 2px;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .option-meta-double {
    display: flex;
    align-items: center;
    gap: 6px;
    min-height: 18px;
    white-space: nowrap;
    overflow: hidden;

    .meta-double-item {
      font-size: 10px;
      color: var(--el-text-color-secondary);
      flex-shrink: 0;

      &.zero {
        color: var(--el-text-color-placeholder);
      }
    }

    .divider {
      font-size: 13px;
      color: var(--el-text-color-placeholder);
      flex-shrink: 0;
    }
  }
}
</style>

<style lang="scss">
/* 非 scoped：穿透 el-autocomplete 建议下拉层，支持双行展示 */
.group-autocomplete-popper {
  .el-autocomplete-suggestion li {
    padding: 6px 16px;
    line-height: 1.25;
  }
}
</style>
