<script lang="ts" setup>
/**
 * 任务录屏设置（高性能设置 · 任务录屏）：
 * 开关、保留天数（到期自动删除）、码率/单段时长/单任务分段上限。
 * 保存到本机 ~/.callfans/config/recording.json，立即生效、不需要重启内置后端。
 */
import type { RecordingSettings } from '#/api/core/recording-settings';

import { computed, onMounted, reactive, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import {
  getRecordingSettings,
  saveRecordingSettings,
} from '#/api/core/recording-settings';

const loading = ref(false);
const saving = ref(false);
const advanced = ref(false);
const form = reactive<RecordingSettings>({
  bitrate: 2_000_000,
  enabled: true,
  maxParts: 40,
  retentionDays: 7,
  segmentSeconds: 180,
});

/** 码率用 Mbps 展示/填写（后端存 bps） */
const bitrateMbps = computed({
  get: () => form.bitrate / 1_000_000,
  set: (v: number) => {
    form.bitrate = Math.round(Number(v || 0) * 1_000_000);
  },
});

/** 大约每分钟占用（MB） */
const mbPerMinute = computed(() =>
  Math.max(1, Math.round((form.bitrate * 60) / 8 / 1024 / 1024)),
);

async function load() {
  loading.value = true;
  try {
    Object.assign(form, await getRecordingSettings());
  } catch {
    // 拦截器已提示；保留默认值
  } finally {
    loading.value = false;
  }
}

async function save() {
  if (form.retentionDays < 1 || form.retentionDays > 365) {
    ElMessage.warning($t('highPerformance.recording.retentionInvalid'));
    return;
  }
  saving.value = true;
  try {
    Object.assign(form, await saveRecordingSettings({ ...form }));
    ElMessage.success($t('highPerformance.recording.saved'));
  } catch {
    // 拦截器已提示
  } finally {
    saving.value = false;
  }
}

onMounted(load);
defineExpose({ load });
</script>

<template>
  <el-card v-loading="loading" class="rec-card" shadow="never">
    <div class="rec-card-head">
      <span class="rec-card-title">{{ $t('highPerformance.recording.title') }}</span>
      <span class="rec-card-desc">{{ $t('highPerformance.recording.desc') }}</span>
    </div>

    <el-form label-width="140px" label-position="left">
      <el-form-item :label="$t('highPerformance.recording.enabled')">
        <el-switch v-model="form.enabled" />
        <span class="rec-hint">{{ $t('highPerformance.recording.enabledHint') }}</span>
      </el-form-item>

      <el-form-item :label="$t('highPerformance.recording.retentionDays')">
        <el-input-number
          v-model="form.retentionDays"
          :max="365"
          :min="1"
          :step="1"
          controls-position="right"
          style="width: 140px"
        />
        <span class="rec-hint">{{ $t('highPerformance.recording.retentionHint', { days: form.retentionDays }) }}</span>
      </el-form-item>

      <el-form-item>
        <el-button link type="primary" @click="advanced = !advanced">
          {{ advanced ? $t('highPerformance.recording.collapse') : $t('highPerformance.recording.advanced') }}
        </el-button>
      </el-form-item>

      <template v-if="advanced">
        <el-form-item :label="$t('highPerformance.recording.bitrate')">
          <el-input-number
            v-model="bitrateMbps"
            :max="20"
            :min="0.2"
            :step="0.5"
            controls-position="right"
            style="width: 140px"
          />
          <span class="rec-hint">{{ $t('highPerformance.recording.bitrateHint', { mb: mbPerMinute }) }}</span>
        </el-form-item>
        <el-form-item :label="$t('highPerformance.recording.segmentSeconds')">
          <el-input-number
            v-model="form.segmentSeconds"
            :max="180"
            :min="30"
            :step="30"
            controls-position="right"
            style="width: 140px"
          />
          <span class="rec-hint">{{ $t('highPerformance.recording.segmentHint') }}</span>
        </el-form-item>
        <el-form-item :label="$t('highPerformance.recording.maxParts')">
          <el-input-number
            v-model="form.maxParts"
            :max="200"
            :min="1"
            :step="5"
            controls-position="right"
            style="width: 140px"
          />
          <span class="rec-hint">{{ $t('highPerformance.recording.maxPartsHint') }}</span>
        </el-form-item>
      </template>

      <el-form-item>
        <el-button :loading="saving" type="primary" @click="save">
          {{ $t('highPerformance.save') }}
        </el-button>
        <span class="rec-hint">{{ $t('highPerformance.recording.takeEffect') }}</span>
      </el-form-item>
    </el-form>
  </el-card>
</template>

<style scoped>
.rec-card {
  margin-bottom: 16px;
}
.rec-card-head {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 16px;
}
.rec-card-title {
  font-size: 15px;
  font-weight: 600;
}
.rec-card-desc,
.rec-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.rec-hint {
  margin-left: 12px;
}
</style>
