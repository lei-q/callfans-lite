package cn.callfans.social.api.config.api.vo.suite;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.dto.UserInfoVO;
import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.vo.sso.SsoUser;
import lombok.Data;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @描述：获取设备列表信息
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月24日 14:37
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
public class DeviceSuiteVo extends BaseDTO<MobileDevice> {

    /**
     * 设备ID
     */
    private String deviceId;
    /**
     * 设备编号
     */
    private String deviceCode;
    /**
     * 设备IP
     */
    private String deviceIp;
    /**
     * 镜像序列码（mobile_device.con_idx，业务上等同槽位编号）
     */
    private String conIdx;
    /**
     * 设备品牌/型号
     */
    private String deviceCategory;
    /**
     * 设备品牌/型号(中文)
     */
    private String deviceCategoryName;
    /**
     * 设备状态
     */
    private String deviceStatus;
    /**
     * 设备状态(中文)
     */
    private String deviceStatusName;
    /**
     * 版本
     */
    private String systemVersion;
    /**
     * 所属分组
     */
    private List<String> suiteName;
    /**
     * 投屏连接IP
     */
    private String connIp;
    /**
     * 投屏连接端口
     */
    private String connPort;

    /**
     * 设备序号
     */
    private String deviceNum;
    /**
     * 设备序号-组合
     */
    private String deviceIdx;
    /**
     * 设备别名
     */
    private String deviceAliases;
    /**
     * 设备IMEI码
     */
    private String imei;
    /**
     * 设备使用者集合
     */
    private List<SsoUser> phoneUsers;

//    /**
//     * 设备颜色
//     */
//    private String color;
//
//    /**
//     * 提示信息
//     */
//    private String promptInfo;

    /**
     * 芯片类型
     */
    private String chipCode;
    /**
     * 芯片名称（mobile_arm_server.arm_name）
     */
    private String chipName;
    /**
     * aibox 视频流端口
     */
    private String wsPort;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 所属服务器ip
     */
    private String server;

    /**
     * 手机型号
     */
    private String phoneModel;

    /**
     * 运营商
     */
    private String operator;

    /**
     * 手机号
     */
    private String phoneNumber;

    /**
     * 设备分组
     */
    private List<String> deviceGroup;

    /**
     * 备注
     */
    private String remark;

    /**
     * 关联账号
     */
    private String account;

    /**
     * 关联代理
     */
    private String proxy;

    /**
     * 代理IP
     */
    private String networkIp;

    /**
     * 绑定的代理关联id
     */
    private String assId;

    /**
     * 代理id
     */
    private String proxyId;

    /**
     * 代理地区
     */
    private String area;

    /**
     * 设备地区
     */
    private String armArea;

    /**
     * 关联账号
     */
    private List<String> accountNames;

    /**
     * 设备品牌
     */
    private String brand;

    /**
     * 是否锁定
     */
    private Boolean isLock;

    /**
     * 是否人工调度禁用（按项目维度，来源 Redis Set
     * {@code dispatch:device:disable:manual:{projectId}}）。
     * <p>
     * 与设备物理锁定 {@link #isLock}、风控禁用区分：true 表示在当前项目下被运营人员
     * 手动标记为调度禁用，调度中心不再选中该设备；仅在请求入参携带 projectId 时有效，
     * 否则恒为 false。
     */
    private Boolean manuallyDisabled = false;

    /**
     * 风险颜色
     */
    private String riskColor;

    /**
     * 风险提示
     */
    private String riskTip;

    /**
     * 风险状态
     */
    private String riskStatus;

    /**
     * 设备关联状态
     */
    private String relationStatus;

    /**
     * 用户ID
     */
    private List<UserInfoVO> userInfos;

    /**
     * 创建人
     */
    private String creator;

    /**
     * 设备拥有者
     */
    private String owner;

    /**
     * 代理状态
     */
    private String proxyStatus;

    private String routeIp;

    /** 是否集群共享设备（来自其他节点，本机只读/可执行任务，不可管理） */
    private Boolean shared;

    /** 集群共享设备来源节点名称 */
    private String sharedSourceNode;

    /** 集群共享设备连接方式（usb / wifi） */
    private String sharedConnectionType;

    /** 集群共享设备最近心跳时间（epoch ms） */
    private Long sharedLastHeartbeat;

    @Override
    public MobileDevice toEntity() {
        return super.convert2entity(this, MobileDevice.class);
    }

}
