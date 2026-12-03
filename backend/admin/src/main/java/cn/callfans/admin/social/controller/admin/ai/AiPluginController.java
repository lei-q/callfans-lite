package cn.callfans.admin.social.controller.admin.ai;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.ai.AiPluginSaveDTO;
import cn.callfans.social.api.config.api.dto.ai.AiPluginScoringDTO;
import cn.callfans.social.api.config.api.dto.ai.AiPluginShelveDTO;
import cn.callfans.social.api.config.api.dto.ai.AiPluginUpdateDTO;
import cn.callfans.social.api.config.api.service.ai.AiService;
import cn.callfans.social.api.config.api.vo.ai.AiPluginDelDTO;
import cn.callfans.social.api.config.api.vo.ai.AiPluginPopularVO;
import cn.callfans.social.api.config.api.vo.ai.AiPluginVO;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * AI插件管理前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/ai-plugin")
public class AiPluginController {

    @Resource
    private AiService aiService;

    /**
     * 获取热门插件列表
     * @return 插件列表
     */
    @GetMapping("/popular")
    public AjaxResult<List<AiPluginPopularVO>> popularPlugin() {
        List<AiPluginPopularVO> aiPluginVOs = aiService.popularPlugin();
        return AjaxResult.success(aiPluginVOs);
    }

    /**
     * 获取插件列表
     * @return 插件列表
     */
    @GetMapping("/list")
    public AjaxResult<AiPluginVO> selectPlugins() {
        AiPluginVO aiPluginVO = aiService.selectPlugins();
        return AjaxResult.success(aiPluginVO);
    }

    /**
     * 保存插件信息
     * @param dto 插件信息
     * @return 保存结果
     */
    @PostMapping("/save")
    public AjaxResult<?> saveAiPlugin(@Valid @RequestBody AiPluginSaveDTO dto) {
        aiService.saveAiPlugin(dto);
        return AjaxResult.success();
    }

    /**
     * 查询待上架的插件列表
     * @return 插件列表
     */
    @GetMapping("/list/offshelve")
    public AjaxResult<List<AiPluginPopularVO>> selectOffshelvePlugins() {
        List<AiPluginPopularVO> aiPluginVOs = aiService.selectOffshelvePlugins();
        return AjaxResult.success(aiPluginVOs);
    }

    /**
     * 修改插件信息
     * @param dto 修改的插件信息
     * @return 修改结果
     */
    @PutMapping("/update")
    public AjaxResult<?> updateAiPlugin(@RequestBody AiPluginUpdateDTO dto) {
        aiService.updateAiPlugin(dto);
        return AjaxResult.success();
    }

    /**
     * 批量上架插件
     * @param dto 上架的插件信息
     * @return 上架结果
     */
    @PutMapping("/shelve")
    public AjaxResult<?> shelveAiPlugin(@RequestBody AiPluginShelveDTO dto) {
        aiService.shelveAiPlugin(dto);
        return AjaxResult.success();
    }

    /**
     * 评分插件
     * @param dto 评分信息
     * @return 评分结果
     */
    @PutMapping("/scoring")
    public AjaxResult<?> scoringAiPlugin(@RequestBody AiPluginScoringDTO dto) {
        aiService.scoringAiPlugin(dto);
        return AjaxResult.success();
    }

    /**
     * 移除插件
     * @param dto 移除的插件信息
     * @return 移除结果
     */
    @DeleteMapping("/delete")
    public AjaxResult<?> deleteAiPlugin(@RequestBody AiPluginDelDTO dto) {
        aiService.deleteAiPlugin(dto);
        return AjaxResult.success();
    }
}
