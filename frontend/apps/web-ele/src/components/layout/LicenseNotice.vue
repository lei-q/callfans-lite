<script lang="ts" setup>
import { computed, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { useLicenseStore } from '#/store/license';

defineOptions({ name: 'LicenseNotice' });

const licenseStore = useLicenseStore();
const visible = ref(true);

const show = computed(
  () => visible.value && licenseStore.licenseState === 'NEAR_EXPIRE',
);

const message = computed(() =>
  $t('common.licenseNearExpireTip', {
    date: licenseStore.licenseExpireDate,
  }),
);

watch(
  () => licenseStore.licenseState,
  (state) => {
    if (state === 'NEAR_EXPIRE') {
      visible.value = true;
    }
  },
);
</script>

<template>
  <el-alert
    v-if="show"
    class="license-tips"
    closable
    show-icon
    :title="message"
    type="warning"
  />
</template>

<style scoped>
.license-tips {
  position: fixed;
  top: 0;
  right: 0;
  left: 0;
  z-index: 99999;
  border-radius: 0;
}
</style>
