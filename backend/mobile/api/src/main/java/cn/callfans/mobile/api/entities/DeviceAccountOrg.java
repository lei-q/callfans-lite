package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;
import lombok.experimental.Accessors;


/**
 * @描述： 账号与设备关联关系表
 * @创建人： Harman/Kardon
 * @创建时间： 2024年05月09日 11:36
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
@TableName("mobile_device_account_org")
public class DeviceAccountOrg extends BaseDO {

    /**
     * 关联主键
     */
    @TableId(value = "org_id", type = IdType.ASSIGN_ID)
    private Long orgId;
    /**
     * 设备编号
     */
    private Long deviceId;
    /**
     * 账号
     */
    private String appAccount;
    /**
     * 应用类型编号
     */
    private String appId;
    /**
     *应用类型（Facebook、Twitter、Youtube）
     */
    private String appType;
    /**
     * 账号登录状态(loggedIn、unlogin）
     */
    private String loginStatus;

    /**
     * 设备IP
     */
    private String deviceIp;

    /**
     * 设备所在ARM编号
     */
    private Long armId;
    /**
     *设备所在节点编号
     */
    private Long nodeId;

    /**
     * 创建时间
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
    *//**
     * 最后更新时间
     *//*
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
    *//**
     * 创建者，目前使用 SysUser 的 id 编号
     *
     * 使用 String 类型的原因是，未来可能会存在非数值的情况，留好拓展性。
     *//*
    @TableField(fill = FieldFill.INSERT, jdbcType = JdbcType.VARCHAR)
    private String creator;
    *//**
     * 更新者，目前使用 SysUser 的 id 编号
     *
     * 使用 String 类型的原因是，未来可能会存在非数值的情况，留好拓展性。
     *//*
    @TableField(fill = FieldFill.INSERT_UPDATE, jdbcType = JdbcType.VARCHAR)
    private String updater;*/
}
