<script setup lang="ts">
import type { ComplianceLayerStatus } from '../types';
import type { UnifiedAiController } from '../unified';

import { computed } from 'vue';

import { $t } from '@vben/locales';

const props = defineProps<{
  /** 由 SubmitForm 暴露的统一 AI 复核控制器 */
  controller?: null | UnifiedAiController;
}>();

const status = computed<ComplianceLayerStatus>(
  () => props.controller?.status.value ?? 'idle',
);
const dirty = computed(() => props.controller?.dirty.value ?? false);
const model = computed(() => props.controller?.model.value ?? '');
const reviewedAt = computed(() => props.controller?.reviewedAt.value ?? '');

const timeText = computed(() => {
  const value = reviewedAt.value;
  return value.length >= 16 ? value.slice(11, 16) : '';
});

const label = computed(() => {
  if (status.value === 'checking') return $t('compliance.btn.reviewing');
  if (status.value === 'done') {
    return timeText.value
      ? $t('compliance.btn.reviewedAt', { time: timeText.value })
      : $t('compliance.btn.reviewed');
  }
  if (status.value === 'failed') return $t('compliance.btn.failed');
  return $t('compliance.btn.review');
});

const tip = computed(() => {
  const parts: string[] = [];
  parts.push($t('compliance.btn.tipTitle'));
  let statusText = $t('compliance.btn.statusFailed');
  switch (status.value) {
    case 'checking': {
      statusText = $t('compliance.btn.statusChecking');

      break;
    }
    case 'done': {
      statusText = $t('compliance.btn.statusDone');

      break;
    }
    case 'idle': {
      statusText = $t('compliance.btn.statusIdle');

      break;
    }
    // No default
  }
  parts.push($t('compliance.btn.status', { status: statusText }));
  if (model.value)
    parts.push($t('compliance.btn.model', { model: model.value }));
  if (reviewedAt.value) {
    parts.push($t('compliance.btn.time', { time: reviewedAt.value }));
  }
  if (dirty.value) parts.push($t('compliance.btn.dirty'));
  return parts.join('; ');
});

function onClick() {
  void props.controller?.run();
}
</script>

<template>
  <el-tooltip v-if="controller" :content="tip" placement="top">
    <el-button
      :loading="status === 'checking'"
      style="width: auto"
      @click="onClick"
    >
      {{ label }}
    </el-button>
  </el-tooltip>
</template>
