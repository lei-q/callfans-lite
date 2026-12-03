import type { Ref } from 'vue';

import { socialClient } from '#/api/request';

import { getDynamicFormDetailApi } from '#/api/core/task';

import { type FormTemplateItem } from './formTemplateHelper';

export type DynamicFormColumnCtx = {
  dictInfo: Record<string, any>;
  submitData: Ref<Record<string, any>>;
  t: (key: string) => string;
};

/** ElInputNumber 仅接受 number | null，动态表单接口常返回字符串 */
export function normalizeElInputNumberValue(value: unknown): number | null {
  if (value == null || value === '') return null;
  if (typeof value === 'number' && Number.isFinite(value)) return value;
  const n = Number(value);
  return Number.isFinite(n) ? n : null;
}

export function formatDynamicFormFieldValue(value: unknown, fieldType?: string) {
  if (!Array.isArray(value)) {
    if (fieldType === 'inputNumber' || fieldType === 'variableNumber') {
      return normalizeElInputNumberValue(value);
    }
    return value;
  }
  if (fieldType === 'textarea') return value.join('\n');
  if (fieldType === 'input') return value.join(',');
  return value;
}

async function fetchDataFromApi(el: any, url: string, data: Record<string, string>) {
  const method = String(el.httpMethods?.trim() || 'get').toLowerCase();
  return socialClient.request(url, {
    ...(method === 'get' ? { params: data } : { data }),
    method: method === 'get' ? 'GET' : 'POST',
  });
}

