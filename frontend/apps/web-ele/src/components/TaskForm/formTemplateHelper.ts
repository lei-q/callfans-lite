export const FORM_TEMPLATE_PROP = 'formTemplateId';
export type FormTemplateItem = Record<string, any> & {
  id: string;
  templateName: string;
};

type FormatFieldValue = (value: unknown, fieldType?: string) => unknown;

function resolveColumnValueType(col: Record<string, any>) {
  if (col.type === 'inputNumber' || col.type === 'variableNumber') {
    return col.type;
  }
  if (col.type === 'input' && col.isNum) {
    return 'inputNumber';
  }
  return col.type;
}

export function buildFormTemplateColumn(
  templates: FormTemplateItem[],
  t: (key: string) => string,
) {
  if (!templates.length) {
    return null;
  }
  return {
    type: 'select',
    label: t('taskForm.dataTemplate'),
    prop: FORM_TEMPLATE_PROP,
    placeholder: t('taskForm.pleaseSelectDataTemplate'),
    options: templates.map((item) => ({
      label: item.templateName,
      value: item.id,
    })),
    labelKey: 'label',
    valueKey: 'value',
    show: true,
  };
}

function getColumnResetValue(
  col: Record<string, any>,
  formatValue: FormatFieldValue,
  ignoreDefault = false,
): unknown {
  const valueType = resolveColumnValueType(col);
  if (
    !ignoreDefault &&
    col.defaultValue != null &&
    col.defaultValue !== ''
  ) {
    return formatValue(col.defaultValue, valueType);
  }
  if (valueType === 'inputNumber' || valueType === 'variableNumber') {
    return null;
  }
  if (col.type === 'input' || col.type === 'textarea') {
    return '';
  }
  return undefined;
}

export function clearFormTemplateFromSubmitData(
  dynamicColumns: Record<string, any>[],
  submitData: Record<string, any>,
  formatValue: FormatFieldValue,
) {
  dynamicColumns.forEach((col) => {
    const prop = col.prop;
    if (!prop || prop === FORM_TEMPLATE_PROP) {
      return;
    }

    const valueType = resolveColumnValueType(col);
    const resetValue = getColumnResetValue(col, formatValue, false);
    if (['uploadFile', 'uploadImg', 'uploadVideo'].includes(col.type)) {
      submitData[prop] = resetValue ?? [];
    } else {
      submitData[prop] = resetValue;
    }

    if (col.type === 'variableNumber') {
      submitData[`${prop}_mode`] = 'fixed';
      submitData[`${prop}_min`] = formatValue(col.min, 'inputNumber');
      submitData[`${prop}_max`] = formatValue(col.max, 'inputNumber');
      submitData[`${prop}_initial`] = formatValue(col.min, 'inputNumber');
      submitData[`${prop}_step`] = formatValue(col.step, 'inputNumber');
    }
  });
}

export function applyFormTemplateToSubmitData(
  template: FormTemplateItem | undefined,
  dynamicColumns: Record<string, any>[],
  submitData: Record<string, any>,
  formatValue: FormatFieldValue,
) {
  if (!template) {
    return;
  }

  dynamicColumns.forEach((col) => {
    const prop = col.prop;
    if (!prop || prop === FORM_TEMPLATE_PROP) {
      return;
    }

    const valueType = resolveColumnValueType(col);

    if (Object.prototype.hasOwnProperty.call(template, prop)) {
      submitData[prop] = formatValue(template[prop], valueType);
    } else {
      submitData[prop] = getColumnResetValue(col, formatValue, true);
    }

    if (col.type === 'variableNumber') {
      const modeKey = `${prop}_mode`;
      if (Object.prototype.hasOwnProperty.call(template, modeKey)) {
        submitData[modeKey] = template[modeKey];
      } else {
        submitData[modeKey] = 'fixed';
      }
      const subFieldMap: Record<string, string> = {
        [`${prop}_min`]: 'min',
        [`${prop}_max`]: 'max',
        [`${prop}_initial`]: 'min',
        [`${prop}_step`]: 'step',
      };
      Object.entries(subFieldMap).forEach(([key, colKey]) => {
        if (Object.prototype.hasOwnProperty.call(template, key)) {
          submitData[key] = formatValue(template[key], 'inputNumber');
        } else {
          submitData[key] = formatValue(col[colKey], 'inputNumber');
        }
      });
    }
  });
}
