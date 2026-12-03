package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

/**
 * <p>
 * 网络配置关联表
 * </p>
 *
 * @author Harman/Kardon
 * @since 2025-08-06
 */
@Getter
@Setter
@Builder
@TableName("social_mobile_network_association")
@AllArgsConstructor
@NoArgsConstructor
public class MobileNetworkAssociation extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
      @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * 网络编号
     */
    private Long networkId;

    /**
     * 节点ip
     */
    private String phoneIp;

    /**
     * 节点id
     */
    private String phoneId;

    /**
     * 部门ID
     */
    private Long deptId;
}
