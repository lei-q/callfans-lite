package cn.callfans.social.api.config.server.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchDashboardMetricConfig;
import cn.callfans.social.api.config.api.service.IDispatchDashboardMetricConfigService;
import cn.callfans.social.api.config.server.mapper.DispatchDashboardMetricConfigMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchDashboardMetricConfigServiceImpl extends ServiceImpl<DispatchDashboardMetricConfigMapper, DispatchDashboardMetricConfig> implements IDispatchDashboardMetricConfigService {
}
