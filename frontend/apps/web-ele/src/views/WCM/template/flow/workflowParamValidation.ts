/**
 * 工作流节点参数必填校验（与旧项目 GraphConfigContainer.validateRequiredFields 一致）
 * 注意：单选/下拉的 value 可能为 0，不能用 !param.value 判断
 */

export function isEmptyJsonArray(value: unknown): boolean {
  if (!value || typeof value !== 'string') return false;
  try {
    const parsed = JSON.parse(value);
    return Array.isArray(parsed) && parsed.length === 0;
  } catch {
    return false;
  }
}

export function isWorkflowParamValueEmpty(param: Record<string, any>): boolean {
  if (param.type === 'widget') {
    const cw = param.connectedWidget;
    const hasConnectedWidget = cw && Object.keys(cw).length > 0;
    if (hasConnectedWidget) {
      const candidates = [
        cw.value,
        cw.data?.value,
        cw.data?.text,
        cw.text,
        cw.content,
        cw.url,
        cw.label,
        cw.name,
      ];
      if (
        candidates.some(
          (v) => v !== undefined && v !== null && String(v).trim() !== '',
        )
      ) {
        return false;
      }
    }
    if (Array.isArray(param.widgetValue)) {
      return param.widgetValue.length === 0;
    }
    return (
      param.widgetValue === undefined ||
      param.widgetValue === null ||
      String(param.widgetValue).trim() === ''
    );
  }

  if (param.type === 'checkbox') {
    return !param.selectedOptions || param.selectedOptions.length === 0;
  }

  if (param.type === 'radio' || param.type === 'dropdown') {
    if (param.value === undefined || param.value === null) return true;
    if (typeof param.value === 'string' && param.value.trim() === '') {
      return true;
    }
    return false;
  }

  if (Array.isArray(param.value)) {
    return param.value.length === 0;
  }

  if (typeof param.value === 'string') {
    const trimmed = param.value.trim();
    return (
      !trimmed ||
      trimmed === '[]' ||
      trimmed === '{}' ||
      isEmptyJsonArray(trimmed)
    );
  }

  return param.value === undefined || param.value === null;
}
