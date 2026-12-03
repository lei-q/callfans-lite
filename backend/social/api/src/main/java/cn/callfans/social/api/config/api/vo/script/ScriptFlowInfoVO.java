package cn.callfans.social.api.config.api.vo.script;

import lombok.Data;

import java.util.Map;

@Data
public class ScriptFlowInfoVO {
    /**
     * 主键ID
     */
    private String id;

    /**
     * 脚本名称
     */
    private String name;

    /**
     * 脚本描述
     */
    private String remark;

    /**
     * 脚本类型
     */
    private String type;

    /**
     * 流程定义
     */
    private Map<String, Object> flow;

    /**
     * 流程变量
     */
    private Map<String, Object> variables;

    /**
     * 脚本内容
     */
    private String code;

    /**
     * 脚本版本
     */
    private String scriptVersion;
}
