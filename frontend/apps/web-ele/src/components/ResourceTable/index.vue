<script lang="ts" setup>
/**
 * 通用「查询 + 表格 + 分页」页：platform 项目的资产、应用、分组等页面共用。
 * loader 返回 { records, total }；search 里的字段会作为查询参数传给 loader。
 */
import { onMounted, reactive, ref, watch } from 'vue';

export interface TableColumn {
  formatter?: (row: any) => string;
  label: string;
  minWidth?: number;
  prop?: string;
  tag?: Record<string, { text: string; type?: 'danger' | 'info' | 'success' | 'warning' }>;
  width?: number;
}
export interface SearchField {
  key: string;
  label: string;
  options?: Array<{ label: string; value: string }>;
  placeholder?: string;
}

const props = defineProps<{
  columns: TableColumn[];
  loader: (params: Record<string, any>) => Promise<{ records: any[]; total: number }>;
  rowKey?: string;
  search?: SearchField[];
  tip?: string;
}>();

const query = reactive<Record<string, string>>({});
const pager = reactive({ current: 1, size: 10, total: 0 });
const rows = ref<any[]>([]);
const loading = ref(false);

async function load() {
  loading.value = true;
  try {
    const params: Record<string, any> = { current: pager.current, size: pager.size };
    for (const [k, v] of Object.entries(query)) if (v !== '' && v != null) params[k] = v;
    const r = await props.loader(params);
    rows.value = r.records;
    pager.total = r.total;
  } finally {
    loading.value = false;
  }
}
const doSearch = () => { pager.current = 1; void load(); };
const reset = () => { for (const k of Object.keys(query)) query[k] = ''; doSearch(); };
const cell = (c: TableColumn, row: any) => (c.formatter ? c.formatter(row) : c.prop ? (row[c.prop] ?? '') : '');

onMounted(load);
watch(() => props.loader, doSearch);
defineExpose({ reload: load });
</script>

<template>
  <div>
    <el-form v-if="search?.length" :model="query" inline @submit.prevent="doSearch">
      <el-form-item v-for="f in search" :key="f.key" :label="f.label">
        <el-select v-if="f.options" v-model="query[f.key]" clearable :placeholder="f.placeholder || '全部'" style="width: 140px">
          <el-option v-for="o in f.options" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-input v-else v-model="query[f.key]" clearable :placeholder="f.placeholder || `请输入${f.label}`" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" native-type="submit">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </el-form-item>
    </el-form>
    <p v-if="tip" class="rt-tip">{{ tip }}</p>
    <el-table v-loading="loading" :data="rows" :row-key="rowKey || 'id'" style="width: 100%">
      <el-table-column v-for="c in columns" :key="c.label" :label="c.label" :width="c.width" :min-width="c.minWidth || 110" show-overflow-tooltip>
        <template #default="{ row }">
          <el-tag v-if="c.tag && c.prop && c.tag?.[String(row[c.prop])]" :type="c.tag?.[String(row[c.prop])].type" size="small">{{ c.tag?.[String(row[c.prop])].text }}</el-tag>
          <span v-else>{{ cell(c, row) }}</span>
        </template>
      </el-table-column>
      <slot name="extra" />
    </el-table>
    <el-pagination
      v-model:current-page="pager.current"
      v-model:page-size="pager.size"
      class="rt-pager"
      background
      layout="total, sizes, prev, pager, next"
      :total="pager.total"
      :page-sizes="[10, 20, 50, 100]"
      @change="load"
    />
  </div>
</template>

<style scoped>
.rt-pager { justify-content: flex-end; margin-top: 14px; }
.rt-tip { margin: 0 0 10px; color: var(--el-text-color-secondary); font-size: 13px; }
</style>
