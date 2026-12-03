<script lang="ts" setup>
/**
 * TagSelectEdit — 标签选择组件
 *
 * Select 多选 + 可筛选 + 底部新增标签。
 * 标签列表由父组件通过 options prop 传入（避免重复请求）。
 *
 * @module Account/components
 */
import { computed, nextTick, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { addAccountTagApi } from '#/api/core/account';
import { $t } from '@vben/locales';

interface TagOption {
  tagId: string | number;
  tagName: string;
}

const props = defineProps<{
  modelValue: TagOption[];
  options: TagOption[];
}>();

const emit = defineEmits<{
  'update:modelValue': [val: TagOption[]];
  'add-tag': [tag: TagOption];
}>();

const isAdding = ref(false);
const newTagName = ref('');
const selectRef = ref<{ focus: () => void } | null>(null);
const tagInputRef = ref<{ focus: () => void } | null>(null);

watch(isAdding, (val) => {
  if (val) nextTick(() => tagInputRef.value?.focus());
});

const selectedIds = computed<(string | number)[]>({
  get: () => (props.modelValue || []).map((t) => t.tagId),
  set: (val) =>
    emit(
      'update:modelValue',
      props.options.filter((t) => val.includes(t.tagId)),
    ),
});

nextTick(() => selectRef.value?.focus());

async function confirmAdd() {
  const name = newTagName.value.trim();
  if (!name) return;
  try {
    const res = await addAccountTagApi({ tagName: name });
    const payload = res?.data || res || {};
    const newTag: TagOption = {
      tagId: payload.tagId || payload.id,
      tagName: name,
    };
    emit('add-tag', newTag);
    clearAddState();
  } catch (err: any) {
    console.log(err);
  }
}

function clearAddState() {
  newTagName.value = '';
  isAdding.value = false;
}
</script>

<template>
  <el-select
    ref="selectRef"
    v-model="selectedIds"
    multiple
    size="small"
    collapse-tags
    collapse-tags-tooltip
    filterable
    clearable
    :placeholder="$t('account.tag.selectOrAdd')"
    class="tag-select-edit"
    @visible-change="
      (v: boolean) => {
        if (!v) clearAddState();
      }
    "
  >
    <el-option
      v-for="t in options"
      :key="t.tagId"
      :label="t.tagName"
      :value="t.tagId"
    />
    <template #footer>
      <el-button v-if="!isAdding" text bg size="small" @click="isAdding = true">
        {{ $t('account.tag.add') }}
      </el-button>
      <template v-else>
        <el-input
          ref="tagInputRef"
          v-model="newTagName"
          class="new-tag-input"
          :placeholder="$t('account.tag.inputName')"
          size="small"
          @keyup.enter="confirmAdd"
          maxlength="20"
        />
        <div class="new-tag-actions">
          <el-button type="primary" size="small" @click="confirmAdd"
            >{{ $t('common.confirm') }}</el-button
          >
          <el-button size="small" @click="clearAddState">{{ $t('common.cancel') }}</el-button>
        </div>
      </template>
    </template>
  </el-select>
</template>

<style lang="scss" scoped>
.tag-select-edit {
  width: 100%;
}
.new-tag-input {
  width: 100%;
  margin-bottom: 6px;
}
.new-tag-actions {
  display: flex;
  gap: 8px;
}
</style>
