package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.dto.datacenter.AnalysisDataPageDTO;
import cn.callfans.social.api.config.api.vo.AccountGroupVO;
import cn.callfans.social.api.config.api.vo.Points.AnalysisDataVO;
import cn.callfans.social.api.config.api.entities.AnalysisDataExport;
import cn.callfans.social.api.config.api.entities.InternetPublicOpinionAnalysis;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * <p>
 * 社群信息表 Mapper 接口
 * </p>
 *
 * @author test
 * @since 2026-02-03
 */
public interface InternetPublicOpinionAnalysisMapper extends BaseMapper<InternetPublicOpinionAnalysis> {

    IPage<AnalysisDataVO> pageList(@Param("con") AnalysisDataPageDTO dto, @Param("sortFields") Map<String, String> sortFields, @Param("lockIds")List<String> lockIds);

    Page<AnalysisDataVO> selectAnalysisPage(@Param("page") Page<AnalysisDataVO> page,
                                            @Param("suiteIds") List<String> suiteIds,
                                            @Param("appId") String appId,
                                            @Param("groupName") String groupName,
                                            @Param("tag") String tag,
                                            @Param("accountName") String accountName,
                                            @Param("deviceInfo") String deviceInfo,
                                            @Param("startTime") LocalDateTime startTime,
                                            @Param("endTime") LocalDateTime endTime,
                                            @Param("lockIds") List<String> lockIds,
                                            @Param("sortFields") Map<String, String> sortFields,
                                            @Param("deleteIds") List<String> deleteIds);

    List<AccountGroupVO> getAccountGroupListByAccId(@Param("accId") String accId);

    List<AnalysisDataExport> selectAnalysisByAnalysisIds(@Param("analysisIds") List<String> analysisIds);
}
