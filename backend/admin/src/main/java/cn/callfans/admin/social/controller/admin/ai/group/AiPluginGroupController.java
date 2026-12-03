package cn.callfans.admin.social.controller.admin.ai.group;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.ai.group.AiPluginGroupQueryDTO;
import cn.callfans.social.api.config.api.dto.ai.group.AiPluginGroupRemoveDTO;
import cn.callfans.social.api.config.api.dto.ai.group.AiPluginGroupUpdateDTO;
import cn.callfans.social.api.config.api.service.ai.group.AiGroupService;
import cn.callfans.social.api.config.api.vo.ai.group.AiPluginGroupVO;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * AI插件分组管理前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/ai-plugin-group")
public class AiPluginGroupController {
    @Resource
    private AiGroupService aiGroupService;

    /**
     * 查询插件分组列表
     *
     * @param dto 查询条件
     * @return 插件分组列表
     */
    @PostMapping("/list")
    public AjaxResult<List<AiPluginGroupVO>> selectPluginGroups(@RequestBody AiPluginGroupQueryDTO dto) {
        List<AiPluginGroupVO> aiPluginGroupVOS = aiGroupService.selectPluginGroups(dto);
        return AjaxResult.success(aiPluginGroupVOS);
    }

    /**
     * 移除插件分组
     *
     * @param dto 插件分组信息
     * @return 移除结果
     */
    @DeleteMapping("/remove")
    public AjaxResult<?> deletePluginGroup(@RequestBody AiPluginGroupRemoveDTO dto) {
        aiGroupService.deletePluginGroup(dto);
        return AjaxResult.success();
    }

    /**
     * 修改插件分组名称
     *
     * @param dto 插件分组信息
     * @return 修改结果
     */
    @PutMapping("/update")
    public AjaxResult<?> updatePluginGroup(@Valid @RequestBody AiPluginGroupUpdateDTO dto) {
        aiGroupService.updatePluginGroup(dto);
        return AjaxResult.success();
    }
}
