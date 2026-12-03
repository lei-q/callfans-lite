const STORAGE_KEY = 'custom_configs';

class ConfigService {
  getConfigs(): Record<string, any>[] {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      return raw ? JSON.parse(raw) : [];
    } catch (error) {
      console.error('获取配置失败:', error);
      return [];
    }
  }

  saveConfigs(configs: Record<string, any>[]) {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(configs));
    } catch (error) {
      console.error('保存配置失败:', error);
      throw error;
    }
  }

  async addConfig(config: Record<string, any>) {
    const configs = this.getConfigs();
    let fields: Record<string, any>[] = [];
    if (config.workflowRequest?.length) {
      fields = config.workflowRequest.map((param: Record<string, any>) => ({
        key: param.paramName,
        label: param.displayName,
        type: param.type,
        required: param.required,
        value: '',
        options: param.options || [],
        mode: param.mode || 'single',
        workflowNodeId: param.workflowNodeId,
        workflowNodeParams: param.workflowNodeParams,
      }));
    }
    const newConfig = {
      ...config,
      fields,
      workflowRequest: config.workflowRequest || [],
      id: Date.now().toString(),
      createTime: new Date().toISOString(),
    };
    configs.push(newConfig);
    this.saveConfigs(configs);
    return newConfig;
  }

  async updateConfig(id: string, updatedConfig: Record<string, any>) {
    const configs = this.getConfigs();
    const index = configs.findIndex((c) => c.id === id);
    if (index === -1) throw new Error('配置不存在');
    configs[index] = {
      ...configs[index],
      ...updatedConfig,
      updateTime: new Date().toISOString(),
    };
    this.saveConfigs(configs);
    return configs[index];
  }

  async deleteConfig(id: string) {
    const configs = this.getConfigs();
    const filtered = configs.filter((c) => c.id !== id);
    if (filtered.length === configs.length) throw new Error('配置不存在');
    this.saveConfigs(filtered);
    return true;
  }

  getConfigsByType(type: string) {
    return this.getConfigs().filter((c) => c.type === type);
  }

  getConfigById(id: string) {
    return this.getConfigs().find((c) => c.id === id);
  }
}

export const configService = new ConfigService();
