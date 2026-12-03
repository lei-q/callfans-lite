package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import cn.callfans.social.api.config.api.vo.suite.MobileStatusSuiteVo;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;

import java.util.List;

/**
 * @描述：设备分组拓展服务
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月18日 16:41
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface MobileSuiteRepository extends BaseRepository<MobileSuite>{

    /**
     * 根据设备id查询分组归属
     * @param deviceId 设备编号
     * @param defaultSuite 默认分组
     * @return
     */
    List<String> getSuiteNameByDeviceId(String deviceId, String defaultSuite);

    /**
     * 查询设备在线状态
     * @param deviceId
     * @param deviceStateEnum
     * @return
     */
    DeviceStateEnum existOnlineByDeviceId(String deviceId, DeviceStateEnum deviceStateEnum);

    /**
     * 根据账号编号获取分组名称
     * @param accountId
     * @return
     */
    MobileStatusSuiteVo getSuiteByAccId(Long accountId, String deviceId);

    /**
     * 根据账号编号获取其所属的全部分组
     * <p>
     * 一个账号可以属于多个分组，这里返回全部归属分组，按分组ID升序。
     *
     * @param accountId 账号编号
     * @return 分组列表，无分组时返回空列表
     */
    List<MobileSuite> getSuitesByAccId(Long accountId);

    /**
     * 根据设备编号获取设备分组信息（设备状态 / 序号 / 别名）
     *
     * @param deviceId 设备编号
     * @return 设备分组信息，没有则返回 null
     */
    MobileSuiteOrg getDeviceSuiteOrgByDeviceId(String deviceId);

    /**
     * 获取分组下全部账号编号
     * @param suiteIds
     * @return
     */
    List<Long> getAccountsBySuiteIds(List<String> suiteIds);
}
