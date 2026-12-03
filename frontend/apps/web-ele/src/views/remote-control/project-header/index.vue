<script setup lang="ts">
import { computed } from 'vue';

import { useRemoteControlI18n } from '../i18n';

defineOptions({ name: 'ProjectHeader' });

const { t } = useRemoteControlI18n();

const props = defineProps<{
  projectId: string;
  projectName: string;
  projectStatus: string;
  projectStatusName: string;
  onlineCount: number;
  totalDevices: number;
  idleCount: number;
  activeCount: number;
  liveRoomStatus: 'LIVE' | 'OVER' | 'UNKNOWN';
  liveRoomIsOver: boolean;
  targetWaterLevel: number;
}>();

defineEmits<{
  refresh: [];
}>();

/** 直播间状态标签类型（el-tag type） */
const liveTagType = computed(() => {
  if (props.liveRoomIsOver || props.liveRoomStatus === 'OVER') return 'warning';
  if (props.liveRoomStatus === 'LIVE') return 'success';
  return 'info';
});
</script>

<template>
  <header class="project-header">
    <div class="project-header__decor"></div>
    <div class="project-header__inner">
      <div>
        <h1 class="project-header__title">
          {{ projectName || t('loading') }}
        </h1>
        <p class="project-header__subtitle">
          {{ t('projectNo', { id: projectId }) }}
          <i>·</i>
          <span
            v-if="projectStatusName"
            size="small"
            class="project-header__status"
          >
            {{ projectStatusName }}
          </span>
        </p>
        <!-- <div v-if="liveRoomStatus" class="project-header__live">
          <el-tag size="small" :type="liveTagType">
            {{ t(liveRoomIsOver ? 'liveOver' : liveRoomStatus === 'LIVE' ? 'liveLive' : 'liveUnknown') }}
          </el-tag>
        </div> -->
      </div>

      <div class="project-header__stats">
        <div class="project-header__online">
          <p class="project-header__online-label">
            {{ t('deviceOnlineLabel') }}
          </p>
          <b>
            {{ activeCount }}
            <span class="project-header__online-total">
              {{
                t('deviceTotalSeparator', {
                  total: totalDevices.toLocaleString(),
                })
              }}
            </span>
          </b>
        </div>
        <!-- <div class="project-header__water">
          <span>{{ t('waterLevelLabel') }}</span>
          <b>
            {{ currentWaterLevel }}
            <span class="project-header__online-total">
              / {{ targetWaterLevel }}
            </span>
          </b>
        </div> -->
        <!--         <el-button
          circle
          size="small"
          class="project-header__refresh"
          title="refresh"
          @click="$emit('refresh')"
        >
          ↻
        </el-button> -->
      </div>
    </div>
  </header>
</template>

<style scoped>
.project-header {
  position: relative;
  overflow: hidden;
  padding: 24px;
  background: #152338;
  color: #fff;
}

.project-header__decor {
  position: absolute;
  top: -64px;
  right: -56px;
  width: 224px;
  height: 224px;
  border: 30px solid rgb(54 82 117 / 40%);
  border-radius: 50%;
}

.project-header__inner {
  position: relative;
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
}

.project-header__title {
  font-size: 24px;
  font-weight: 600;
  line-height: 1.3;
}

.project-header__subtitle {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  font-size: 14px;
  color: #a7bed7;
}

.project-header__status {
  margin-left: 4px;
}

.project-header__live {
  margin-top: 8px;
}

.project-header__stats {
  display: flex;
  align-items: center;
  gap: 12px;
}

.project-header__online,
.project-header__water {
  padding: 12px 16px;
  border: 1px solid rgb(255 255 255 / 10%);
  border-radius: 12px;
  background: rgb(255 255 255 / 5%);
  font-size: 14px;
}

.project-header__online-label,
.project-header__water span {
  display: block;
  font-size: 12px;
  color: #a7bed7;
}

.project-header__online b,
.project-header__water b {
  display: block;
  margin-top: 4px;
  font-size: 18px;
}

.project-header__online-total {
  font-weight: 400;
  color: #a7bed7;
}

.project-header__refresh {
  color: #a7bed7;
  background: rgb(255 255 255 / 8%);
  border-color: rgb(255 255 255 / 10%);
}
</style>
