package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.*;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import lombok.*;
import lombok.experimental.Accessors;
import org.springframework.util.StringUtils;

/**
 * <p>
 * </p>
 *
 * @author everyBody
 * @since 2023-12-23
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Builder
@AllArgsConstructor
@NoArgsConstructor
@TableName("mobile_arm_node")
public class ArmNodes extends BaseDO {

    private static final long serialVersionUID = 1L;

    /**节点主键ID*/
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**节点名称*/
    private String nodeName;

    /**节点编号*/
    private Integer nodeCode;

    /**节点IPV4地址*/
    private String nodeAddress;

    /**节点状态 （OFFLINE：离线，ONLINE： 在线）*/
    private DeviceStateEnum nodeState;

    /**节点链接地址*/
    private String nodeConnIp;

    /**链接投屏节点地址*/
    private String nodePrevIp;

    /**当前节点投屏任务目标节点地址*/
    private String nodeNextIp;

    /**服务代理IP*/
    private String nodeProxyIp;

    /**镜像数量*/
    private Integer imageNum;

    /**锁标识（0:未锁 1:上锁）*/
    private Integer isLock;

    /**ARM服务器ID*/
    private Long armId;

    /**节点IPV6地址*/
    private String nodeAddressIpv6;

    /**网关*/
    private String gateway;

    /**节点MAC*/
    private String nodeMac;
    /**
     * 核心板SN
     */
    private String boardSn;

    /**
     * 创建时间
     *//*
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
    /**
     * 节点同步信息
     */
    private String syncMsg;
    /**
     * 系统名称
     */
    private String systemName;
    /**
     * 系统版本
     */
    private String systemVersion;

    public void setNodeConnIp(String nodeIp, boolean lastIpVal) {
        if (lastIpVal && !StringUtils.isEmpty(nodeIp) && nodeIp.contains(".")) {
            String[] split = nodeIp.split("\\.");
            if (split.length >= 4) {
                String proxyIp ;
                int t = Integer.parseInt(split[3]);
                if (t>=10) proxyIp = "1".concat(String.valueOf(t)); else proxyIp = "10".concat(String.valueOf(t));
                if (t % 2 == 0)  t-- ;else t++;
                split[3] = String.valueOf(t);
                StringBuilder conn = new StringBuilder();
                StringBuilder proxy = new StringBuilder();
                for (int i = 0; i < split.length; i++) {
                    if (i == 0) {
                        conn.append(split[i]);
                        proxy.append(split[i]);
                    } else{
                        conn.append(".".concat(split[i]));
                        if (i != 3)proxy.append(".".concat(split[i])) ;else proxy.append(".".concat(proxyIp));
                    }
                }
                this.nodeConnIp = conn.toString();
                this.nodeProxyIp = proxy.toString();
            }
        }
    }

    public void setNodeConnIp(String nodeConnIp) {
        this.nodeConnIp = nodeConnIp;
    }
}
