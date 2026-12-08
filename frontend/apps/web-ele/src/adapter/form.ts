import type {
  VbenFormSchema as FormSchema,
  VbenFormProps,
} from '@vben/common-ui';

import type { ComponentType } from './component';

import { setupVbenForm, useVbenForm as useForm, z } from '@vben/common-ui';
import { $t } from '@vben/locales';

type RuleFn = (
  value: any,
  params: any,
  ctx: Record<string, any>,
) => boolean | string;

/**
 * variableNumber 必填校验：按 mode 动态决定校验对象，而非固定校验 modelValue。
 * - fixed      → 校验 prop（modelValue）
 * - range      → 校验 prop_min / prop_max，且 min ≤ max
 * - increment  → 校验 prop_initial / prop_step，且 step > 0
 */
const variableNumberRule: RuleFn = (value, _params, ctx) => {
  const form = (ctx.form ?? {}) as Record<string, any>;
  const name = (ctx.name ?? '') as string;
  const label = (ctx.label ?? '') as string;
  const mode = form[`${name}_mode`] || 'fixed';
  const sub = (suffix: string) => form[`${name}${suffix}`];
  const isEmpty = (v: any) => v === undefined || v === null || v === '';

  if (mode === 'range') {
    if (isEmpty(sub('_min')) || isEmpty(sub('_max'))) {
      return $t('ui.formRules.required', [label]);
    }
    if (Number(sub('_min')) > Number(sub('_max'))) {
      return $t('taskForm.dynamic.minLessThanMax');
    }
    return true;
  }

  if (mode === 'increment') {
    if (isEmpty(sub('_initial')) || isEmpty(sub('_step'))) {
      return $t('ui.formRules.required', [label]);
    }
    if (Number(sub('_step')) <= 0) {
      return $t('taskForm.dynamic.stepMustPositive');
    }
    return true;
  }

  // fixed（默认）
  return isEmpty(value) ? $t('ui.formRules.required', [label]) : true;
};

const defineRules: Record<string, RuleFn> = {
  required: (value, _params, ctx) => {
    if (value === undefined || value === null || value.length === 0) {
      return $t('ui.formRules.required', [ctx.label]);
    }
    return true;
  },
  selectRequired: (value, _params, ctx) => {
    if (value === undefined || value === null) {
      return $t('ui.formRules.selectRequired', [ctx.label]);
    }
    return true;
  },
  phone: (value) => {
    if (value === undefined || value === null || value === '') {
      return true;
    }
    const normalized = String(value).replace(/[\s()-]/g, '');
    return /^\+?\d{6,20}$/.test(normalized)
      ? true
      : $t('common.phoneFormat');
  },
  variableNumber: variableNumberRule,
};

async function initSetupVbenForm() {
  setupVbenForm<ComponentType>({
    config: {
      modelPropNameMap: {
        Upload: 'fileList',
        CheckboxGroup: 'model-value',
      },
    },
    defineRules,
  });
}

const useVbenForm = useForm<ComponentType>;

export { initSetupVbenForm, useVbenForm, z };

export type VbenFormSchema = FormSchema<ComponentType>;
export type { VbenFormProps };
