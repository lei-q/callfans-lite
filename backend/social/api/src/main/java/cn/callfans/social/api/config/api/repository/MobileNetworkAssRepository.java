package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.entities.MobileNetworkAssociation;

public interface MobileNetworkAssRepository extends BaseRepository<MobileNetworkAssociation> {
    /**
     * 根据手机ID获取手机的芯片类型
     * @param phoneId 设备id
     * @return 手机的芯片类型
     */
    String getChipCodeByDeviceId(String phoneId);

    /**
     * 删除手机的绑定数据
     * @param deviceId 设备id
     */
    void deleteBindData(String deviceId);

    /**
     * 根据手机ID获取手机的删除数量
     * @param phoneId 设备id
     * @return 手机的删除数量
     */
    long countDeletedByPhoneId(String phoneId);
}
