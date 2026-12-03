<script lang="ts" setup>
/**
 * TagCell — 标签单元格组件
 *
 * - 展示态：<el-tag> 标签组，支持单个删除
 * - 点击 → 切换为 TagSelectEdit 编辑组件
 * - blur 退出编辑态 → 调 bindAccountTagApi 同步后端
 *
 * @module Account/components
 */
import { inject, ref, withDefaults, type Ref } from 'vue';
import { ElMessage } from 'element-plus';
import { $t } from '@vben/locales';
import {
  bindAccountTagApi,
  delAccountTagApi,
  getAccountTagListApi,
} from '#/api/core/account';
import TagSelectEdit from './TagSelectEdit.vue';

interface TagOption {
  tagId: string | number;
  tagName: string;
}

const props = withDefaults(
  defineProps<{
    modelValue: TagOption[];
    accountId: string | number;
  }>(),
  {
    modelValue: () => [],
  },
);

const emit = defineEmits<{
  'update:modelValue': [val: TagOption[]];
}>();

const isEditing = ref(false);
const editingTags = ref<TagOption[]>([]);
const fullTagList = inject<Ref<{ tagId: string | number; tagName: string }[]>>(
  'fullTagList',
  ref([]),
);

function enterEdit() {
  editingTags.value = [...props.modelValue];
  isEditing.value = true;
}

function onEditChange(val: TagOption[]) {
  editingTags.value = val;
}

function onAddTag(tag: TagOption) {
  fullTagList.value.push(tag);
  // 后台新增后刷新全量列表，确保数据一致
  getAccountTagListApi({}).then((res) => {
    const payload = res?.data || res || {};
    fullTagList.value = (payload.records || payload || []).map((item: any) => ({
      tagId: item.tagId || item.id,
      tagName: item.tagName || item.name,
    }));
  });
}

/** 退出编辑 → 仅变更时同步后端，成功后更新表格 */
async function onEditBlur() {
  const current = editingTags.value;
  const committed = props.modelValue;
  const changed =
    current.length !== committed.length ||
    current.some((t, i) => t.tagId !== committed[i]?.tagId);

  if (!changed) {
    isEditing.value = false;
    return;
  }
  try {
    await bindAccountTagApi({
      accountId: String(props.accountId),
      tagIds: current.map((t) => String(t.tagId)),
    });
    emit('update:modelValue', current);
  } catch {
    // 静默处理，保持原值不变
  }
  isEditing.value = false;
}

async function handleRemove(tag: TagOption) {
  try {
    await delAccountTagApi({ tagId: String(tag.tagId) });
    emit(
      'update:modelValue',
      props.modelValue.filter((t) => t.tagId !== tag.tagId),
    );
    ElMessage.success($t('account.tag.removed'));
  } catch {
    ElMessage.error($t('account.tag.removeFailed'));
  }
}
</script>

<template>
  <div class="tag-cell" @click="enterEdit">
    <template v-if="isEditing">
      <TagSelectEdit
        :model-value="editingTags"
        :options="fullTagList"
        @update:model-value="onEditChange"
        @add-tag="onAddTag"
        @blur="onEditBlur"
      />
    </template>
    <template v-else>
      <el-tooltip :content="modelValue.map((t) => t.tagName).join('、')">
        <el-badge
          :value="modelValue.length - 2"
          class="badge_wrap"
          :offset="[12, 9]"
          :hidden="modelValue.length <= 2"
        >
          <template v-for="(tag, tagIndex) in modelValue">
            <template v-if="tagIndex <= 1">
              <el-tag
                :key="tag.tagId"
                effect="plain"
                size="small"
                type="primary"
                closable
                @close.stop="handleRemove(tag)"
              >
                {{ tag.tagName }}
              </el-tag>
            </template>
          </template>
        </el-badge>
      </el-tooltip>
    </template>
  </div>
</template>

<style lang="scss" scoped>
.tag-cell {
  display: flex;
  gap: 4px;
  height: 100%;
  padding: 4px 8px;
  align-items: center;
  cursor: pointer;

  .el-tag {
    margin: 0;
  }
}
.badge_wrap {
  display: flex;
  align-items: center;
  gap: 4px;
}
</style>
