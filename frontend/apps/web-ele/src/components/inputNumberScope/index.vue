<script setup lang="ts">
import { useAttrs } from 'vue';

const props = withDefaults(
  defineProps<{
    modelValue?: [number | null, number | null] | null;
    min?: number;
    max?: number;
    step?: number;
    controls?: boolean;
    controlsPosition?: 'right' | '';
    placeholderMin?: string;
    placeholderMax?: string;
  }>(),
  {
    modelValue: null,
    min: 1,
    max: 99999999,
    step: 1,
    controls: true,
    controlsPosition: undefined,
    placeholderMin: '最小值',
    placeholderMax: '最大值',
  },
);

const emit = defineEmits<{
  'update:modelValue': [value: [number | null, number | null] | null];
}>();

const attrs = useAttrs();

function handleMinChange(v: number | null) {
  const [, curMax] = props.modelValue ?? [null, null];
  emit('update:modelValue', [v, curMax]);
}

function handleMaxChange(v: number | null) {
  const [curMin] = props.modelValue ?? [null, null];
  emit('update:modelValue', [curMin, v]);
}
</script>

<template>
  <div class="input-number-scope">
    <div class="flex items-center gap-2 w-full">
      <el-input-number
        v-bind="attrs"
        :model-value="modelValue?.[0] ?? null"
        :min="min"
        :max="max"
        :step="step"
        :controls="controls"
        :controls-position="controlsPosition"
        :placeholder="placeholderMin"
        class="flex-1"
        @update:model-value="handleMinChange"
      >
        <template v-for="(_, name) in $slots" :key="name" #[name]="slotData">
          <slot :name="name" v-bind="slotData || {}" />
        </template>
      </el-input-number>
      <span class="text-gray-400">—</span>
      <el-input-number
        v-bind="attrs"
        :model-value="modelValue?.[1] ?? null"
        :min="min"
        :max="max"
        :step="step"
        :controls="controls"
        :controls-position="controlsPosition"
        :placeholder="placeholderMax"
        class="flex-1"
        @update:model-value="handleMaxChange"
      >
        <template v-for="(_, name) in $slots" :key="name" #[name]="slotData">
          <slot :name="name" v-bind="slotData || {}" />
        </template>
      </el-input-number>
    </div>
  </div>
</template>

<style scoped>
.input-number-scope {
  width: 100%;
}
.input-number-scope :deep(.el-input-number) {
  width: 100%;
}
</style>
