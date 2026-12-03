package cn.callfans.social.api.config.api.dto.script;

import lombok.Data;

@Data
public class ScriptFlowAddDTO {

    /**
     * 脚本名称
     */
    private String name;

    /**
     * 脚本版本
     */
    private String scriptVersion;

    /**
     * 脚本描述
     */
    private String remark;

    /**
     * 脚本内容
     */
    private String code;
}
