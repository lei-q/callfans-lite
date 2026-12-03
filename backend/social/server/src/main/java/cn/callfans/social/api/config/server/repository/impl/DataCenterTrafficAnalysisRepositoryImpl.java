package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.DataCenterTrafficAnalysisRepository;
import cn.callfans.social.api.config.api.entities.DataOverviewTrafficAnalysis;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class DataCenterTrafficAnalysisRepositoryImpl extends BaseRepositoryImpl<DataOverviewTrafficAnalysis> implements DataCenterTrafficAnalysisRepository {
    @Override
    public BaseMapper<DataOverviewTrafficAnalysis> getMapper() {
        return buildMapper(DataOverviewTrafficAnalysis.class);
    }

    @Override
    public IService<DataOverviewTrafficAnalysis> getService() {
        return buildService(DataOverviewTrafficAnalysis.class);
    }
}
