package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.entities.MobileNetwork;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface MobileNetworkMapper extends BaseMapper<MobileNetwork> {
    /**
     * 根据手机设备ID获取手机的芯片类型
     * @param phoneId 设备id
     * @return 手机的芯片类型
     */
    String getChipCodeByDeviceId(@Param("phoneId") String phoneId);

    @Select("SELECT COUNT(*) FROM social_mobile_network_association WHERE deleted = 1 AND phone_id = #{phoneId}")
    long countDeletedByPhoneId(@Param("phoneId") String phoneId);

    @Delete("delete from social_mobile_network_association where deleted = 1 and phone_id = #{deviceId}")
    void deleteBindData(@Param("deviceId") String deviceId);
}
