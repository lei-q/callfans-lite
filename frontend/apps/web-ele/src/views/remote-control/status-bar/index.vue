<script setup lang="ts">
import { useRemoteControlI18n } from '../i18n';

defineOptions({ name: 'StatusBar' });

const { t } = useRemoteControlI18n();

defineProps<{
  notice?: string;
}>();
</script>

<template>
  <div class="status-bar">
    <!-- <span v-if="notice" class="status-bar__notice">
      {{ notice }}
    </span> -->
    <span class="status-bar__notice">
      {{ t('noticeIdle') }}
    </span>
  </div>
</template>

<style scoped>
.status-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 12px;
  padding: 12px 24px;
  border-bottom: 1px solid #e8edf4;
  background: #f8fafd;
  font-size: 14px;
}

.status-bar__notice {
  font-size: 12px;
  color: #8b95a7;
}
</style>
