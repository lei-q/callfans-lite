import { $t } from '@vben/locales';

export function createDefaultGroups() {
  return {
    popular: {
      aiGroupName: $t('pluginLibrary.popularRecommendation'),
      ais: [],
      svg: 'popular_recommend',
    },
    unCategories: {
      aiGroupName: $t('pluginLibrary.ungrouped'),
      ais: [],
      icon: 'icon-weifenzu',
    },
  };
}
