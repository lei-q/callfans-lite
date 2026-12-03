package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.repository.DispatchEventDeviceRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchEventDeviceRepositoryImpl extends BaseRepositoryImpl<DispatchEventDevice> implements DispatchEventDeviceRepository {
    @Override
    public BaseMapper<DispatchEventDevice> getMapper() {
        return buildMapper(DispatchEventDevice.class);
    }

    @Override
    public IService<DispatchEventDevice> getService() {
        return buildService(DispatchEventDevice.class);
    }
}
