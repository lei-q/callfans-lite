package cn.callfans.admin.social.controller.admin.material.label;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.material.label.FindLabelDTO;
import cn.callfans.social.api.config.api.dto.material.label.MaterialLabelAddOrCancelDTO;
import cn.callfans.social.api.config.api.dto.material.label.MaterialLabelFindDTO;
import cn.callfans.social.api.config.api.dto.material.label.MaterialLabelSaveDTO;
import cn.callfans.social.api.config.api.service.material.LabelService;
import cn.callfans.social.api.config.api.vo.material.label.MaterialLabelAddVO;
import cn.callfans.social.api.config.api.vo.material.label.MaterialLabelNumVO;
import cn.callfans.social.api.config.api.vo.material.label.MaterialLabelVO;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 素材标签前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/material/label")
public class MaterialLabelController {

    @Resource
    private LabelService labelService;


    /**
     * 根据枚举值或群组id查询标签集合
     *
     * @param materialLabelFindDTO 素材标签
     * @return 结果
     */
    @PostMapping("list")
    public AjaxResult<List<MaterialLabelVO>> findMaterialLabelByGroupIdAndLabelEnum(@RequestBody MaterialLabelFindDTO materialLabelFindDTO) {
        List<MaterialLabelVO> materialLabelVO = labelService.findMaterialLabelByGroupIdAndLabelEnum(materialLabelFindDTO);
        return AjaxResult.success(materialLabelVO);
    }

    /**
     * 保存素材标签
     *
     * @param materialLabelSaveDTO 素材标签
     * @return 结果
     */
    @PostMapping("/save")
    public AjaxResult<MaterialLabelAddVO> saveMaterialLabel(@RequestBody MaterialLabelSaveDTO materialLabelSaveDTO) {
        MaterialLabelAddVO materialLabelAddVO = labelService.saveMaterialLabel(materialLabelSaveDTO);
        return AjaxResult.success(materialLabelAddVO);
    }

    /**
     * 新增素材和标签关联
     *
     * @param materialLabelAddOrCancelDTO 关联条件
     * @return 结果
     */
    @PostMapping("/add")
    public AjaxResult<?> saveLabelByMaterial(@RequestBody MaterialLabelAddOrCancelDTO materialLabelAddOrCancelDTO) {
        labelService.saveLabelByMaterial(materialLabelAddOrCancelDTO);
        return AjaxResult.success();
    }

    /**
     * 取消素材和标签关联
     *
     * @param materialLabelAddOrCancelDTO 关联条件
     * @return 结果
     */
    @PostMapping("/cancel")
    public AjaxResult<?> cancelLabelByMaterial(@RequestBody MaterialLabelAddOrCancelDTO materialLabelAddOrCancelDTO) {
        labelService.cancelLabelByMaterial(materialLabelAddOrCancelDTO);
        return AjaxResult.success();
    }

    /**
     * 查询标签数量
     *
     * @return 结果
     */
    @GetMapping("total")
    public AjaxResult<MaterialLabelNumVO> findLabelNum() {
        MaterialLabelNumVO materialLabelNumVOS = labelService.findLabelNum();
        return AjaxResult.success(materialLabelNumVOS);
    }

    /**
     * 模糊查询标签
     *
     * @param findLabelDTO 关联条件
     * @return 结果
     */
    @PostMapping("/name")
    public AjaxResult<List<MaterialLabelVO>> findLabelByName(@RequestBody FindLabelDTO findLabelDTO) {
        List<MaterialLabelVO> materialLabelVOS = labelService.findLabelByName(findLabelDTO);
        return AjaxResult.success(materialLabelVOS);
    }
}
