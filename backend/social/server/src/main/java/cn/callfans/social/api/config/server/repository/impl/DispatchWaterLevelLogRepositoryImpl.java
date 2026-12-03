package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchWaterLevelLog;
import cn.callfans.social.api.config.api.repository.DispatchWaterLevelLogRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchWaterLevelLogRepositoryImpl extends BaseRepositoryImpl<DispatchWaterLevelLog> implements DispatchWaterLevelLogRepository {
    @Override
    public BaseMapper<DispatchWaterLevelLog> getMapper() {
        return buildMapper(DispatchWaterLevelLog.class);
    }

    @Override
    public IService<DispatchWaterLevelLog> getService() {
        return buildService(DispatchWaterLevelLog.class);
    }
}
