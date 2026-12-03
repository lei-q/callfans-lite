package cn.callfans.social.api.config.server.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.service.IDispatchEventDeviceService;
import cn.callfans.social.api.config.server.mapper.DispatchEventDeviceMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchEventDeviceServiceImpl extends ServiceImpl<DispatchEventDeviceMapper, DispatchEventDevice> implements IDispatchEventDeviceService {
}
