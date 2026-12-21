<template>
  <el-select
    v-model="innerValue"
    class="group-select-root"
    :class="{ 'is-double-line': isDoubleLineSelected, 'has-value': hasValue }"
    :placeholder="placeholder || $t('ui.placeholder.select')"
    :disabled="disabled"
    :clearable="clearable"
    :filterable="filterable"
    :multiple="multiple"
    :teleported="teleported"
    popper-class="group-select-popper"
    style="width: 100%"
    :filter-method="handleFilter"
  >
    <!-- 选中态复用双行布局，与下拉选项保持一致（仅单选） -->
    <template v-if="isDoubleLineSelected" #label>
      <div v-if="selectedItem" class="option-double-row">
        <div class="option-name">{{ selectedItem[labelField] }}</div>
        <div class="option-meta-double">
          <template v-for="(meta, index) in metaItems" :key="meta.key">
            <span v-if="index > 0" class="divider">|</span>
            <span
              class="meta-double-item"
              :class="{ zero: selectedItem[meta.key] === 0 }"
            >
              {{ meta.label }} {{ selectedItem[meta.key] }}
            </span>
          </template>
        </div>
      </div>
    </template>

    <el-option
      v-for="item in filteredOptions"
      :key="item[valueField]"
      :value="item[valueField]"
      :label="getSelectLabel(item)"
    >
      <!-- 方案一：单行 Grid 布局 -->
      <div
        v-if="!isDoubleLine"
        class="option-single-row"
        :style="singleRowGridStyle"
      >
        <div class="option-name">{{ item[labelField] }}</div>
        <span
          v-for="meta in metaItems"
          :key="meta.key"
          class="meta-item"
          :class="{ zero: item[meta.key] === 0 }"
        >
          <el-icon v-if="meta.icon">
            <component :is="meta.icon" />
          </el-icon>
          <span class="meta-num">{{ item[meta.key] }}</span>
        </span>
      </div>

      <!-- 方案二：双行布局 -->
      <div v-else class="option-double-row">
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
    </el-option>
  </el-select>
</template>

<script setup lang="ts">
import { $t } from '@vben/locales';
import { Cellphone, User } from '#/components/AppIcon/element-plus';
import { computed, markRaw, ref, toRaw } from 'vue';
import type { Component } from 'vue';

/** 元信息展示项：由父组件 children 传入，驱动单/双行的元信息渲染 */
export interface GroupMetaItem {
  key: string;
  label: string;
  /** 图标（仅 singleRow 使用） */
  icon?: Component;
}

/** 分组选项：value/label 为默认值/标签字段（可用 valueField/labelField 覆盖），其余字段通过 children 的 key 动态取值 */
export interface GroupItem {
  value?: string | number;
  label?: string;
  [key: string]: any;
}

interface Props {
  /** v-model 绑定的选中值，与 option 的 valueField 字段保持一致；multiple 时为数组 */
  modelValue?: string | number | Array<string | number>;
  options: GroupItem[];
  /** 展示模式，默认 'singleRow' */
  displayMode?: 'singleRow' | 'doubleRow';
  placeholder?: string;
  /** 展示标签对应的字段名，默认 'label' */
  labelField?: string;
  /** 选中值对应的字段名，默认 'value' */
  valueField?: string;
  /** 元信息展示配置（未传时展示默认的设备/账号/代理数量） */
  children?: GroupMetaItem[];
  /** 是否禁用 */
  disabled?: boolean;
  /** 是否可清空 */
  clearable?: boolean;
  /** 是否可筛选 */
  filterable?: boolean;
  /** 是否多选 */
  multiple?: boolean;
  /** 下拉弹层是否 teleport 到 body（默认 true）；放在 popover/dialog 内需设 false，避免点击选项关闭容器 */
  teleported?: boolean;
  /** 多选时返回值拼接分隔符（如 ',' 返回 "1,2"）；未设置时多选返回数组 */
  joinSeparator?: string;
}

const props = withDefaults(defineProps<Props>(), {
  displayMode: 'doubleRow',
  placeholder: '',
  labelField: 'label',
  valueField: 'value',
  disabled: false,
  clearable: true,
  filterable: true,
  multiple: false,
  teleported: true,
  joinSeparator: undefined,
});
const emit = defineEmits(['update:modelValue', 'change']);

/** 默认元信息：设备/账号/代理数量，标签通过 $t 国际化（响应语言切换） */
const defaultOptions = computed<GroupMetaItem[]>(() => [
  {
    key: 'amount',
    label: $t('common.groupSelect.device'),
    icon: Cellphone,
  },
  {
    key: 'accAmount',
    label: $t('common.groupSelect.account'),
    icon: User,
  },
  {
    key: 'proxyAmount',
    label: $t('common.groupSelect.proxy'),
    icon: Cellphone,
  },
]);

/** 实际生效的元信息配置（未传 children 时使用默认的设备/账号/代理）；icon 用 markRaw(toRaw) 处理，避免组件被 props 响应式代理触发告警 */
const metaItems = computed<GroupMetaItem[]>(() =>
  (props.children ?? defaultOptions.value).map((meta) => ({
    ...meta,
    icon: meta.icon ? markRaw(toRaw(meta.icon)) : undefined,
  })),
);

/** 是否双行模式：仅在 doubleRow 且存在元信息时生效，否则退化为单行 */
const isDoubleLine = computed(
  () => props.displayMode === 'doubleRow' && metaItems.value.length > 0,
);

