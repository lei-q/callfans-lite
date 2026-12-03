package cn.callfans.social.api.config.server.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.service.IDispatchTopicDeviceService;
import cn.callfans.social.api.config.server.mapper.DispatchTopicDeviceMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchTopicDeviceServiceImpl extends ServiceImpl<DispatchTopicDeviceMapper, DispatchTopicDevice> implements IDispatchTopicDeviceService {
}
