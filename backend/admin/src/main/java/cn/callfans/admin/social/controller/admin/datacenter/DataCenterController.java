package cn.callfans.admin.social.controller.admin.datacenter;

import cn.callfans.commons.constants.ServiceStatus;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.datacenter.PointsFindDTO;
import cn.callfans.social.api.config.api.dto.datacenter.*;
import cn.callfans.social.api.config.api.dto.record.RecordLastFindAppDTO;
import cn.callfans.social.api.config.api.service.datacenter.DataCenterCoreService;
import cn.callfans.social.api.config.api.service.measure.PointService;
import cn.callfans.social.api.config.api.vo.Points.*;
import cn.callfans.social.api.config.api.vo.record.RecordLastFindAppVO;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.LocaleResolver;

import java.io.IOException;
import java.util.Locale;

/**
 * 数据中心控制器
 */
@RestController
@RequestMapping("/social/datacenter")
@Slf4j
public class DataCenterController {

    @Resource
    private PointService pointService;

    @Resource
    private DataCenterCoreService dataCenterCoreService;

    @Resource
    private MessageSource messageSource;

    @Resource
    private LocaleResolver localeResolver;

    /**
     * 获取当前语言环境
     */
    private Locale getCurrentLocale(HttpServletRequest request) {
        return localeResolver.resolveLocale(request);
    }

    /**
     * 查询测点数据
     *
     * @param pointsFindDTO 查询条件
     * @return 结果
     */
    @PostMapping("/points")
    public AjaxResult<PointsVO> findPoints(@RequestBody PointsFindDTO pointsFindDTO) {
        PointsVO points = pointService.findPoints(pointsFindDTO);
        return AjaxResult.success(points);
    }

    /**
     * 新增上次选择的 app
     *
     * @param dto app 信息
     * @return 结果
     */
    @PostMapping("/add-app")
    public AjaxResult<?> addRecordLastSelectApp(@RequestBody RecordLastFindAppDTO dto) {
        dataCenterCoreService.addRecordLastSelectApp(dto);
        return AjaxResult.success();
    }

    /**
     * 查询上次选择的app
     *
     * @return 结果
     */
    @GetMapping("/last-app")
    public AjaxResult<RecordLastFindAppVO> recordLastSelectApp() {
        RecordLastFindAppVO recordLastFindAppVO = dataCenterCoreService.recordLastSelectApp();
        return AjaxResult.success(recordLastFindAppVO);
    }

    /**
     * 保存所勾选的测点
     *
     * @param pointsSaveDTO 保存测点数据
     * @return 结果
     */
    @PostMapping("/save-points")
    public AjaxResult<?> savePoints(@RequestBody PointsSaveDTO pointsSaveDTO) {
        pointService.savePoints(pointsSaveDTO);
        return AjaxResult.success();
    }

    /**
     * 查询用户自定义测点
     *
     * @param dto 查询条件
     * @return 结果
     */

    @PostMapping("/custom-points")
    public AjaxResult<PointsVO> customPoints(@RequestBody PointsFindDTO dto) {
        PointsVO customPoints = pointService.customPoints(dto);
        return AjaxResult.success(customPoints);
    }


    /**
     * 查询账号数据分页
     *
     * @param dto 查询条件
     * @return 结果
     */
    @PostMapping("/account-page")
    public AjaxResult<Page<AccountDataVO>> findAccountDataPage(@RequestBody AccountsDataFindDTO dto) {
        Page<AccountDataVO> page = dataCenterCoreService.findAccountDataPage(dto);
        return AjaxResult.success(page);
    }

    /**
     * 查询账号热帖数据分页
     *
     * @param dto 查询条件
     * @return 结果
     */
    @PostMapping("/hot-post-page")
    public AjaxResult<Page<AccountHotPostDataVO>> findAccountHotPostDataPage(@RequestBody AccountsDataFindDTO dto) {
        Page<AccountHotPostDataVO> page = dataCenterCoreService.findAccountHotPostDataPage(dto);
        return AjaxResult.success(page);
    }

    /**
     * 查询账号其他数据分页
     *
     * @param dto 查询条件
     * @return 结果
     */
    @PostMapping("/other-page")
    public AjaxResult<Page<AccountHotPostDataVO>> findAccountOtherDataPage(@RequestBody AccountsOtherDataFindDTO dto) {
        Page<AccountHotPostDataVO> page = dataCenterCoreService.findAccountOtherDataPage(dto);
        return AjaxResult.success(page);
    }

    /**
     * 账号数据总计
     *
     * @param dto 账号数据总计查询条件
     * @return 账号数据总计结果
     */
    @PostMapping("/account-total")
    public AjaxResult<AccountsTotalDataVO> findAccountsTotalData(@RequestBody AccountsTotalDataFindDTO dto) {
        AccountsTotalDataVO vo = dataCenterCoreService.findAccountsTotalData(dto);
        return AjaxResult.success(vo);
    }

    /**
     * 导出账号数据
     *
     * @param response HTTP 响应
     * @param dto 查询条件
     */
    @PostMapping("/account-export")
    public void exportAccountData(HttpServletResponse response, @RequestBody AccountsDataExportDTO dto) {
        dataCenterCoreService.exportData(response, dto);
    }

