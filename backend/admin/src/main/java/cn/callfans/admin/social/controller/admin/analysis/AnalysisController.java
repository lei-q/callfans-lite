package cn.callfans.admin.social.controller.admin.analysis;

import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.analysis.AnalysisUpdateDTO;
import cn.callfans.social.api.config.api.repository.AnalysisCharacterSettingRepository;
import cn.callfans.social.api.config.api.vo.analysis.AnalysisSettingListVO;
import cn.callfans.social.api.config.api.entities.InternetPublicOpinionAnalysis;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.toolkit.ChainWrappers;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 分析 Agent 设置
 *
 * @author Harman/Kardon
 * @since 2026年01月30日 17:18
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@RestController
@RequestMapping("/social/analysis")
@Slf4j
public class AnalysisController {

    @Resource
    private AnalysisCharacterSettingRepository characterSettingRepository;

    /**
     * 获取所有分析 Agent 设置列表
     *
     * @return 设置列表
     */
    @GetMapping("/setting/list")
    public AjaxResult<List<AnalysisSettingListVO>> getSetting() {
        return AjaxResult.success(PropertyUtils.copy(characterSettingRepository.list(), AnalysisSettingListVO.class));
    }


    /**
     * 更新分析 Agent 设置
     *
     * @param setting 更新参数
     * @return 结果
     */
    @PostMapping("/update")
    public AjaxResult<?> updateSetting(@RequestBody AnalysisUpdateDTO setting) {
        characterSettingRepository.updateSetting(setting);
        return AjaxResult.success();
    }
}
