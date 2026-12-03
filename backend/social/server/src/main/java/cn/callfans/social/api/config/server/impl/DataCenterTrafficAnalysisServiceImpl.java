package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.DataOverviewTrafficAnalysis;
import cn.callfans.social.api.config.server.mapper.DataCenterTrafficAnalysisMapper;
import cn.callfans.social.api.config.api.service.IDataCenterTrafficAnalysisService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class DataCenterTrafficAnalysisServiceImpl extends ServiceImpl<DataCenterTrafficAnalysisMapper, DataOverviewTrafficAnalysis> implements IDataCenterTrafficAnalysisService {
}
