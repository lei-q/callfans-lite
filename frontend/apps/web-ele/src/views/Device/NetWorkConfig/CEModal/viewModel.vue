<script lang="ts" setup>
import { ref } from 'vue';

import { $t } from '@vben/locales';

const visible = ref(false);
const submitData = ref<Record<string, any>>({});

const columns = [
  { label: $t('netWorkConfig.ip'), prop: 'ip' },
  { label: $t('netWorkConfig.area'), prop: 'area' },
  { label: $t('netWorkConfig.nodeIp'), prop: 'phones' },
  { label: $t('netWorkConfig.protocol'), prop: 'agreement' },
  { label: $t('netWorkConfig.link'), prop: 'networkLink' },
  { label: $t('netWorkConfig.expirationTime'), prop: 'expirationTime' },
  { label: $t('netWorkConfig.remark'), prop: 'remark' },
];

function cancelFn() {
  visible.value = false;
}

function open(row: Record<string, any>) {
  submitData.value = { ...row };
  visible.value = true;
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('netWorkConfig.detail')"
    width="700px"
    :close-on-click-modal="false"
    destroy-on-close
  >
    <ul>
      <li v-for="item in columns" :key="item.prop" class="flex-list">
        <div class="label">{{ item.label }}：</div>
        <div class="value" :class="{ grid: item.prop === 'phones' }">
          <template v-if="item.prop === 'phones'">
            <el-tag v-for="child in submitData.phones || []" :key="child.assId">
              {{ child.phoneIp }}
            </el-tag>
          </template>
          <template v-else>
            {{ submitData[item.prop] || '-' }}
          </template>
        </div>
      </li>
    </ul>
    <template #footer>
      <el-button @click="cancelFn">{{ $t('common.close') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.flex-list {
  display: grid;
  grid-template-columns: 140px 1fr;
  margin-bottom: 20px;
  line-height: 1.5;
}

.label {
  color: var(--el-text-color-primary);
  text-align: right;
}

.value {
  overflow-wrap: anywhere;
}

.grid {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 8px;
}
</style>
