package cn.callfans.social.api.config.api.dto.device;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.social.api.config.api.dataobject.Page;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * @描述：获取设备信息入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月18日 16:58
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
public class MobilePageDTO extends Page<MobileDevice> {

    /**
     * 所属分组
     */
    private String suiteId;

    /**
     * 所属分组编号
     */
    private List<String> suiteIds;
    /**
     * 所属分组
     */
    private String suiteName;
    /**
     * 设备状态
     */
    private List<String> deviceStatuses;

    /**
     * 序号
     */
    private String deviceIdx;
    /**
     * 设备IP
     */
    private String deviceIp;
    /**
     * 品牌
     */
    private String deviceCategories;
    /**
     * 设备别名
     */
    private String deviceAliases;

    /**
     * 设备使用者
     */
    private String phoneUser;

    /**
     * 设备筛选
     */
    private String screening;

    /**
     * 设备搜索
     */
    private String search;

    /**
     * 设备关联状态
     */
    private String relationStatus;

    /**
     * 排序字段
     */
    private String sortType;

    /**
     * 所属服务器
     */
    private List<String> server;


    /**
     * 开始 时间
     */
    private String startTime;

    /**
     * 结束 时间
     */
    private String endTime;

    /**
     * 所属芯片
     */
    private String chip;


    /**
     * rom版
     */
    private String systemVersion;

    /**
     * 手机品牌
     */
    private String brand;

    /**
     * 手机型号
     */
    private String deviceMode;

    /**
     * 运营商
     */
    private String netOperator;

    /**
     * 手机号码
     */
    private String phoneNumber;

    /**
     * 设备版本
     */
    private String deviceArea;

    /**
     * 备注
     */
    private String remark;

    /**
     * 关联账号
     */
    private String appAccount;

    /**
     * 关联代理
     */
    private String networkIp;

    /**
     * 手机设备ip
     */
    private String mobileDeviceIp;

    /**
     * 条件
     */
    private String condition;

    /**
     * 设备锁id集合
     */
    private List<String> lockIds;
    /**
     * 设备id集合
     */
    private List<String> deviceIds;
    /**
     * arm编号
     */
    private String armId;

    /**
     * 调度项目 ID（可选）。
     * <p>
     * 非空时：返回「全局禁用 || 该项目禁用」的合并标识（DeviceSuiteVo.manuallyDisabled）；
     * 为空时：仅返回「全局禁用」标识（全局禁用跨项目，设备列表页也应展示）。
     */
    private Long projectId;

    /** 设备管理·来源节点筛选（集群共享设备按归属节点 id 或名称过滤） */
    private String sharedSourceNode;

    @Override
    public MobileDevice toEntity() {
        return super.convert2entity(this, MobileDevice.class);
    }

}
