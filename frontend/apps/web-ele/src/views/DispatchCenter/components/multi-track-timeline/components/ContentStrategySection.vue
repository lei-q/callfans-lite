<script lang="ts" setup>
import { inject, onMounted, ref, type Ref } from 'vue';
import { $t } from '@vben/locales';
import { useVbenForm } from '#/adapter/form';
import { useDictStore } from '#/store';
import type { TopicItem } from '../types/event-form';
import TopicManager from './TopicManager.vue';

const dictStore = useDictStore();

const topics = ref<TopicItem[]>([]);
const topicManagerRef = ref<InstanceType<typeof TopicManager>>();
const props = defineProps({
  eventStatus: {
    type: String,
    default: '',
  },
  projectStatus: {
    type: String,
    default: '',
  },
  eventId: {
    type: String,
    default: '',
  },
});

/** 从父组件注入时间轴锁定状态 */
const isTimelineLocked = inject<Ref<boolean>>('isTimelineLocked', ref(false));

const [Form, formApi] = useVbenForm({
  schema: [
    // {
    //   component: 'Select',
    //   fieldName: 'interactionMode',
    //   label: $t('dispatchCenter.eventForm.interactionMode'),
    //   defaultValue: 'RANDOM',
    //   componentProps: {
    //     options: [],
    //     labelKey: 'content',
    //     valueKey: 'name',
    //     disabled: isTimelineLocked,
    //   },
    // },
    {
      component: 'Slider',
      fieldName: 'interactionIntimacy',
      label: $t('dispatchCenter.eventForm.interactionIntimacy'),
      defaultValue: 30,
      componentProps: {
        min: 1,
        max: 100,
        step: 1,
        disabled: isTimelineLocked,
        size: 'small',
        'format-tooltip': (v: number) =>
          $t('dispatchCenter.eventForm.interactionDensityUnit', { v }),
      },
    },
  ],
  showDefaultActions: false,
});
async function validate(): Promise<boolean | 'editing' | 'noTopics'> {
  // 若 TopicManager 当前处于编辑态，必须先保存后才能通过校验
  if (topicManagerRef.value?.isDetailEditing) {
    return 'editing';
  }
  const { valid } = await formApi.validate();
  if (!valid) {
    return false;
  }
  // 至少需要创建一个话题
  if (topics.value.length === 0) {
    return 'noTopics';
  }
  return true;
}
async function getValues() {
  const {
    //interactionMode,
    interactionIntimacy,
  } = await formApi.getValues();
  return {
    // interactionMode,
    interactionIntimacy,
    topics: topics.value,
  };
}
async function reset() {
  await formApi.resetForm();
  topics.value = [];
  topicManagerRef.value?.reset();
}
function setValues(d: Record<string, any>) {
  formApi.setValues(
    {
      // interactionMode: d.interactionMode || 'RANDOM',
      interactionIntimacy: d?.interactionIntimacy ?? 30,
    },
    false,
  );
  if (d?.topics) topics.value = d.topics;
}
defineExpose({ validate, getValues, reset, setValues });

// onMounted(() => {
  // formApi.updateSchema([
  //   {
  //     fieldName: 'interactionMode',
  //     componentProps: { options: dictStore.getDictOptions('INTERACTION_MODE') },
  //   },
  // ]);
// });
</script>

<template>
  <div>
    <Form />
    <TopicManager
      ref="topicManagerRef"
      v-model="topics"
      :project-status="props.projectStatus"
      :event-id="props.eventId"
    />
  </div>
</template>

<style lang="scss" scoped></style>
