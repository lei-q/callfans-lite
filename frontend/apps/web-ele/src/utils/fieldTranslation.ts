let globalTranslationCache: Record<string, string> = {};

export function buildGlobalTranslationCache(systemComponentsData: any[]) {
  globalTranslationCache = {};
  if (!Array.isArray(systemComponentsData)) return;
  systemComponentsData.forEach((component) => {
    component.workflowRequest?.forEach((param: Record<string, any>) => {
      if (param.paramName && param.displayName) {
        globalTranslationCache[param.paramName] = param.displayName;
      }
    });
    component.workflowResponse?.forEach((result: Record<string, any>) => {
      if (result.paramName && result.displayName) {
        globalTranslationCache[result.paramName] = result.displayName;
      }
    });
  });
}

export function buildTranslationFromComponent(componentData: Record<string, any>) {
  const translationMap: Record<string, string> = {};
  if (!componentData) return translationMap;
  componentData.workflowRequest?.forEach((param: Record<string, any>) => {
    if (param.paramName && param.displayName) {
      translationMap[param.paramName] = param.displayName;
    }
  });
  componentData.workflowResponse?.forEach((result: Record<string, any>) => {
    if (result.paramName && result.displayName) {
      translationMap[result.paramName] = result.displayName;
    }
  });
  return translationMap;
}

export function getFieldTranslation(
  fieldName: string,
  translationMap: Record<string, string> = {},
) {
  if (!fieldName) return '';
  if (translationMap[fieldName]) return translationMap[fieldName];
  const lowerFieldName = fieldName.toLowerCase();
  if (translationMap[lowerFieldName]) return translationMap[lowerFieldName];
  if (globalTranslationCache[fieldName]) return globalTranslationCache[fieldName];
  if (globalTranslationCache[lowerFieldName]) {
    return globalTranslationCache[lowerFieldName];
  }
  if (/^[a-z]+([A-Z][a-z]*)*$/.test(fieldName)) {
    const spacedName = fieldName.replace(/([A-Z])/g, ' $1').trim().toLowerCase();
    if (globalTranslationCache[spacedName]) return globalTranslationCache[spacedName];
  }
  if (fieldName.includes('_')) {
    const underscoreName = fieldName.replace(/_/g, '').toLowerCase();
    if (globalTranslationCache[underscoreName]) {
      return globalTranslationCache[underscoreName];
    }
  }
  return fieldName;
}
