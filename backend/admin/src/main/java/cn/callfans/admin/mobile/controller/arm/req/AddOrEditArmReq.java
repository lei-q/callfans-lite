package cn.callfans.admin.mobile.controller.arm.req;

import cn.callfans.commons.annotation.Ip;
import cn.callfans.commons.core.domain.BaseEntity;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.hibernate.validator.constraints.Length;

/**
 * 新增或修改服务器信息-入参
 */
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class AddOrEditArmReq extends BaseEntity {

    /**
     *服务器编号
     */
    private String armId;

    /**
     *服务器名称
     */
    @Length(max = 50, message = "机器名称")
    private String armName;

    /**
     *配置信息
     */
    private String configInfo;

    /**
     *所属机房
     */
    @Length(max = 30, message = "最多输入30个字符")
    private String machineRoom;
    /**
     *节点IP段
     */
    private String nodeIpSegment;
    /**
     *容器IP段
     */
    private String containerIpSegment;
    /**
     *厂商
     */
    private String manufacturer;
    /**
     *管理人员
     */
    @Length(max = 30, message = "最多输入30个字符")
    private String manager;
    /**
     *描述
     */
    @Length(max = 500, message = "最多输入500个字符")
    private String description;
    /**
     *地址
     */
    @Ip
    private String address;
    /**
     *芯片类型,ARM_3588/ARM_3399
     */
    @NotEmpty(message = "芯片类型不能为空")
    private String chipCode;

    /**
     * arm服务器端口（默认80）
     */
    private String armPort ="80";
    /**
     * 服务器节点用户（空值取默认）
     */
    private String nodeUser = "inkfish";
    /**
     * 服务器节点密码（空值取默认）
     */
    private String nodePasswd = "iot123456";

    /**
     * 区域
     */
    private String armArea;
}