    /**
     * 导出账号热帖数据
     *
     * @param response HTTP 响应
     * @param dto 查询条件
     */
    @PostMapping("/hot-post-export")
    public void exportHotPostData(HttpServletResponse response, @RequestBody AccountsHosPostExportDTO dto) {
        dataCenterCoreService.exportHotPostData(response, dto);
    }

    /**
     * 导出其他数据
     *
     * @param response HTTP 响应
     * @param dto 查询条件
     */
    @PostMapping("/other-export")
    public void exportOtherData(HttpServletResponse response, @RequestBody AccountsHosPostExportDTO dto) {
        dataCenterCoreService.exportOtherData(response, dto);
    }

    /**
     * 锁定数据
     *
     * @param dto 锁定数据参数
     * @return 结果
     */
    @PostMapping("/lock")
    public AjaxResult<?> lockData(@RequestBody AccountsDataLockOrUnlockDTO dto) {
        dataCenterCoreService.lockData(dto);
        return AjaxResult.success();
    }

    /**
     * 解锁数据
     *
     * @param dto 解锁数据参数
     * @return 结果
     */
    @PostMapping("/unlock")
    public AjaxResult<?> unlockData(@RequestBody AccountsDataLockOrUnlockDTO dto) {
        dataCenterCoreService.unlockData(dto);
        return AjaxResult.success();
    }

    /**
     * 添加备注
     *
     * @param dto 添加备注参数
     * @return 结果
     */
    @PostMapping("/add-remark")
    public AjaxResult<?> addRemark(@RequestBody AddRemarkDTO dto) {
        dataCenterCoreService.addRemark(dto);
        return AjaxResult.success();
    }

    /**
     * 酷安数据分页
     *
     * @param dto 查询参数
     * @return 结果
     */
    @PostMapping("/cool-page")
    public AjaxResult<Page<CoolApkDataVO>> findCoolApkDataPage(@RequestBody CoolApkDataDTO dto) {
        Page<CoolApkDataVO> page = dataCenterCoreService.findCoolApkDataPage(dto);
        return AjaxResult.success(page);
    }

    /**
     * 酷安数据导出
     *
     * @param response HTTP 响应
     * @param dto 查询参数
     */
    @PostMapping("/cool-export")
    public void exportCoolApkData(HttpServletResponse response, @RequestBody AccountsHosPostExportDTO dto) {
        dataCenterCoreService.exportCoolApkData(response, dto);
    }

    /**
     * 社群信息分页查询
     *
     * @param dto 查询参数
     * @return 分页结果
     */
    @PostMapping("/analysis-page")
    public AjaxResult<Page<AnalysisDataVO>> findAnalysisDataPage(@RequestBody AnalysisDataPageDTO dto) {
        return AjaxResult.success(dataCenterCoreService.findAnalysisDataPage(dto));
    }

    /**
     * 社群分析过程查询
     *
     * @param dto 查询参数
     * @return 分页结果
     */
    @PostMapping("/analysis-list")
    public AjaxResult<IPage<AnalysisReportVO>> findAnalysisReportList(@RequestBody AnalysisReportListDTO dto) {
        return AjaxResult.success(dataCenterCoreService.findAnalysisReportList(dto));
    }

    /**
     * 触发社群信息分析
     *
     * @param dto 分析参数
     * @return 结果
     */
    @PostMapping("/analysis")
    public AjaxResult<Page<AnalysisDataVO>> analysisData(@RequestBody AnalysisDataDTO dto) {
        dataCenterCoreService.analysisDate(dto);
        return AjaxResult.success();
    }

    /**
     * 获取原始分析消息
     *
     * @param analysisId 分析 ID
     * @return 消息内容
     */
    @GetMapping("/analysis-msg/{analysisId}")
    public AjaxResult<String> getAnalysisMsg(@PathVariable String analysisId) {
        return AjaxResult.success(dataCenterCoreService.getAnalysisMsgById(analysisId));
    }

    /**
     * 获取分析过程或报告消息
     *
     * @param processId 过程 ID
     * @param report false 过程 / true 结果
     * @return 消息内容
     */
    @GetMapping("/analysis-process/{processId}/{report}")
    public AjaxResult<String> getAnalysisReport(@PathVariable String processId, @PathVariable Boolean report) {
        return AjaxResult.success(ServiceStatus.SUCCESS, dataCenterCoreService.getAnalysisReportById(processId, report));
    }

    /**
     * 下载社群信息
     *
     * @param response HTTP 响应
     * @param dto 查询参数
     */
    @PostMapping("/analysis-export")
    public void exportAnalysisData(HttpServletResponse response, @RequestBody AnalysisDataExportDTO dto) throws IOException {
        dataCenterCoreService.exportAnalysisData(response, dto);
    }
    /**
     * 社群分析报告导出
     *
     * @param response HTTP 响应
     * @param processId 过程 ID
     * @param report 0 过程 / 1 结果
     */
    @GetMapping("/analysis-download/{processId}/{report}")
    public void downloadAnalysisData(HttpServletResponse response, @PathVariable String processId, @PathVariable Integer report) throws IOException {
        dataCenterCoreService.downloadAnalysisData(response, processId, report);
    }
}