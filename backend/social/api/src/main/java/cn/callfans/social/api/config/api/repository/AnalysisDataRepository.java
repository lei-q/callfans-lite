package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.dto.datacenter.AnalysisDataPageDTO;
import cn.callfans.social.api.config.api.vo.AccountGroupVO;
import cn.callfans.social.api.config.api.vo.Points.AnalysisDataVO;
import cn.callfans.social.api.config.api.entities.AnalysisDataExport;
import cn.callfans.social.api.config.api.entities.InternetPublicOpinionAnalysis;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;


public interface AnalysisDataRepository extends BaseRepository<InternetPublicOpinionAnalysis>{

    IPage<AnalysisDataVO> page(AnalysisDataPageDTO pageDTO, List<String> lockIdsFromRedis);

    Page<AnalysisDataVO> findPage(Page<AnalysisDataVO> page, List<String> suiteIds,String appId, String groupName, String tag, String accountName, String deviceInfo, LocalDateTime startTime,
                                  LocalDateTime endTime, List<String> lockIds, Map<String, String> sortFields, List<String> deleteIds);

    List<AccountGroupVO> getAccountGroupsByAccId(String accId);

    List<AnalysisDataExport> getAnalysisDataByAnalysisIds(List<String> analysisIds);
}
