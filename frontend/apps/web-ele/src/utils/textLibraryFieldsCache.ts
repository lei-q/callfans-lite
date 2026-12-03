import { getWcmTextLibraryFieldsApi } from '#/api';

class TextLibraryFieldsCache {
  private cache: any[] | null = null;
  private loading = false;
  private loadPromise: Promise<any[]> | null = null;

  async getFields() {
    if (this.cache) return this.cache;
    if (this.loading && this.loadPromise) return this.loadPromise;
    this.loading = true;
    this.loadPromise = this.loadFromApi();
    try {
      return await this.loadPromise;
    } finally {
      this.loading = false;
      this.loadPromise = null;
    }
  }

  private async loadFromApi() {
    try {
      const response: any = await getWcmTextLibraryFieldsApi();
      this.cache = response.data || [];
      return this.cache;
    } catch (error) {
      console.error('加载文本库字段失败:', error);
      this.cache = [];
      return [];
    }
  }

  clearCache() {
    this.cache = null;
    this.loading = false;
    this.loadPromise = null;
  }

  async refresh() {
    this.clearCache();
    return this.getFields();
  }
}

export const textLibraryFieldsCache = new TextLibraryFieldsCache();
