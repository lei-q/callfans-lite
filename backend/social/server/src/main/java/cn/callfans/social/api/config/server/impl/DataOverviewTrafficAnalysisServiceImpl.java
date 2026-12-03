package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.DataOverviewTrafficAnalysis;
import cn.callfans.social.api.config.server.mapper.DataCenterOverviewMapper;
import cn.callfans.social.api.config.api.service.IDataOverviewTrafficAnalysisService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class DataOverviewTrafficAnalysisServiceImpl extends ServiceImpl<DataCenterOverviewMapper, DataOverviewTrafficAnalysis> implements IDataOverviewTrafficAnalysisService {
}