export async function formatDynamicFormColumns(
  data: { form?: any[] } | undefined,
  ctx: DynamicFormColumnCtx,
): Promise<any[]> {
  const list = data?.form || [];
  const { dictInfo, submitData, t } = ctx;

  try {
    for (const el of list) {
      const labelFromApi =
        el.label ?? el.title ?? el.columnTitle ?? el.columnLabel ?? el.name ?? el.fieldLabel;
      const trimmed = labelFromApi !== undefined && labelFromApi !== null ? String(labelFromApi).trim() : '';
      el.label = trimmed || String(el.prop ?? '');

      if (typeof el.type === 'string') {
        const low = el.type.trim().toLowerCase();
        if (low === 'digit' || low === 'number' || low === 'inputnumber') {
          el.type = 'inputNumber';
        } else if (low === 'variablenumber') {
          el.type = 'variableNumber';
        } else {
          el.type = el.type.trim();
        }
      } else if (el.type == null || el.type === '') {
        el.type = 'input';
      }

      const rules: any[] = [];

      const safeT = (key: string, fallbackEn: string) => {
        const v = t(key);
        return v && v !== key ? v : fallbackEn;
      };

      if (el.required) {
        const prefix = ['input', 'inputNumber', 'variableNumber'].includes(el.type)
          ? safeT('common.pleaseInput', 'Please enter')
          : safeT('common.pleaseSelect', 'Please select');
        if (el.type === 'variableNumber') {
          rules.push({
            validator: (_rule: unknown, _value: unknown, callback: (e?: Error) => void) => {
              const sd = submitData.value;
              const mode = sd[`${el.prop}_mode`] || 'fixed';
              const isEmpty = (val: unknown) => [undefined, null, ''].includes(val as any);
              if (mode === 'fixed') {
                if (isEmpty(sd[el.prop])) {
                  callback(new Error(`${prefix}${el.label}`));
                } else {
                  callback();
                }
                return;
              }
              if (mode === 'range') {
                const min = sd[`${el.prop}_min`];
                const max = sd[`${el.prop}_max`];
                if (isEmpty(min) || isEmpty(max)) {
                  callback(new Error(`${prefix}${el.label}`));
                  return;
                }
                if (Number(min) > Number(max)) {
                  callback(new Error(safeT('taskForm.dynamic.minLessThanMax', 'Minimum must be less than maximum')));
                  return;
                }
                callback();
                return;
              }
              if (mode === 'increment') {
                const initial = sd[`${el.prop}_initial`];
                const step = sd[`${el.prop}_step`];
                if (isEmpty(initial) || isEmpty(step)) {
                  callback(new Error(`${prefix}${el.label}`));
                  return;
                }
                if (Number(step) <= 0) {
                  callback(new Error(safeT('taskForm.dynamic.stepMustPositive', 'Step must be greater than 0')));
                  return;
                }
                callback();
                return;
              }
              callback();
            },
          });
        } else {
          rules.push({
            message: `${prefix}${el.label}`,
            required: true,
          });
        }
      }

      if (el.regex) {
        rules.push({
          validator: (_rule: unknown, value: unknown, callback: (e?: Error) => void) => {
            const regex = new RegExp(String(el.regex).trim().replace(/d/g, '\\d'));
            if (regex.test(String(value ?? ''))) {
              callback();
            } else {
              callback(new Error(safeT('taskForm.dynamic.contentFormatError', 'Invalid format')));
            }
          },
        });
      }

      if (el.type === 'select') {
        let options = el.options || [];
        if (el.dataSources === 1) {
          options = dictInfo[el.dicKey.trim()]?.children || [];
        } else if (el.dataSources === 2) {
          try {
            let url = '';
            const payload: Record<string, string> = {};
            if (el.httpUrl && el.httpUrl.trim().length) {
              const query = el.httpUrl.trim().split('?');
              url = query[0] || '';
              if (query[1]) {
                  query[1].split('&').forEach((pair: string) => {
                  const [key, value] = pair.split('=');
                  if (key && value) {
                    try {
                      payload[key] = decodeURIComponent(value);
                    } catch {
                      payload[key] = value;
                    }
                  } else if (key) {
                    payload[key] = '';
                  }
                });
              }
            }
            const response = await fetchDataFromApi(el, url, payload);
            let tempTree = el.returnDataFormat.trim().split('.');
            let res: any = response;
            for (const element of tempTree) {
              res = res?.[element];
            }
            options = res || [];
          } catch (error) {
            console.error(
              '[formatDynamicFormColumns] select http failed:',
              error,
            );
            options = [];
          }
        }
        el.labelKey = el.labelKey || 'content';
        el.valueKey = el.valueKey || 'name';
        el.options = options || [];
      } else if (el.type === 'textarea') {
        el.autoSize = {
          maxRows: el.maxRows,
          minRows: el.minRows,
        };
        rules.push({
          validator: (_rule: unknown, value: unknown, callback: (e?: Error) => void) => {
            const str = Array.isArray(value) ? value.join('\n') : String(value ?? '');
            if (el.required) {
              if (!str.length) {
                callback(new Error(`${safeT('common.pleaseInput', 'Please enter')}${el.label}`));
              } else if (el.maxLength && str.length > el.maxLength) {
                callback(new Error(safeT('taskForm.dynamic.textExceedsMaxLength', 'Exceeds maximum length')));
              } else {
                callback();
              }
            } else {
              callback();
            }
          },
        });
      }

      el.rules = rules;
      delete el.disabled;
    }
  } catch (error) {
    console.error('[formatDynamicFormColumns] failed:', error);
  }

  return list;
}

export async function fetchDynamicFormDetail(programId: number | string, ctx: DynamicFormColumnCtx) {
  try {
    const res: any = await getDynamicFormDetailApi(programId);
    const body = res?.data ?? res;
    const cols = await formatDynamicFormColumns(body, ctx);
    const formTemplate = Array.isArray(body?.formTemplate)
      ? body.formTemplate
      : [];
    return {
      columns: [...cols],
      formTemplate,
    };
  } catch (error) {
    console.error('[fetchDynamicFormDetail] failed:', error);
    return {
      columns: [],
      formTemplate: [],
    };
  }
}

export async function fetchDynamicFormColumns(programId: number | string, ctx: DynamicFormColumnCtx) {
  const detail = await fetchDynamicFormDetail(programId, ctx);
  return detail.columns;
}

export type { FormTemplateItem };
