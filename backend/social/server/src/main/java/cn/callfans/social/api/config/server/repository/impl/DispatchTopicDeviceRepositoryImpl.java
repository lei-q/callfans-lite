package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.repository.DispatchTopicDeviceRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchTopicDeviceRepositoryImpl extends BaseRepositoryImpl<DispatchTopicDevice> implements DispatchTopicDeviceRepository {
    @Override
    public BaseMapper<DispatchTopicDevice> getMapper() {
        return buildMapper(DispatchTopicDevice.class);
    }

    @Override
    public IService<DispatchTopicDevice> getService() {
        return buildService(DispatchTopicDevice.class);
    }
}
