package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.dto.task.DeviceAccountDTO;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;


/**
 * <p>
 * 设备组关联关系表 Mapper 接口
 * </p>
 *
 * @author author
 * @since 2024-07-11
 */
public interface MobileSuiteOrgMapper extends BaseMapper<MobileSuiteOrg> {

    DeviceAccountDTO listDeviceAcc(String deviceId, String appId);
}
