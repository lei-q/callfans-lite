<script setup lang="ts">
import { computed, useAttrs } from 'vue';

import { formatProcessUrl } from '#/utils/asset-url';
import { $t } from '@vben/locales';

defineOptions({ inheritAttrs: false });

const props = withDefaults(
  defineProps<{
    disabled?: boolean;
    logoField?: string;
    modelValue?: any;
    options?: any[];
    placeholder?: string;
    allowClear?: boolean;
    filterable?: boolean;
  }>(),
  {
    disabled: false,
    allowClear: false,
    filterable: false,
    logoField: 'logoPath',
    modelValue: undefined,
    options: () => [],
    placeholder: $t('common.pleaseSelect'),
  },
);

const emit = defineEmits<{
  'update:modelValue': [value: any];
}>();

const attrs = useAttrs();

function getLogoUrl(item: any): string | undefined {
  const path = item?.[props.logoField];
  return path ? formatProcessUrl(path) : undefined;
}

const selectedItem = computed(() =>
  props.options?.find((o) => (o.id ?? o.value) === props.modelValue),
);
</script>

<template>
  <el-select
    v-bind="attrs"
    :model-value="modelValue"
    :placeholder="placeholder"
    :disabled="disabled"
    :clearable="allowClear"
    :filterable="filterable"
    class="w-full"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <template v-if="selectedItem" #prefix>
      <img
        v-if="getLogoUrl(selectedItem)"
        :src="getLogoUrl(selectedItem)"
        class="mr-1 h-5 w-5 rounded object-cover"
        @error="($event.target as HTMLImageElement).style.display = 'none'"
      />
    </template>
    <el-option
      v-for="item in options"
      :key="item.id ?? item.value"
      :label="item.applicationName ?? item.label"
      :value="item.id ?? item.value"
      :disabled="item.disabled"
    >
      <div class="flex items-center gap-2">
        <img
          v-if="getLogoUrl(item)"
          :src="getLogoUrl(item)"
          class="h-5 w-5 rounded object-cover"
          @error="($event.target as HTMLImageElement).style.display = 'none'"
        />
        <span>{{ item.applicationName ?? item.label }}</span>
      </div>
    </el-option>
  </el-select>
</template>
