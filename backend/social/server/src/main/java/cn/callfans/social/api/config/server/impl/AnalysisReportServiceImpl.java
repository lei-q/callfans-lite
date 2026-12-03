package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AnalysisReport;
import cn.callfans.social.api.config.server.mapper.AnalysisReportMapper;
import cn.callfans.social.api.config.api.service.IAnalysisReportService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author leiqiang
 * @since 2026-01-27
 */
@Service
@DS(DB.CS)

public class AnalysisReportServiceImpl extends ServiceImpl<AnalysisReportMapper, AnalysisReport> implements IAnalysisReportService {

}
