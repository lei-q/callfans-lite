package cn.callfans.mobile.server.impl.device;


import cn.callfans.mobile.api.service.device.IDeviceAccountService;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.callfans.mobile.api.entities.DeviceAccountOrg;
import cn.callfans.mobile.server.impl.device.mapper.DeviceAccountOrgMapper;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

/**
 * @描述：账号与设备关联关系表服务实现
 * @创建人： Harman/Kardon
 * @创建时间： 2024年05月09日 11:40
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class DeviceAccountServiceImpl extends ServiceImpl<DeviceAccountOrgMapper, DeviceAccountOrg> implements IDeviceAccountService {

}
