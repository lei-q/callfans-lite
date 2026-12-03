package cn.callfans.mobile.api.service.device;

import cn.callfans.mobile.api.entities.DeviceOrg;
import cn.callfans.mobile.api.service.device.dto.UpdateDeviceOrgParam;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-29
 */
public interface IDeviceOrgService extends IService<DeviceOrg> {

    List<DeviceOrg> getUserDeviceOrg(String userId);

    List<DeviceOrg> getUserDeviceOrgByUserIdAndNodeIp(String userId, String nodeIP);

    Boolean updateDeviceOrg(UpdateDeviceOrgParam deviceOrg);
}
