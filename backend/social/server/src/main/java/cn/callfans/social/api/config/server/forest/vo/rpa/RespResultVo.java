package cn.callfans.social.api.config.server.forest.vo.rpa;

import lombok.Data;

@Data
public class RespResultVo extends RpaVo {
    /**
     * 账号主键
     * 主键ID
     * 主键
     */
    private String id;
    /**
     * 脚本名称
     */
    private String name;
    /**
     * 脚本类型
     */
    private String type;
    /**
     * 脚本名称
     */
    private String typeName;
    /**
     * 备注
     */
    private String remark;
    /**
     * 创建日期
     * 创建时间
     */
    private long createTime;
    /**
     * 更改时间
     * 更新时间
     */
    private long updateTime;
    /**
     * 版本号
     * 版本
     */
    private String version;

}