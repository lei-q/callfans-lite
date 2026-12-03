package cn.callfans.social.api.config.api.vo.script;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ScriptFlowVO {
    /**
     * 主键ID
     */
    private String id;

    /**
     * 脚本名称
     */
    private String name;

    /**
     * 脚本版本
     */
    private String scriptVersion;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 开发者
     */
    private String developer;

    /**
     * 脚本描述
     */
    private String remark;

}
