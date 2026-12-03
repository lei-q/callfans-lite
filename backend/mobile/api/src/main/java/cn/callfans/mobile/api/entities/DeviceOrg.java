package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.*;
import lombok.*;
import lombok.experimental.Accessors;

/**
 * <p>
 *    设备用户关联关系表
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-29
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Builder
@AllArgsConstructor
@NoArgsConstructor
@TableName("mobile_device_org")
public class DeviceOrg extends BaseDO {

    private static final long serialVersionUID = 1L;

    /**关联主键ID*/
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**用户编号*/
    private String userId;

    /**设备ID*/
    private Long deviceId;

    /**是否拥有全部，1：全部，0部分*/
    private Boolean isHasAll;

//    /**
//     * 创建时间
//     */
//    @TableField(fill = FieldFill.INSERT)
//    private LocalDateTime createTime;
//    /**
//     * 最后更新时间
//     */
//    @TableField(fill = FieldFill.INSERT_UPDATE)
//    private LocalDateTime updateTime;
    /**
     * 创建者，目前使用 SysUser 的 id 编号
     *
     * 使用 String 类型的原因是，未来可能会存在非数值的情况，留好拓展性。
     */
//    @TableField(fill = FieldFill.INSERT, jdbcType = JdbcType.VARCHAR)
//    private String creator;
    /**
     * 更新者，目前使用 SysUser 的 id 编号
     *
     * 使用 String 类型的原因是，未来可能会存在非数值的情况，留好拓展性。
     */
//    @TableField(fill = FieldFill.INSERT_UPDATE, jdbcType = JdbcType.VARCHAR)
//    private String updater;
}
