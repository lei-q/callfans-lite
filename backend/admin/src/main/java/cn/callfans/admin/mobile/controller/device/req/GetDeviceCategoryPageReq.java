package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.page.PageDomain;
import lombok.Data;

import java.util.List;

/**
 * 按类别汇总分页查询设备列表-入参
 */
@Data
public class GetDeviceCategoryPageReq extends PageDomain {
    private static final long serialVersionUID = 1L;

    /**
     * 设备类别列表
     */
    private List<String> deviceCategories;

    /**
     * 设备状态列表 OFFLINE:离线 / ONLINE:在线
     */
    private List<String> deviceStates;

    /**
     * 所属服务器ID
     */
    private String armId;

    /**
     * 芯片编码
     */
    private String chip;

    /**
     * 手机品牌
     */
    private String brand;

    /**
     * 搜索关键字
     */
    private String search;
}