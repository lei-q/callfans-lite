import { reactive } from 'vue';

import type {
  DeviceRange,
  EventFormData,
  ExecuteCycle,
  FrequencyOption,
} from '../types/event-form';

import { DEFAULT_FORM_DATA } from '../constants/event-form-defaults';

export function useEventFormData() {
  const formData = reactive<EventFormData>({ ...DEFAULT_FORM_DATA });

  function resetForm() {
    Object.assign(formData, { ...DEFAULT_FORM_DATA });
  }

  function initFromDialogData(data: Partial<EventFormData>) {
    Object.assign(formData, data);
  }

  function getSubmitData(): EventFormData {
    const raw = { ...formData };
    // Clean conditional fields
    if (raw.deviceRange !== 'custom') {
      raw.customFilterValue = null;
    }
    if (raw.operationFrequency !== 'CUSTOM') {
      raw.customOperationFrequency = null;
    }
    if (raw.executeCycle !== 'customTime') {
      raw.executeTimeRange = null;
    }
    return JSON.parse(JSON.stringify(raw)) as EventFormData;
  }

  function handleDeviceRangeChange(value: DeviceRange) {
    formData.deviceRange = value;
    if (value !== 'custom') {
      formData.customFilterValue = null;
    }
  }

  function handleFrequencyOptionChange(value: FrequencyOption) {
    formData.operationFrequency = value;
    if (value !== 'CUSTOM') {
      formData.customOperationFrequency = null;
    }
  }

  function handleExecuteCycleChange(value: ExecuteCycle | undefined) {
    formData.executeCycle = value;
    if (value !== 'customTime') {
      formData.executeTimeRange = null;
    }
  }

  return {
    formData,
    resetForm,
    initFromDialogData,
    getSubmitData,
    handleDeviceRangeChange,
    handleFrequencyOptionChange,
    handleExecuteCycleChange,
  };
}
