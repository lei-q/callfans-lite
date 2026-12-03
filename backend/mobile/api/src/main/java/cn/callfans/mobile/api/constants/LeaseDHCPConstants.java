package cn.callfans.mobile.api.constants;

/**
 * @描述：获取DHCP相关租约常量
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月23日 21:25
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class LeaseDHCPConstants {

    public static final String SERVICE_NAME = "dhcp4";

    public static final String ADD = "reservation-add";

    public static final String DELETE = "reservation-del";

    public static final String ALL = "lease4-get-all";

    public static final String GET_BY_ADDRESS = "reservation-get-by-address";
    /**
     * 修该网络配置
     */
    public static final String RESERVATION_UPDATE = "reservation-update";

    public static final String GET_BY_MAC = "lease4-get-by-hw-address";
}
