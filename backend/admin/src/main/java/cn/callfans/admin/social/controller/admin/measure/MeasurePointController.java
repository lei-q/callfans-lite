package cn.callfans.admin.social.controller.admin.measure;

import cn.callfans.commons.annotation.DataScope;
import cn.callfans.commons.aspectj.DataScopeParams;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointDTO;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointDataDTO;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointHotPostDTO;
import cn.callfans.social.api.config.api.service.measure.PointService;
import cn.callfans.social.api.config.api.vo.account.AccountDataInfoVO;
import cn.callfans.social.api.config.api.vo.account.AccountHotPostVO;
import cn.callfans.social.api.config.api.vo.measure.MeasurePointVO;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 账号数据信息前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/measure")
public class MeasurePointController {

    @Resource
    private PointService pointService;

    /**
     * 查询测点
     *
     * @param appId 应用ID
     * @return 结果
     */
    @GetMapping("/point")
    public AjaxResult<MeasurePointVO> findMeasurePoint(@RequestParam("appId") String appId) {
        MeasurePointVO measurePointVO = pointService.findMeasurePoint(appId);
        return AjaxResult.success(measurePointVO);
    }

    /**
     * 查询总数据信息
     *
     * @param appId 应用ID
     * @param dsp 数据权限参数
     * @return 结果
     */
    @DataScope
    @GetMapping("/info")
    public AjaxResult<AccountDataInfoVO> findAccountInfo(@RequestParam("appId") String appId, DataScopeParams dsp) {
        AccountDataInfoVO accountInfoVO = pointService.findAccountInfo(appId, dsp);
        return AjaxResult.success(accountInfoVO);
    }

    /**
     * 账号信息总览
     *
     * @param measurePointDataDTO 参数
     * @param asp 数据权限参数
     * @return 结果
     */
    @DataScope
    @PostMapping("/overview")
    public AjaxResult<Map<String, Map<String, Integer>>> findAccountOverViewInfo(@RequestBody MeasurePointDataDTO measurePointDataDTO, DataScopeParams asp) {
        Map<String, Map<String, Integer>> measurePointDataVO = pointService.findAccountOverViewInfo(measurePointDataDTO, asp);
        return AjaxResult.success(measurePointDataVO);
    }

    /**
     * 账号年月日数据统计
     *
     * @param measurePointDTO 参数
     * @return 结果
     */
    @PostMapping("/accountInfo")
    public AjaxResult<Map<String, Map<String, Integer>>> findAccountOverView(@RequestBody MeasurePointDTO measurePointDTO) {
        Map<String, Map<String, Integer>> dataMap = pointService.findAccountOverView(measurePointDTO);
        return AjaxResult.success(dataMap);
    }

    /**
     * 查询账号热帖
     * @param measurePointHotPostDTO 参数
     * @return 结果
     */
    @PostMapping("/hotPost")
    public AjaxResult<AccountHotPostVO> findAccountHotPost(@RequestBody MeasurePointHotPostDTO measurePointHotPostDTO) {
        AccountHotPostVO accountHotPostVO = pointService.findAccountHotPost(measurePointHotPostDTO);
        return AjaxResult.success(accountHotPostVO);
    }
}
