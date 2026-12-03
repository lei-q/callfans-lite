package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AnalysisReportRepository;
import cn.callfans.social.api.config.api.entities.AnalysisReport;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;


@Service
@DS(DB.CS)

public class AnalysisReportRepositoryImpl extends BaseRepositoryImpl<AnalysisReport> implements AnalysisReportRepository {



    @Override
    public BaseMapper<AnalysisReport> getMapper() {
        return buildMapper(AnalysisReport.class);
    }

    @Override
    public IService<AnalysisReport> getService() {
        return buildService(AnalysisReport.class);
    }
}
