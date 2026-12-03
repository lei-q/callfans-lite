package cn.callfans.mobile.api.service.device.util;

//import cn.callfans.commons.utils.bean.date.DateUtils;

import cn.callfans.commons.utils.DateUtils;

/**
 * @描述：设备序号最大值
 * @創建人： Harman/Kardon
 * @創建時間：2024年09月09日 18:07
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class DeviceMaxNumLockUtil {

    /**
     * redis锁标识
     */
    public static String LOCK_NUM_PREFIX = "lock:device:max_num";
    /**
     * 设备序号
     */
    public static String NUM_PREFIX = "device:max_num";
    /**
     * 锁默认过期时间 (0.5s)
     */
    public static final long LOCK_EXPIRE = DateUtils.SECOND_MILLIS;

}
