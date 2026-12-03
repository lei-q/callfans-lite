package cn.callfans.social.api.config.api.service.feishu;

import cn.callfans.social.api.config.api.dto.feishu.FeishuAppConfig;

/**
 * 飞书应用配置提供者。
 * <p>
 * 应用凭证（App ID / App Secret）由平台配置中心统一维护并在调用时动态获取，
 * 其余端点参数读取服务端配置；凭证缺失或无效时抛出带明确提示的业务异常。
 */
public interface FeishuConfigProvider {

    /**
     * 获取当前导出使用的飞书应用配置
     *
     * @return 飞书应用配置
     */
    FeishuAppConfig getConfig();
}
