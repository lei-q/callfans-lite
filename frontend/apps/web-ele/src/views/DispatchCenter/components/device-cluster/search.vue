<script lang="ts" setup>
import { useVbenForm } from '#/adapter/form';
import { useDictStore } from '#/store';
import { getFormOptions } from './table.config';

defineProps<{
  loading: boolean;
}>();

const emit = defineEmits<{
  search: [
    values: {
      condition?: string;
      deviceStatus?: string;
      eventTaskStatus?: string;
      tagId?: string[];
      suiteIds?: string[];
    },
  ];
}>();

const dictStore = useDictStore();

let searchFormApi: ReturnType<typeof useVbenForm>[1] | null = null;

/**
 * 失焦时若 condition 值与上次提交时一致，跳过查询避免无效请求。
 * Enter 提交后输入框未失焦 → isEnterKeyHandled 标记让紧跟着的 blur 跳过。
 */
let lastSubmittedCondition = '';
let isEnterKeyHandled = false;

const formOptions = {
  ...getFormOptions(),
  submitOnChange: false,
  showDefaultActions: false,
  resetButtonOptions: { show: false },
  submitButtonOptions: { show: false },
  handleSubmit: (values: Record<string, any>) => {
    lastSubmittedCondition = values.condition ?? '';
    emit('search', values as any);
  },
};

formOptions.schema = formOptions.schema.map((field) => {
  const extra: Record<string, any> = {};
  if (field.fieldName === 'condition') {
    extra.onKeyup = (e: KeyboardEvent) => {
      if (e.key === 'Enter') {
        isEnterKeyHandled = true;
        (e.target as HTMLInputElement)?.blur();
      }
    };
    extra.onBlur = () => {
      // Enter 触发的失焦，跳过（submitOnEnter 已提交过）
      if (isEnterKeyHandled) {
        isEnterKeyHandled = false;
        return;
      }
      // 值未变化，跳过
      const currentVal =
        (searchFormApi?.form?.values as Record<string, any> | undefined)
          ?.condition ?? '';
      if (currentVal === lastSubmittedCondition) {
        return;
      }
      searchFormApi?.validateAndSubmitForm();
    };
  } else {
    extra.onChange = () => searchFormApi?.validateAndSubmitForm();
  }
  return {
    ...field,
    componentProps: { ...field.componentProps, ...extra },
  };
});

const [SearchForm, formApi] = useVbenForm(formOptions);
searchFormApi = formApi;

formApi.updateSchema([
  {
    fieldName: 'deviceStatus',
    componentProps: {
      options: dictStore.getDictOptions('MOBILE_STATUS') || [],
    },
  },
  {
    fieldName: 'eventTaskStatus',
    componentProps: {
      options: dictStore.getDictOptions('TASK_STATUS') || [],
    },
  },
]);

/** 外部写入搜索条件并触发查询（矩阵带入 IP） */
function setCondition(value: string) {
  lastSubmittedCondition = value;
  formApi.setValues({ condition: value });
  emit('search', {
    condition: value,
    deviceStatus: '',
    eventTaskStatus: '',
    tagId: [],
  });
}

defineExpose({ setCondition });
</script>

<template>
  <div class="device-cluster-search">
    <SearchForm />
  </div>
</template>

<style lang="scss" scoped>
.device-cluster-search {
  :deep(.grid-cols-24) {
    grid-template-columns: repeat(24, minmax(0, 1fr));
  }

  :deep(.vben-form) {
    .vben-form-item {
      margin-bottom: 0;
    }
  }
}
</style>
