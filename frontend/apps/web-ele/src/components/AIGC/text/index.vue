<script setup lang="ts">
import { computed, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import { postWcmTextLibraryPageApi } from '#/api';

const props = withDefaults(
  defineProps<{
    title?: string;
  }>(),
  {
    title: '',
  },
);

const emit = defineEmits<{
  (event: 'submitAfter', value: string): void;
}>();

const visible = ref(false);
const loading = ref(false);
const mixField = ref('');
const current = ref(1);
const size = ref(20);
const total = ref(0);
const tableData = ref<Record<string, any>[]>([]);
const selectedCells = ref<Record<string, boolean>>({});

function t(key: string, fallback: string) {
  const value = $t(key as never) as string;
  return value && value !== key ? value : fallback;
}

const columns = computed(() => [
  { label: t('textLibrary.topic', '主题'), prop: 'topic' },
  { label: t('textLibrary.textTitle', '发布文案'), prop: 'textTitle' },
  { label: t('textLibrary.hashTags', '标签'), prop: 'hashTags' },
  { label: t('textLibrary.mainTextRef', '主文案参照'), prop: 'mainTextRef' },
  { label: t('textLibrary.mainText', '主文案'), prop: 'mainText' },
  { label: t('textLibrary.keyWords', '关键词'), prop: 'keyWords' },
  { label: t('textLibrary.coverText', '封面文案'), prop: 'coverText' },
]);

const drawerTitle = computed(
  () => props.title?.trim() || t('textLibrary.textLibrary', '文本库'),
);

function getCellKey(record: Record<string, any>, column: string) {
  if (!record?.id) return 'invalid_key';
  return `${record.id}_${column}`;
}

function isSelected(record: Record<string, any>, column: string) {
  const key = getCellKey(record, column);
  return !!selectedCells.value[key];
}

function toggleCell(record: Record<string, any>, column: string) {
  if (!record?.id) return;
  const key = getCellKey(record, column);
  if (selectedCells.value[key]) {
    delete selectedCells.value[key];
  } else {
    selectedCells.value[key] = true;
  }
}

function clearSelection() {
  selectedCells.value = {};
}

function parsePageData(response: any) {
  const body = response?.data || {};
  tableData.value = body.records || [];
  total.value = body.total || 0;
}

async function fetchList() {
  loading.value = true;
  try {
    const response: any = await postWcmTextLibraryPageApi({
      current: current.value,
      isEnd: true,
      mixField: mixField.value,
      size: size.value,
    });
    parsePageData(response);
    clearSelection();
  } finally {
    loading.value = false;
  }
}

function handleSearch() {
  current.value = 1;
  fetchList();
}

function handleCurrentChange(page: number) {
  current.value = page;
  fetchList();
}

function handleClose() {
  visible.value = false;
}

function handleSubmit() {
  const count = Object.keys(selectedCells.value).length;
  if (count === 0) {
    ElMessage.warning(
      t(
        'textLibrary.pleaseSelectAtLeastOneTextContent',
        '请至少选择一条文案内容',
      ),
    );
    return;
  }

  const result = tableData.value
    .filter((record) => record?.id)
    .map((record) => {
      const rowValues: string[] = [];
      columns.value.forEach((column) => {
        const cellKey = getCellKey(record, column.prop);
        const value = record[column.prop];
        if (selectedCells.value[cellKey] && value) {
          rowValues.push(`${value}`);
        }
      });
      return rowValues.length > 0 ? rowValues.join('') : null;
    })
    .filter((rowText): rowText is string => !!rowText);

  if (result.length === 0) {
    ElMessage.warning(
      t('textLibrary.selectedTextContentCannotBeEmpty', '选中文案内容不能为空'),
    );
    return;
  }

  emit('submitAfter', result.join('\n'));
  handleClose();
}

function open() {
  visible.value = true;
  current.value = 1;
  mixField.value = '';
  fetchList();
}

defineExpose({ open });
</script>

<template>
  <el-drawer
    v-model="visible"
    :title="drawerTitle"
    size="1000px"
    :append-to-body="true"
    @close="handleClose"
  >
    <div class="aigc-text-drawer">
      <div class="toolbar">
        <el-input
          v-model="mixField"
          clearable
          :placeholder="t('common.pleaseInput', '请输入')"
          @keyup.enter="handleSearch"
        />
        <el-button type="primary" @click="handleSearch">
          {{ t('common.search', '查询') }}
        </el-button>
      </div>

      <el-table :data="tableData" border size="small" height="520" v-loading="loading">
        <el-table-column
          v-for="column in columns"
          :key="column.prop"
          :prop="column.prop"
          :label="column.label"
          min-width="130"
          align="center"
        >
          <template #default="{ row }">
            <el-tooltip :content="row[column.prop]" placement="top" :show-after="300">
              <div
                class="selectable-cell"
                :class="{ 'selected-cell': isSelected(row, column.prop) }"
                @click="toggleCell(row, column.prop)"
              >
                <span class="ellipsis">{{ row[column.prop] }}</span>
              </div>
            </el-tooltip>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          background
          layout="total, prev, pager, next"
          :current-page="current"
          :page-size="size"
          :total="total"
          @current-change="handleCurrentChange"
        />
      </div>
    </div>

    <template #footer>
      <div class="footer">
        <el-button @click="handleClose">
          {{ t('textLibrary.materialLibraryCancel', '取消') }}
        </el-button>
        <el-button type="primary" @click="handleSubmit">
          {{ t('textLibrary.confirm', '确认') }}
        </el-button>
      </div>
    </template>
  </el-drawer>
</template>

<style scoped>
.aigc-text-drawer {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.toolbar {
  display: flex;
  gap: 8px;
}

.toolbar :deep(.el-input) {
  flex: 1;
}

.selectable-cell {
  display: flex;
  align-items: center;
  height: 42px;
  padding: 0 8px;
  cursor: pointer;
}

.selectable-cell:hover {
  background: #f0f7ff;
}

.selected-cell {
  background: #e6f7ff;
  border: 1px solid #1890ff;
}

.ellipsis {
  display: inline-block;
  width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pager {
  display: flex;
  justify-content: flex-end;
}

.footer {
  display: flex;
  justify-content: center;
  gap: 8px;
}
</style>
