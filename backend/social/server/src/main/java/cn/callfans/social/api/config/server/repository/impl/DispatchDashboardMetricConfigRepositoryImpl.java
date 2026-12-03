package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchDashboardMetricConfig;
import cn.callfans.social.api.config.api.repository.DispatchDashboardMetricConfigRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchDashboardMetricConfigRepositoryImpl extends BaseRepositoryImpl<DispatchDashboardMetricConfig> implements DispatchDashboardMetricConfigRepository {
    @Override
    public BaseMapper<DispatchDashboardMetricConfig> getMapper() {
        return buildMapper(DispatchDashboardMetricConfig.class);
    }

    @Override
    public IService<DispatchDashboardMetricConfig> getService() {
        return buildService(DispatchDashboardMetricConfig.class);
    }
}
