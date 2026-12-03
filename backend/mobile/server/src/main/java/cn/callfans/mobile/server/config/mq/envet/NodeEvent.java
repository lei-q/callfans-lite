package cn.callfans.mobile.server.config.mq.envet;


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
@Accessors(
        chain = true
)
public class NodeEvent extends BaseEntity {

    private String topic;
    /**
     * 服务器数据库主键
     */
    private Long armId;
    /**
     * 服务器下节点用户
     */
    private String nodeUser;
    /**
     * 服务器下节点用户密码
     */
    private String nodePassword;

    /**
     * 芯片类型
     */
    private ArmChipEnum chip;

}
