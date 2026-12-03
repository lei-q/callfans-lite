package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchDevicePoolRepositoryImpl extends BaseRepositoryImpl<DispatchDevicePool> implements DispatchDevicePoolRepository {
    @Override
    public BaseMapper<DispatchDevicePool> getMapper() {
        return buildMapper(DispatchDevicePool.class);
    }

    @Override
    public IService<DispatchDevicePool> getService() {
        return buildService(DispatchDevicePool.class);
    }
}

