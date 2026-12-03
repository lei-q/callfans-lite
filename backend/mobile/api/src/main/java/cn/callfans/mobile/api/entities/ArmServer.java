package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.*;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.commons.enums.ArmChipEnum;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;
import org.apache.ibatis.type.JdbcType;

import java.io.Serial;
import java.time.LocalDateTime;

/**
 * <p>
 *   ArmServerInfo对象
 * </p>
 *
 * @author everyBody
 * @since 2023-12-21
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("mobile_arm_server")
public class ArmServer extends BaseProfile {

    @Serial
    private static final long serialVersionUID = 1L;

    /**主键ID*/
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**机器名称*/
    private String armName;

    /**状态（OFFLINE 离线，ONLINE在线）*/
    private DeviceStateEnum armState;

    /**厂商*/
    private String manufacturer;

    /**配置信息*/
    private String configInfo;

    /**所属机房*/
    private String machineRoom;

    /**管理人员*/
    private String manager;

    /**描述*/
    private String description;

    /**地址*/
    private String address;

    /**节点IP段*/
    private String nodeIpSegment;

    /**容器IP段*/
    private String containerIpSegment;

    /**芯片类型*/
    private ArmChipEnum chipCode;

    /**服务器节点用户*/
    private String nodeUser;

    /**服务器节点用户密码*/
    private String nodePasswd;

    /**服务器端口号*/
    private String armPort;
    /**
     * 服务器同步信息
     */
    private String syncMsg;

    /**
     * 并发上限(矩阵总览 chip 卡片"运行/上限"的分母),默认 5
     */
    private Integer maxConcurrency;

    /**
     * 区域
     */
    private String armArea;
}
