package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.page.PageDomain;

import lombok.Data;

import java.util.List;

/**
 *分页查询设备列表-入参
 */
@Data
public class GetDeviceListPageReq extends PageDomain {
    private static final long serialVersionUID = 2577099022014687587L;

    /**
     *查询设备状态列表 OFFLINE :离线 / ONLINE :在线
     */
    private List<String> deviceStates;

    /**
     *设备Ip地址
     */
    private String deviceIp;

    /**
     *代理ip
     */
    private String proxyIp;

    /**
     *设备端口
     */
    private String proxyPort;

    /**
     *用户编号
     */
    private String userId;

    /**
     *是否展示全部， ture:展示全部,false:展示用户下设备
     */
    private Boolean isShowAll = true;

    /**
     *手机品牌列
     */
    private List<String> deviceCategories;

    /**
     *查询安卓版本列表
     */
    private List<String> androidVersions;

    /**
     *流程名称
     */
    private String processName;

    /**
     *ARM服务器ID
     */
    private String armId;

    /**
     *节点ID
     */
    private String nodeId;

    /**
     *镜像ID
     */
    private String imgId;

    /**
     * 设备端口
     */
    private String devicePort;

    /**分组名称*/
    private String suiteName;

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
    private String server;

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
     * 锁id
     */
    private List<String> lockIds;

    /**
     * 设备id集合
     */
    private List<String> deviceIds;
    public void setDeviceState(List<String> deviceState) {
        if (null != deviceState && !deviceState.isEmpty()) {
            this.deviceStates = deviceState;
        }
    }
}
