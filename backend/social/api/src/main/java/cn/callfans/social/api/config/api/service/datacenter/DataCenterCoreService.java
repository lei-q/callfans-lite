package cn.callfans.social.api.config.api.service.datacenter;

import cn.callfans.social.api.config.api.dto.datacenter.*;
import cn.callfans.social.api.config.api.dto.record.RecordLastFindAppDTO;
import cn.callfans.social.api.config.api.vo.AccountGroupVO;
import cn.callfans.social.api.config.api.vo.Points.*;
import cn.callfans.social.api.config.api.vo.record.RecordLastFindAppVO;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.List;

public interface DataCenterCoreService {

    /**
     * 查询账号数据分页
     *
     * @param dto 查询参数
     * @return 结果
     */
    Page<AccountDataVO> findAccountDataPage(AccountsDataFindDTO dto);

    /**
     * 社群信息份分页查询
     * @param dto
     * @return
     */
    Page<AnalysisDataVO> findAnalysisDataPage(AnalysisDataPageDTO dto);

    /**
     * 添加记录上次选择的app
     *
     * @param dto 添加参数
     */
    void addRecordLastSelectApp(RecordLastFindAppDTO dto);

    /**
     * 记录上次选择的app
     *
     * @return 结果
     */
    RecordLastFindAppVO recordLastSelectApp();

    /**
     * 查询账号数据总数
     *
     * @param dto 查询参数
     * @return 结果
     */
    AccountsTotalDataVO findAccountsTotalData(AccountsTotalDataFindDTO dto);

    /**
     * 查询账号热帖数据
     *
     * @param dto 查询参数
     * @return 结果
     */
    Page<AccountHotPostDataVO> findAccountHotPostDataPage(AccountsDataFindDTO dto);

    /**
     * 查询账号其他数据
     *
     * @param dto 查询参数
     * @return 结果
     */
    Page<AccountHotPostDataVO> findAccountOtherDataPage(AccountsOtherDataFindDTO dto);

    /**
     * 导出数据
     *
     * @param response 响应
     */
    void exportData(HttpServletResponse response, AccountsDataExportDTO dto);

    /**
     * 导出热帖数据
     *
     * @param response 响应
     * @param dto      查询参数
     */
    void exportHotPostData(HttpServletResponse response, AccountsHosPostExportDTO dto);

    /**
     * 导出其他数据
     *
     * @param response 响应
     * @param dto      查询参数
     */
    void exportOtherData(HttpServletResponse response, AccountsHosPostExportDTO dto);

    /**
     * 锁定数据
     * @param dto 查询参数
     */
    void lockData(AccountsDataLockOrUnlockDTO dto);

    /**
     * 解锁数据
     * @param dto 查询参数
     */
    void unlockData(AccountsDataLockOrUnlockDTO dto);

    /**
     * 添加备注
     * @param dto 添加参数
     */
    void addRemark(AddRemarkDTO dto);

    /**
     * 查询酷安数据
     * @param dto 查询参数
     * @return 结果
     */
    Page<CoolApkDataVO> findCoolApkDataPage(CoolApkDataDTO dto);

    /**
     * 导出酷安数据
     * @param response 响应
     * @param dto 查询参数
     */
    void exportCoolApkData(HttpServletResponse response, AccountsHosPostExportDTO dto);

    /**
     * 根据分析id获取原始信息
     * @param analysisId
     * @return
     */
    String getAnalysisMsgById(String analysisId);

    /**
     * 根据分析id获取报告或过程
     * @param reportId
     * @return
     */
    String getAnalysisReportById(String reportId, Boolean reportType);


    /**
     * 导出社群分析报告
     * @param response 响应
     * @param reportId 查询参数
     * @param reportType
     */
    void downloadAnalysisData(HttpServletResponse response, String reportId, Integer reportType) throws IOException;

    /**
     * 分析社群数据
     * @param dto
     */
    void analysisDate(AnalysisDataDTO dto);

    /**
     * 获取分析报告分页信息
     * @param reportListDTO
     * @return
     */
    IPage<AnalysisReportVO> findAnalysisReportList(AnalysisReportListDTO reportListDTO);

    /**
     * 下载社群数据
     * @param response
     * @param dto
     */
    void exportAnalysisData(HttpServletResponse response, AnalysisDataExportDTO dto) throws IOException;

    /**
     * 获取账号分组信息
     * @param accountId
     * @return
     */
    List<AccountGroupVO> listAccountGroupById(String accountId);
}
