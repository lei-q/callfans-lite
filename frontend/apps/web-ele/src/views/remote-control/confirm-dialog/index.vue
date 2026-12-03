<script setup lang="ts">
import type { PendingAction } from '#/store';

import { computed } from 'vue';

import { useRemoteControlI18n } from '../i18n';

defineOptions({ name: 'ConfirmDialog' });

const { t } = useRemoteControlI18n();

const props = defineProps<{
  visible: boolean;
  pending: PendingAction | null;
}>();

const emit = defineEmits<{
  confirm: [];
  cancel: [];
  closed: [];
}>();

const dialogVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => {
    if (!value) emit('cancel');
  },
});
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    width="360px"
    align-center
    :show-close="false"
    :close-on-click-modal="false"
    class="confirm-dialog"
    @closed="emit('closed')"
  >
    <template #header>
      <div class="confirm-dialog__head">
        <span class="confirm-dialog__icon">!</span>
        <h2 class="confirm-dialog__title">{{ t('confirmTitle') }}</h2>
      </div>
    </template>
    <p class="confirm-dialog__desc">
      {{ t('confirmDesc', { name: pending?.name ?? '', scope: pending?.scope ?? '' }) }}
    </p>
    <template #footer>
      <el-button @click="emit('cancel')">{{ t('cancel') }}</el-button>
      <el-button type="primary" @click="emit('confirm')">
        {{ t('confirmExecute') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.confirm-dialog__head {
  display: flex;
  align-items: center;
  gap: 12px;
}

.confirm-dialog__icon {
  display: grid;
  width: 44px;
  height: 44px;
  flex-shrink: 0;
  place-items: center;
  border-radius: 12px;
  background: #edf6ff;
  font-size: 20px;
  font-weight: 700;
  color: #287de7;
}

.confirm-dialog__title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
}

.confirm-dialog__desc {
  margin: 12px 0 0;
  font-size: 14px;
  line-height: 1.6;
  color: #647086;
}
</style>
