<script lang="ts" setup>
import { computed, ref, watch } from 'vue';
import { $t } from '@vben/locales';
import { storeToRefs } from 'pinia';

import { useVbenForm } from '#/adapter/form';
import { useDispatchTaskStore } from '#/store';

import type { CustomFilterDevice } from '../types/event-form';

const emit = defineEmits<{ 'open-device-filter': [] }>();

const props = withDefaults(defineProps<{ disabled?: boolean }>(), {
  disabled: false,
});

const dispatchStore = useDispatchTaskStore();
const { standbyDevicesTotal } = storeToRefs(dispatchStore);

/** 设备数量上限：优先取 API 返回的 total，未加载时回退到 100 */
const maxDevices = computed(() => standbyDevicesTotal.value || 100);

const [Form, formApi] = useVbenForm({
  schema: [
    {
      component: 'Input',
      fieldName: 'devices',
      label: $t('dispatchCenter.eventForm.customFilter'),
      defaultValue: [],
    },
    {
      component: 'Slider',
      fieldName: 'totalDevices',
      label: $t('dispatchCenter.eventForm.executeCount'),
      defaultValue: 1,
      componentProps: {
        min: 1,
        max: 100,
        step: 1,
        size: 'small',
        'format-tooltip': (v: number) =>
          `${v} ${$t('dispatchCenter.devicePool.unit')}`,
      },
      dependencies: {
        // 选中自定义设备后 totalDevices 变为只读
        disabled(values) {
          return props.disabled || (values.devices as any[])?.length > 0;
        },
        triggerFields: ['devices'],
      },
    },
  ],
  showDefaultActions: false,
});

// 设备总数加载后，动态更新 Slider 上限
watch(
  maxDevices,
  (newMax) => {
    formApi.updateSchema([
      {
        fieldName: 'totalDevices',
        componentProps: { max: Math.max(newMax || 100, 2) },
      },
    ]);
  },
  { immediate: true },
);

/** 同步 totalDevices 为已选设备数量 */
function syncDeviceCount(devices: any[]) {
  if (devices.length > 0) {
    formApi.setValues({ totalDevices: devices.length }, false);
  }
}

async function validate(): Promise<boolean> {
  const { valid } = await formApi.validate();
  return valid;
}
async function getValues() {
  const { devices, totalDevices } = await formApi.getValues();
  const rawDevices = (devices || []) as CustomFilterDevice[];
  // 提交时仅保留后端需要的 deviceId / deviceIp，剔除 accountName 等 UI 专用字段
  return {
    devices: rawDevices.map((d) => ({
      deviceId: d.deviceId,
      deviceIp: d.deviceIp,
    })),
    totalDevices,
  };
}
async function reset() {
  await formApi.resetForm();
}
function setValues(d: Record<string, any>) {
  // 归一化 devices 为 CustomFilterDevice 格式 {deviceId, deviceIp, accountName}
  const raw = (d.devices || []) as any[];
  const devices =
    raw.length > 0
      ? raw.map((dev: any) => ({
          deviceId: dev.deviceId || dev.id || '',
          deviceIp: dev.deviceIp || dev.name || dev.ip || '',
          accountName: dev.accountName || '',
        }))
      : [];

  formApi.setValues(
    {
      devices,
      totalDevices: d.totalDevices ?? 1,
    },
    false,
  );
}
defineExpose({ validate, getValues, reset, setValues, syncDeviceCount });
</script>

<template>
  <Form>
    <template #devices="{ modelValue, 'onUpdate:modelValue': onUpdate }">
      <div class="device-filter-field">
        <el-button v-if="!props.disabled"
          class="mb-2"
          @click="emit('open-device-filter', modelValue)"
        >
          {{ $t('dispatchCenter.eventForm.selectDevice') }}
        </el-button>
        <div v-if="modelValue?.length" class="flex flex-wrap gap-1.5">
          <el-tag
            v-for="d in modelValue"
            :key="d.deviceId"
            :closable="!props.disabled"
            size="small"
            @close="
              () => {
                const next = modelValue.filter(
                  (t: CustomFilterDevice) => t.deviceId !== d.deviceId,
                );
                onUpdate(next);
                syncDeviceCount(next);
              }
            "
          >
            {{ d.deviceIp
            }}<span
              v-if="d.accountName"
              class="ml-0.5 text-xs text-gray-400"
              >({{ d.accountName }})</span
            >
          </el-tag>
        </div>
      </div>
    </template>
  </Form>
</template>
