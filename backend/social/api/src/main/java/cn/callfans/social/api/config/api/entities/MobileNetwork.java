package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.MobileNetworkEnum;
import cn.callfans.social.api.config.api.enums.ProtocolTypeEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 移动网络配置表实体类
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@TableName("social_mobile_network")
public class MobileNetwork extends BaseProfile {
    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * IP地址
     */
    private String ip;

    /**
     * 节点ID
     */
    private String nodeId;

    /**
     * 地区（如：北京、旧金山）
     */
    private String area;

    /**
     * 节点IP
     */
    private String nodeIp;

    /**
     * 协议类型（如HTTP/HTTPS、TCP/UDP）
     */
    private ProtocolTypeEnum agreement;

    /**
     * 网络状态 BINDING(已绑定)/ARREARAGE(欠费)/LEISURE(空闲)/INVALID(无效)
     */
    private MobileNetworkEnum networkStatus;

    /**
     * 过期时间
     */
    private LocalDateTime expirationTime;

    /**
     * 网络链接URL
     */
    private String networkLink;

    /**
     * 批次号
     */
    private String batchNumber;

    /**
     * 部门ID
     */
    private Long deptId;

    /**
     * 代理操作状态(true 开启 false 关闭)
     */
    private String operationStatus;

    /**
     * 备注
     */
    private String remark;

    private String inboundTag;

    private String outboundTag;

    private String proxyAddr;

    private String proxyIp;

    private String proxyPort;

    /**
     * 代理ip
     */
    private String proxyLinkIp;

    /**
     * 代理端口
     */
    private String proxyLinkPort;

    /**
     * 用户名
     */
    private String username;

    /**
     * 密码
     */
    private String password;

}