/** 选中态是否双行展示：仅单选；多选用 tags 展示，不启用双行选中态 */
const isDoubleLineSelected = computed(
  () => isDoubleLine.value && !props.multiple,
);

/** 是否存在选中值（避免影响空态占位符） */
const hasValue = computed(() => {
  const v = props.modelValue;
  if (props.multiple) return Array.isArray(v) && v.length > 0;
  return v !== undefined && v !== null && v !== '';
});

/** 当前选中项（供选中态双行展示；多选时选中态用 tags，不返回该项） */
const selectedItem = computed<GroupItem | undefined>(() => {
  if (props.multiple) return undefined;
  return props.options.find((o) => o[props.valueField] === props.modelValue);
});

const innerValue = computed({
  get() {
    if (
      props.multiple &&
      props.joinSeparator &&
      typeof props.modelValue === 'string'
    ) {
      return props.modelValue.split(props.joinSeparator).filter(Boolean);
    }
    return props.modelValue;
  },
  set(val) {
    let value = val;
    if (props.multiple && props.joinSeparator && Array.isArray(val)) {
      value = val.join(props.joinSeparator);
    }
    emit('update:modelValue', value);
    emit('change', value);
  },
});

const searchKeyword = ref('');
const filteredOptions = computed(() => {
  if (!searchKeyword.value) return props.options;
  const kw = searchKeyword.value.toLowerCase();
  return props.options.filter((o) =>
    String(o[props.labelField] ?? '')
      .toLowerCase()
      .includes(kw),
  );
});

function handleFilter(val: string) {
  searchKeyword.value = val;
}

/** 单行布局：名称列与元信息列均可收缩（minmax(0, …)），避免长名称/多 children 撑开下拉框 */
const singleRowGridStyle = computed(() => ({
  gridTemplateColumns: `minmax(0, 1fr) repeat(${metaItems.value.length}, minmax(0, 60px))`,
}));

/** el-option 的 label：返回名称字段（选中态双行展示由 #label 插槽负责） */
function getSelectLabel(item: GroupItem): string {
  return String(item[props.labelField] ?? '');
}
</script>

<style lang="scss" scoped>
// 方案1：单行 Grid 布局
.option-single-row {
  display: grid;
  align-items: center;
  width: 100%;

  .option-name {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    font-size: 14px;
    padding-right: 20px;
    color: var(--el-text-color-primary);
    flex-shrink: 0;
  }

  .meta-item {
    display: flex;
    align-items: center;
    justify-content: flex-start;
    gap: 5px;
    height: 20px;
    padding-left: 4px;
    line-height: 10px;
    overflow: hidden;
    font-size: 10px;
    color: var(--el-text-color-secondary);
    flex-shrink: 0;
    :deep(.el-icon) {
      font-size: 14px;
      width: 14px;
      height: 14px;
      flex-shrink: 0;
      color: var(--el-color-primary);
    }

    .meta-num {
      line-height: 10px;
      white-space: nowrap;
    }

    &.zero {
      color: var(--el-text-color-placeholder);
      :deep(.el-icon) {
        color: var(--el-text-color-placeholder) !important;
      }
    }
  }
}

// 方案2：双行布局
.option-double-row {
  display: block !important;
  white-space: normal !important;
  width: 100%;
  // 避免选中态继承 wrapper 的 24px 行高导致与下拉不一致
  line-height: 1.25;

  .option-name {
    font-size: 14px;
    color: var(--el-text-color-primary);
    line-height: 1.25;
    margin-bottom: 2px;
    // 单行省略，避免换行导致高度变化
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .option-meta-double {
    display: flex; /* flex 让分隔符与文字垂直居中 */
    align-items: center;
    gap: 6px;
    min-height: 18px;
    // 单行裁剪，避免换行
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
/* 非 scoped：穿透 el-select 全局 popper */
.group-select-popper {
  .el-select-dropdown__item {
    height: auto !important;
    min-height: 32px !important;
    line-height: 1.25 !important;
    padding: 6px 16px !important;
    overflow: visible !important;
    white-space: normal !important;
  }
  .el-select-dropdown__item > span {
    display: block !important;
    white-space: normal !important;
    width: 100%;
  }
}

/* 选中态双行（doubleRow 且有值）：统一 absolute 居中，聚焦/失焦定位一致，避免 option-name 浮动 */
.group-select-root.is-double-line.has-value {
  /* 固定高度，聚焦/失焦一致 */
  .el-select__wrapper {
    height: 46px;
  }

  /* 聚焦时保持边框颜色不变，消除聚焦/失焦视觉跳动 */
  .el-select__wrapper.is-focused {
    box-shadow: 0 0 0 1px var(--el-border-color) inset;
  }

  /* 选中态双行：聚焦/失焦统一 absolute 垂直居中 */
  .el-select__selected-item.el-select__placeholder {
    position: absolute;
    left: 0;
    right: 0;
    width: auto;
    top: 50%;
    transform: translateY(-50%);
    z-index: 1;
    white-space: normal;
    overflow: visible;
    text-overflow: clip;
  }

  /* 收起态隐藏输入框 */
  .el-select__wrapper:not(.is-focused) .el-select__input-wrapper {
    position: absolute;
    inset: 0;
    opacity: 0;
    z-index: 1;
  }
}
</style>
