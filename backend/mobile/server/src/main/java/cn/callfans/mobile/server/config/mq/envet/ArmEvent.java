package cn.callfans.mobile.server.config.mq.envet;

import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.commons.core.domain.BaseEntity;
import cn.callfans.commons.enums.ArmChipEnum;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Accessors(chain = true)
public class ArmEvent extends BaseEntity {

    /**
     * 通知类型
     */
    private String topic;

    /**主键ID*/
    private Long id;

    /**状态（OFFLINE 离线，ONLINE在线）*/
    private DeviceStateEnum armState;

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

}
