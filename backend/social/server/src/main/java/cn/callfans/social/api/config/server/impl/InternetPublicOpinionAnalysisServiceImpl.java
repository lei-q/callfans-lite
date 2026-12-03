package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.InternetPublicOpinionAnalysis;
import cn.callfans.social.api.config.server.mapper.InternetPublicOpinionAnalysisMapper;
import cn.callfans.social.api.config.api.service.IInternetPublicOpinionAnalysisService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 社群信息表 服务实现类
 * </p>
 *
 * @author test
 * @since 2026-02-03
 */
@Service
@DS(DB.CS)

public class InternetPublicOpinionAnalysisServiceImpl extends ServiceImpl<InternetPublicOpinionAnalysisMapper, InternetPublicOpinionAnalysis> implements IInternetPublicOpinionAnalysisService {

}
