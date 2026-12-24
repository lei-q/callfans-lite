<script setup lang="ts">
import type { TaskPageParams } from '#/api/core/task';

import { computed, ref } from 'vue';
import { $t } from '@vben/locales';
import { getTaskFailureSummaryApi } from '#/api/core/task';
import { failureRows } from '../task-failure';

const props = defineProps<{ query?: TaskPageParams }>();
const emit = defineEmits<{ filter: [category: string] }>();
const visible = ref(false);
const loading = ref(false);
const failed = ref(false);
const rows = ref<ReturnType<typeof failureRows>>([]);
const total = computed(() =>
  rows.value.reduce((sum, row) => sum + row.count, 0),
);

async function open() {
  if (!props.query || loading.value) return;
  visible.value = true;
  loading.value = true;
  failed.value = false;
  rows.value = [];
  try {
    const result = await getTaskFailureSummaryApi(props.query);
    if (!result?.data) throw new Error('Missing failure summary');
    rows.value = failureRows(result.data);
  } catch {
    failed.value = true;
  } finally {
    loading.value = false;
  }
}

function select(value: string) {
  visible.value = false;
  emit('filter', value);
}
</script>

<template>
  <el-button type="primary" plain :disabled="!query || loading" @click="open">
    {{ $t('task.failureSummary') }}
  </el-button>
  <el-dialog
    v-model="visible"
    :title="$t('task.failureSummary')"
    width="min(520px, 94vw)"
    append-to-body
  >
    <div v-loading="loading" class="min-h-32">
      <p class="text-muted-foreground mb-4 text-sm">
        {{ $t('task.failureScope') }}
      </p>
      <el-alert
        v-if="failed"
        type="error"
        :closable="false"
        :title="$t('task.failureLoadError')"
      />
      <template v-else-if="total">
        <strong>{{ $t('task.failureTotal', { count: total }) }}</strong>
        <button
          v-for="row in rows"
          :key="row.value"
          type="button"
          class="failure-row"
          @click="select(row.value)"
        >
          <span>{{ row.label }}</span>
          <el-progress
            :percentage="Math.round((row.count / total) * 100)"
            :show-text="false"
          />
          <strong>{{ row.count }}</strong>
          <span>{{ ((row.count / total) * 100).toFixed(1) }}%</span>
        </button>
      </template>
      <el-empty v-else-if="!loading" :description="$t('task.failureEmpty')" />
    </div>
  </el-dialog>
</template>

<style scoped>
.failure-row {
  display: grid;
  grid-template-columns: 2fr 2fr auto 58px;
  gap: 12px;
  align-items: center;
  width: 100%;
  padding: 12px 4px;
  text-align: right;
  font: inherit;
  color: inherit;
  cursor: pointer;
  background: transparent;
  border: 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.failure-row span:first-child {
  color: var(--el-color-primary);
  text-align: left;
}

.failure-row:hover {
  background: var(--el-fill-color-light);
}
</style>
