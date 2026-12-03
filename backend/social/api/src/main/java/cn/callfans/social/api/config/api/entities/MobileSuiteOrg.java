package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import cn.callfans.social.api.config.api.enums.MobileBrandEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;


/**
 * <p>
 * 设备组关联关系表
 * </p>
 *
 * @author author
 * @since 2024-07-11
 */
@Getter
@Setter
@TableName("social_mobile_suite_org")
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class MobileSuiteOrg extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 组主键ID
     */
    private Long suiteId;

    /**
     * 设备主键ID
     */
    private Long deviceId;
    /**
     * 设备序号-组合
     */
    private String deviceIdx;
    /**
     * 设备别名
     */
    private String deviceAliases;
    /**
     * 设备IP
     */
    private String deviceIp;
    /**
     * 设备品牌
     */
    private MobileBrandEnum brand;
    /**
     * 设备状态
     */
    private DeviceStateEnum deviceState;

    /**
     * 排序
     */
    private Integer sortOrder;
}
