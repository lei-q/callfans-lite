<script setup lang="ts">
import type { RemoteControlAction } from '#/store';

import { computed } from 'vue';

import { eventKinds } from '#/store';

import { useRemoteControlI18n } from '../i18n';

defineOptions({ name: 'GenericEvents' });

const { t, kindLabel } = useRemoteControlI18n();

const props = defineProps<{
  kind: RemoteControlAction;
  range: string;
  comment: string;
  targetUrl: string;
  keyword: string;
  loading: boolean;
  disabled: boolean;
}>();

const emit = defineEmits<{
  'update:kind': [value: RemoteControlAction];
  'update:range': [value: string];
  'update:comment': [value: string];
  'update:targetUrl': [value: string];
  'update:keyword': [value: string];
  execute: [];
}>();

/** 需要内容文本的动作（仅 COMMENT） */
const isContentKind = computed(() => props.kind === 'COMMENT');

/** 需要设备数量的动作（非 COMMENT） */
const isRangeKind = computed(() => !isContentKind.value);

/** 预计影响设备数（示例） */
const hint = computed(() => {
  if (isRangeKind.value) {
    const value = Number(props.range);
    const valid = value > 0 && value <= 1000;
    return {
      valid,
      text: valid ? t('hintValid') : t('hintInvalid'),
    };
  }
  return null;
});

/** 执行按钮文案 */
const buttonText = computed(() => {
  return t('executeGenericButton', { kind: kindLabel(props.kind) });
});
</script>

<template>
  <section class="generic-events">
    <p class="generic-events__eyebrow">{{ t('genericEyebrow') }}</p>
    <h2 class="generic-events__title">{{ t('genericTitle') }}</h2>

    <!-- 事件类型选择 -->
    <div
      class="generic-events__kinds"
      :style="{
        gridTemplateColumns: `repeat(${eventKinds.length}, 1fr)`,
      }"
    >
      <button
        v-for="item in eventKinds"
        :key="item.name"
        type="button"
        class="generic-events__kind"
        :class="{
          'generic-events__kind--active': kind === item.name,
        }"
        @click="emit('update:kind', item.name)"
      >
        <span class="generic-events__kind-icon">{{ item.icon }}</span>
        {{ kindLabel(item.name) }}
      </button>
    </div>

    <!-- 范围值 / 设备数量 -->
    <div v-if="isRangeKind" class="generic-events__field">
      <label class="generic-events__field-label">
        {{ t('quantityLabel') }}
      </label>
      <div class="generic-events__range">
        <el-input
          :model-value="range"
          class="generic-events__range-input"
          @update:model-value="emit('update:range', $event)"
        />
        <span class="generic-events__range-unit">
          {{ t('personUnit') }}
        </span>
      </div>
      <!-- <p
        v-if="hint"
        class="generic-events__hint"
        :class="
          hint.valid
            ? 'generic-events__hint--ok'
            : 'generic-events__hint--error'
        "
      >
        {{ hint.text }}
      </p> -->
    </div>

    <!-- 评论/内容 -->
    <div v-else-if="isContentKind" class="generic-events__field">
      <label class="generic-events__field-label">{{ t('commentLabel') }}</label>
      <el-input
        :model-value="comment"
        type="textarea"
        :rows="4"
        maxlength="50"
        show-word-limit
        :placeholder="t('commentPlaceholder')"
        class="generic-events__comment"
        @update:model-value="emit('update:comment', $event)"
      />

      <!-- 评论变量（contentVars：target_url / key_word，设计 §2.2） -->
      <!-- <div class="generic-events__vars">
        <div class="generic-events__var">
          <label class="generic-events__field-label">
            {{ t('targetUrlLabel') }}
          </label>
          <el-input
            :model-value="targetUrl"
            :placeholder="t('targetUrlPlaceholder')"
            class="generic-events__var-input"
            @update:model-value="emit('update:targetUrl', $event)"
          />
        </div>
        <div class="generic-events__var">
          <label class="generic-events__field-label">
            {{ t('keywordLabel') }}
          </label>
          <el-input
            :model-value="keyword"
            :placeholder="t('keywordPlaceholder')"
            class="generic-events__var-input"
            @update:model-value="emit('update:keyword', $event)"
          />
        </div>
      </div> -->
    </div>

    <!-- 执行按钮 -->
    <el-button
      type="primary"
      class="generic-events__execute"
      :loading="loading"
      :disabled="disabled"
      @click="emit('execute')"
    >
      {{ buttonText }}
    </el-button>
  </section>
</template>

<style scoped>
.generic-events {
  padding: 20px;
  border-radius: 16px;
  background: #f6f8fb;
}

.generic-events__eyebrow {
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.14em;
  color: #e38a12;
}

.generic-events__title {
  margin-top: 4px;
  font-size: 20px;
  font-weight: 600;
}

.generic-events__kinds {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 4px;
  margin-top: 20px;
  padding: 4px;
  border-radius: 8px;
  background: #e8edf4;
}

@media (max-width: 640px) {
  .generic-events__kinds {
    grid-template-columns: repeat(3, 1fr);
  }
}

.generic-events__kind {
  padding: 8px 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  font-size: 12px;
  color: #748096;
  cursor: pointer;
}

.generic-events__kind--active {
  background: #fff;
  font-weight: 500;
  color: #287de7;
  box-shadow: 0 1px 2px rgb(0 0 0 / 8%);
}

.generic-events__kind-icon {
  display: block;
  margin-bottom: 2px;
  font-size: 14px;
}

.generic-events__field {
  margin-top: 20px;
}

.generic-events__field-label {
  display: block;
  font-size: 12px;
  font-weight: 500;
  color: #5e6a7e;
}

.generic-events__range {
  display: flex;
  margin-top: 8px;
  overflow: hidden;
  border: 1px solid #dbe2eb;
  border-radius: 8px;
  background: #fff;
}

.generic-events__range-input {
  flex: 1;
  min-width: 0;
}

.generic-events__range-input :deep(.el-input__wrapper) {
  height: 44px;
  padding: 0 12px;
  box-shadow: none;
}

.generic-events__range-input :deep(.el-input__inner) {
  font-size: 18px;
  font-weight: 600;
}

.generic-events__range-unit {
  display: grid;
  width: 48px;
  place-items: center;
  border-left: 1px solid #dbe2eb;
  font-size: 12px;
  color: #8b95a7;
}

.generic-events__hint {
  margin-top: 8px;
  font-size: 12px;
}

.generic-events__hint--ok {
  color: #21a65e;
}

.generic-events__hint--error {
  color: #e55b5b;
}

.generic-events__comment {
  margin-top: 8px;
}

.generic-events__comment :deep(.el-textarea__inner) {
  font-size: 14px;
}

.generic-events__vars {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
  margin-top: 16px;
}

@media (max-width: 640px) {
  .generic-events__vars {
    grid-template-columns: 1fr;
  }
}

.generic-events__var-input {
  margin-top: 8px;
}

.generic-events__var-input :deep(.el-input__wrapper) {
  height: 36px;
}

.generic-events__var-input :deep(.el-input__inner) {
  font-size: 13px;
}

.generic-events__execute {
  width: 100%;
  margin-top: 24px;
  height: 42px;
  font-size: 14px;
  font-weight: 600;
  border-radius: 8px;
}

.generic-events__execute.is-disabled {
  --el-button-bg-color: #a8cbed;
  --el-button-border-color: #a8cbed;
  color: #fff;
}
</style>
