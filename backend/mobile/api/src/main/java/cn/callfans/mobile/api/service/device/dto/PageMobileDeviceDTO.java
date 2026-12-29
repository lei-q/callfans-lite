package cn.callfans.mobile.api.service.device.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

import java.util.Date;
import java.util.List;

@EqualsAndHashCode(callSuper = true)
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PageMobileDeviceDTO extends BaseEntity {
    private static final long serialVersionUID = -833769720167488448L;

    /**
     * 主键
     */
    private Long id;

    /**
     * 设备编号
     */
    private String deviceCode;

    /**
     * 设备型号
     */
    private String deviceMode;

    /**
     * 设备名称
     */
    private String deviceName;

    /**
     * 设备类别
     */
    private String deviceCategory;

    /**
     * 厂商
     */
    private String manufacturer;

    /**
     * 设备状态（OFFLINE :离线 / ONLINE :在线）
     */
    private String deviceStatus;
    /**
     * 电量
     */
    private String battery;
    /**
     * 运营商
     */
    private String netOperator;
    /**
     * 分辨率
     */
    private String resolutionRatio;

    /**
     * 节点编号
     */
    private Long nodeId;

    /**
     * 端口号
     */
    private String devicePort = "5555";

    /**
     * 链接端口号
     */
    private String connPort;

    /**
     * 系统版本
     */
    private String systemVersion;

    /**
     * 设备序号-组合
     */
    private String deviceIdx;
    /**
     * 设备序号
     */
    private String deviceNo;

    /**
     * 创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    /**
     * 更新时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date updateTime;
    /**
     * 设备IP
     */
    private String deviceIp;

    /**
     * 代理ip
     */
    private String proxyIp;

    /**
     * 代理端口
     */
    private String proxyPort;

    /**
     * 链接IP
     */
    private String connIp;
    /**
     * 节点IP
     */
    private String nodeIp;

    /**
     * 用户设备关联关系编号
     */
    private String orgId;

    /**
     * imei
     */
    private String imei;

    /**
     * imsi
     */
    private String imsi;

    /**
     * 基带
     */
    private String baseBand;

    /**
     * 品牌
     */
    private String brand;

    /**
     * 集成电路卡识别码
     */
    private String iccid;

    /**
     * 设备MAC地址
     */
    private String deviceMac;

    /**
     * 序列号
     */
    private String serialNumber;
    /**
     * sn
     */
    private String sn;

    /**
     * 手机号码
     */
    private String phoneNumber;

    /**
     * 分组名称
     */
    private String suiteName;

    /**
     * 设备别名
     */
    private String deviceAliases;

    /**
     * 设备的使用者
     */
    private List<String> phoneUserIds;

    /**
     * 设备颜色
     */
    private String color;

    /**
     * 设备提示信息
     */
    private String promptInfo;

    /**
     * 是否一件新机
     */
    private Boolean deployed;

    /**
     * 芯片编码
     */
    private String chipCode;

    /**
     * 镜像序列码（mobile_device.con_idx）
     */
    private Integer conIdx;

    /**
     * 芯片名称（mobile_arm_server.arm_name）
     */
    private String chipName;
    /**
     * aibox 视频流端口
     */
    private String wsPort;

    /**
     * 区域
     */
    private String armArea;

    /**
     * 是否锁定
     */
    private Boolean isLock;

    /**
     * 备注
     */
    private String remark;

    /**
     * 设备关联状态
     */
    private String relationStatus;

    /**
     * 风险状态
     */
    private String riskStatus;

    /**
     * 风险颜色
     */
    private String riskColor;

    /**
     * 风险提示
     */
    private String riskTip;

    /**
     * 用户ID
     */
    private List<UserInfoVO> userInfos;

    /**
     * 所属服务器ip
     */
    private String server;

    /**
     * 创建人
     */
    private String creator;

    /**
     * 设备拥有者
     */
    private String owner;

    /**
     * 路由IP
     */
    private String routeIp;

    /**
     * 设备工作状态：{@code idle}=空闲；{@code busy}=有任务执行中或待执行
     * （social_system_task_log.task_status IN (BE_EXECUTED, IN_EXECUTION)）。
     * <p>
     * 仅在 {@code MobileController#detail} 中显式计算并填充；
     * 其他端点（page 等批量接口）不计算此字段，前端读到 null 时按 idle 处理。
     *
     * @author lay
     */
    private String workState;


    /** 设备来源（LOCAL_USB / LOCAL_LAN / CLUSTER_SHARED 等） */
    private String assetSource;
}
