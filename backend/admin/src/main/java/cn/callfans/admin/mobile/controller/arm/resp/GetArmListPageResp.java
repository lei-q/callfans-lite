package cn.callfans.admin.mobile.controller.arm.resp;

import com.fasterxml.jackson.annotation.JsonFormat;
import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import java.util.Date;
/**
 *获取ARM服务器分页信息
 */
@Data
public class GetArmListPageResp extends BaseEntity {

    private static final long serialVersionUID = -7869037475148719305L;
    /**
     *ARM服务器唯一标识
     */
    private String armId;
    /**
     *机器名称
     */
    private String armName;
    /**
     *状态  OFFLINE:离线 / ONLINE:在线
     */
    private String armState;
    /**
     *设备数量
     */
    private Integer deviceNum;
    /**
     *配置信息
     */
    private String configInfo;
    /**
     *厂商
     */
    private String manufacturer;
    /**
     *所属机房
     */
    private String machineRoom;
    /**
     *管理人员
     */
    private String manager;
    /**
     *描述
     */
    private String description;
    /**
     *地址
     */
    private String address;
    /**
     *创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;
    /**
     *更新时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date updateTime;
}
