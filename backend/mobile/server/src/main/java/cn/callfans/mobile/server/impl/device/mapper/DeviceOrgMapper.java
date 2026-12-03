package cn.callfans.mobile.server.impl.device.mapper;


import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.entities.DeviceOrg;
import cn.callfans.mobile.api.service.device.dto.UserInfoVO;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-29
 */
@Mapper
@DS(DB.CS)
public interface DeviceOrgMapper extends BaseMapper<DeviceOrg> {

    List<String> getPhoneUserIdsByDeviceId(@Param("deviceId") Long deviceId);

    List<UserInfoVO> getUserInfoByDeviceId(@Param("deviceId") String deviceId);

    List<Map<String, Object>> selectSuiteNamesByDeviceIds(@Param("deviceIds") List<Long> deviceIds);

    List<DeviceOrg> selectDeviceByUserIdAndNodeIp(@Param("userId") String userId, @Param("nodeIp") String nodeIp);
}
