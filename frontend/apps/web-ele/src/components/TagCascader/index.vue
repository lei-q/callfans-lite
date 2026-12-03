<script setup lang="ts">
import { onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { getTagListApi } from '#/api';

const props = withDefaults(
  defineProps<{
    allowClear?: boolean;
    disabled?: boolean;
    modelValue?: number | string;
    placeholder?: string;
    showSearch?: boolean;
  }>(),
  {
    allowClear: true,
    disabled: false,
    showSearch: true,
  },
);

const emit = defineEmits<{
  (e: 'update:modelValue', v: number | string | undefined): void;
  (e: 'change', tagName?: string): void;
  (e: 'change-path', path: string[], selected: Record<string, any> | null): void;
}>();

const tagCascaderData = ref<any[]>([]);
const cascaderValue = ref<string[]>([]);

function formatTagCascaderData(tags: any[]): any[] {
  if (!Array.isArray(tags)) return [];
  return tags.map((tag) => {
    const node: Record<string, any> = {
      id: tag.id,
      parentId: tag.parentId,
      tagName: tag.tagName,
    };
    if (tag.children?.length) {
      node.children = formatTagCascaderData(tag.children);
    }
    return node;
  });
}

async function loadTagList() {
  try {
    const res: any = await getTagListApi();
    const payload = res?.data ?? res;
    tagCascaderData.value = formatTagCascaderData(Array.isArray(payload) ? payload : []);
  } catch {
    tagCascaderData.value = [];
  }
}

function findTagPath(tagName: string, options: any[], path: string[] = []): null | string[] {
  if (!tagName || !options?.length) return null;
  for (const option of options) {
    const currentPath = [...path, option.tagName];
    if (option.tagName === tagName && !option.children?.length) {
      return currentPath;
    }
    if (option.children?.length) {
      const found = findTagPath(tagName, option.children, currentPath);
      if (found) return found;
    }
  }
  return null;
}

function findTagPathById(tagId: number, options: any[], path: string[] = []): null | string[] {
  if (tagId == null || !options?.length) return null;
  for (const option of options) {
    const currentPath = [...path, option.tagName];
    if (Number(option.id) === Number(tagId)) return currentPath;
    if (option.children?.length) {
      const found = findTagPathById(tagId, option.children, currentPath);
      if (found) return found;
    }
  }
  return null;
}

function findNodeByPath(pathArray: string[], options: any[], index = 0): any {
  if (!pathArray?.length || !options?.length || index >= pathArray.length) return null;
  const targetName = pathArray[index];
  for (const option of options) {
    if (option.tagName === targetName) {
      if (index === pathArray.length - 1) return option;
      if (option.children?.length) {
        const found = findNodeByPath(pathArray, option.children, index + 1);
        if (found) return found;
      }
    }
  }
  return null;
}

function syncValueFromModel() {
  const v = props.modelValue;
  if (v === undefined || v === null || v === '') {
    cascaderValue.value = [];
    return;
  }
  if (!tagCascaderData.value.length) return;
  if (typeof v === 'number' || (typeof v === 'string' && /^\d+$/.test(v))) {
    const path = findTagPathById(Number(v), tagCascaderData.value);
    cascaderValue.value = path || [];
  } else if (typeof v === 'string' && v.includes('/')) {
    cascaderValue.value = v.split('/').filter((item) => item?.trim());
  } else if (typeof v === 'string') {
    const path = findTagPath(v, tagCascaderData.value);
    cascaderValue.value = path || [];
  } else {
    cascaderValue.value = [];
  }
}

watch(
  () => props.modelValue,
  () => syncValueFromModel(),
  { immediate: true },
);

watch(tagCascaderData, () => syncValueFromModel(), { deep: true });

function handleChange(val: string[] | null | undefined) {
  const path = val ?? [];
  const selected = path.length ? findNodeByPath(path, tagCascaderData.value) : null;
  /** 与旧项目一致：v-model 传标签名；多级用 / 拼接（与社群 groupTags、筛选接口一致） */
  const tagName = path.length ? path.join('/') : undefined;
  emit('update:modelValue', tagName);
  emit('change', selected?.tagName);
  emit('change-path', path, selected);
}

const fieldProps = {
  children: 'children',
  label: 'tagName',
  value: 'tagName',
} as const;

onMounted(() => {
  loadTagList();
});
</script>

<template>
  <ElCascader
    v-model="cascaderValue"
    class="tag-cascader"
    :clearable="allowClear"
    :disabled="disabled"
    :filterable="showSearch"
    :options="tagCascaderData"
    :placeholder="placeholder || $t('tagCascader.placeholder')"
    :props="fieldProps"
    :show-all-levels="true"
    @change="handleChange"
  />
</template>

<style scoped>
.tag-cascader {
  display: block;
  width: 100%;
}

.tag-cascader :deep(.el-input) {
  width: 100%;
}

.tag-cascader :deep(.el-input__wrapper) {
  width: 100%;
}
</style>
