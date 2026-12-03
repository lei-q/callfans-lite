package cn.callfans.admin.social.controller.admin.material.label.group;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupAddOrCancelDTO;
import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupDelDTO;
import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupSaveDTO;
import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupUpdateDTO;
import cn.callfans.social.api.config.api.service.material.GroupService;
import cn.callfans.social.api.config.api.vo.material.label.group.LabelGroupVO;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;


/**
 * 标签群组前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/label/group")
public class LabelGroupController {

    @Resource
    private GroupService groupService;

    /**
     * 查询群组集合
     *
     * @return 结果
     */
    @GetMapping("/list")
    public AjaxResult<List<LabelGroupVO>> findMaterialGroup() {
        List<LabelGroupVO> labelGroupVOS = groupService.findMaterialGroup();
        return AjaxResult.success(labelGroupVOS);
    }

    /**
     * 保存群组
     *
     * @param labelGroupSaveDTO 保存标签群组参数
     * @return 结果
     */
    @PostMapping("/save")
    public AjaxResult<?> saveMaterialGroup(@RequestBody LabelGroupSaveDTO labelGroupSaveDTO) {
        groupService.saveMaterialGroup(labelGroupSaveDTO);
        return AjaxResult.success();
    }

    /**
     * 删除群组
     *
     * @param labelGroupDelDTO 删除标签群组参数
     * @return 结果
     */
    @DeleteMapping("/del")
    public AjaxResult<?> deleteMaterialGroup(@RequestBody LabelGroupDelDTO labelGroupDelDTO) {
        groupService.deleteMaterialGroup(labelGroupDelDTO);
        return AjaxResult.success();
    }

    /**
     * 新增标签和群组关联关系
     *
     * @param labelGroupAddOrCancelDTO 标签和标签群组关联关系参数
     * @return 结果
     */
    @PostMapping("/add")
    public AjaxResult<?> saveLabelGroup(@RequestBody LabelGroupAddOrCancelDTO labelGroupAddOrCancelDTO) {
        groupService.saveLabelGroup(labelGroupAddOrCancelDTO);
        return AjaxResult.success();
    }

    /**
     * 取消标签和群组关联关系
     *
     * @param labelGroupAddOrCancelDTO 标签和标签群组关联关系参数
     * @return 结果
     */
    @PostMapping("/cancel")
    public AjaxResult<?> cancelLabelGroup(@RequestBody LabelGroupAddOrCancelDTO labelGroupAddOrCancelDTO) {
        groupService.cancelLabelGroup(labelGroupAddOrCancelDTO);
        return AjaxResult.success();
    }

    /**
     * 修改群组名称
     *
     * @param labelGroupUpdateDTO 修改标签参数
     * @return 结果
     */
    @PutMapping("/update")
    public AjaxResult<?> updateMaterialGroupName(@RequestBody LabelGroupUpdateDTO labelGroupUpdateDTO) {
        groupService.updateMaterialGroupName(labelGroupUpdateDTO);
        return AjaxResult.success();
    }

    /**
     * 查询群组下标签数量
     *
     * @return 结果
     */
    @GetMapping("/total")
    public AjaxResult<Map<String, String>> findGroupNum() {
        Map<String, String> groupNumVO = groupService.findLabelNum();
        return AjaxResult.success(groupNumVO);
    }
}
