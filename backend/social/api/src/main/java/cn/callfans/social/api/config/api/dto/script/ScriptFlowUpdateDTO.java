package cn.callfans.social.api.config.api.dto.script;

import lombok.Data;

import java.util.Map;

@Data
public class ScriptFlowUpdateDTO {

    /**
     * 脚本id
     */
    private String id;

    /**
     * 脚本内容
     */
    private String code;

    /**
     * 脚本版本
     */
    private String scriptVersion;

    /**
     * 脚本描述
     */
    private String remark;
}
