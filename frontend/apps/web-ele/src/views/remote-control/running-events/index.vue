<script setup lang="ts">
import type { RunningEvent } from '#/store';
import { computed } from 'vue';
import { useRemoteControlI18n } from '../i18n';

defineOptions({ name: 'RunningEvents' });

const { t } = useRemoteControlI18n();

const props = defineProps<{
  events: RunningEvent[];
}>();

function percent(event: RunningEvent): number {
  if (event.total <= 0) return 0;
  return Math.round((event.successCount / event.total) * 100);
}

const activeEvents = computed(() =>
  props.events.filter((e) => percent(e) < 100),
);
</script>

<template>
  <section v-if="activeEvents.length" class="running-events">
    <p class="running-events__header">
      {{ t('runningTitle', { count: activeEvents.length }) }}
    </p>
    <div
      v-for="(event, idx) in activeEvents"
      :key="event.id"
      class="running-events__item"
    >
      <div class="running-events__row">
        <div class="running-events__info">
          <span class="running-events__mark">{{ idx + 1 }}</span>
          <b class="running-events__title">{{ event.title }}</b>
        </div>
        <span class="running-events__percent">{{ percent(event) }}%</span>
      </div>
      <div class="running-events__track">
        <div
          class="running-events__fill"
          :style="{ width: `${percent(event)}%` }"
        />
      </div>
    </div>
  </section>
</template>

<style scoped>
.running-events {
  margin: 16px 24px 0;
  border-radius: 12px;
  border: 1px solid #b7d9ff;
  background: #f2f8ff;
  padding: 16px;
}

@media (min-width: 1024px) {
  .running-events {
    margin-left: 32px;
    margin-right: 32px;
  }
}

.running-events__header {
  margin-bottom: 12px;
  font-size: 12px;
  font-weight: 600;
  color: #287de7;
}

.running-events__item {
  border-top: 1px solid #d9eafb;
  padding: 12px 0;
}

.running-events__item:first-of-type {
  border-top: 0;
  padding-top: 0;
}

.running-events__item:last-of-type {
  padding-bottom: 0;
}

.running-events__row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.running-events__info {
  display: flex;
  align-items: center;
  gap: 12px;
}

.running-events__mark {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  border-radius: 6px;
  background: #287de7;
  font-size: 12px;
  font-weight: 700;
  color: #fff;
  flex-shrink: 0;
}

.running-events__title {
  font-size: 14px;
  font-weight: 600;
  color: #172033;
}

.running-events__percent {
  font-size: 12px;
  color: #287de7;
}

.running-events__track {
  margin-top: 8px;
  height: 6px;
  overflow: hidden;
  border-radius: 999px;
  background: #d9eafb;
}

.running-events__fill {
  height: 100%;
  border-radius: 999px;
  background: #3c8cff;
  transition: width 0.3s ease;
}
</style>
