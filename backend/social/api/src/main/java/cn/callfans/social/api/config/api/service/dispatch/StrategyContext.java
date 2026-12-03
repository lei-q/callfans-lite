package cn.callfans.social.api.config.api.service.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class StrategyContext {

    /**
     *  事件
     */
    private DispatchEvent event;

    /**
     *  项目
     */
    private DispatchProject project;

    /**
     *  策略
     */
    private List<EventStrategy> strategies;

    /**
     * 行为
     */
    private Map<String, Object> behaviorConfig;

    /**
     *  内容
     */
    private Map<String, Object> contentConfig;

    /**
     * 风险
     */
    private Map<String, Object> riskConfig;

    /**
     *  生成的脚本
     */
    private String generatedScript;

    /**
     * RPA 运行时变量
     */
    private Map<String, Object> rpaVars;
}
