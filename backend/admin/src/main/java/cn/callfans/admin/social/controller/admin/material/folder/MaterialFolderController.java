package cn.callfans.admin.social.controller.admin.material.folder;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.material.folder.*;
import cn.callfans.social.api.config.api.service.material.FolderService;
import cn.callfans.social.api.config.api.vo.material.folder.MaterialFolderAddVO;
import cn.callfans.social.api.config.api.vo.material.folder.MaterialFolderVO;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 素材库文件夹前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/material/folder")
public class MaterialFolderController {
    @Resource
    private FolderService folderService;

    /**
     * 查询素材文件夹树结构
     *
     * @return 结果
     */
    @GetMapping("/tree")
    public AjaxResult<List<MaterialFolderVO>> findMaterialFolderByTree() {
        List<MaterialFolderVO> materialFolderVOS = folderService.findMaterialFolderByTree();
        return AjaxResult.success(materialFolderVOS);
    }

    /**
     * 新增文件夹
     *
     * @param materialFolderSaveDTO 素材文件夹
     * @return 结果
     */
    @PostMapping
    public AjaxResult<MaterialFolderAddVO> saveMaterialFolder(@RequestBody MaterialFolderSaveDTO materialFolderSaveDTO) {
        MaterialFolderAddVO materialFolderAddVO = folderService.saveMaterialFolder(materialFolderSaveDTO);
        return AjaxResult.success(materialFolderAddVO);
    }

    /**
     * 修改素材文件夹
     *
     * @param materialFolderUpdateDTO 修改素材文件夹
     * @return 结果
     */
    @PutMapping
    public AjaxResult<MaterialFolderAddVO> updateMaterialFolder(@RequestBody MaterialFolderUpdateDTO materialFolderUpdateDTO) {
        MaterialFolderAddVO materialFolderAddVO = folderService.updateMaterialFolder(materialFolderUpdateDTO);
        return AjaxResult.success(materialFolderAddVO);
    }

    /**
     * 删除素材文件夹
     *
     * @param materialFolderDelDTO 删除素材文件夹
     * @return 结果
     */
    @DeleteMapping
    public AjaxResult<?> deleteMaterialFolder(@RequestBody MaterialFolderDelDTO materialFolderDelDTO) {
        folderService.deleteMaterialFolder(materialFolderDelDTO);
        return AjaxResult.success();
    }

    /**
     * 查询素材文件夹
     *
     * @param materialFolderFindDTO 查询素材文件夹
     * @return 结果
     */
    @PostMapping("/tree")
    public AjaxResult<List<MaterialFolderVO>> findMaterialFolder(@RequestBody MaterialFolderFindDTO materialFolderFindDTO) {
        List<MaterialFolderVO> materialFolderVO = folderService.findMaterialFolder(materialFolderFindDTO);
        return AjaxResult.success(materialFolderVO);
    }

    /**
     * 新增素材文件夹和素材关联
     *
     * @param materialFolderAddDTO 新增素材文件夹和素材关联
     * @return 结果
     */
    @PostMapping("/add")
    public AjaxResult<?> saveFolderByMaterial(@RequestBody MaterialFolderAddDTO materialFolderAddDTO) {
        folderService.saveFolderByMaterial(materialFolderAddDTO);
        return AjaxResult.success();
    }

    /**
     * 取消素材文件夹和素材关联
     *
     * @param materialFolderCancelDTO 取消素材文件夹和素材关联
     * @return 结果
     */
    @PostMapping("/cancel")
    public AjaxResult<?> cancelFolderByMaterial(@RequestBody MaterialFolderCancelDTO materialFolderCancelDTO) {
        folderService.cancelFolderByMaterial(materialFolderCancelDTO);
        return AjaxResult.success();
    }

    /**
     * 查询文件夹下素材数量
     *
     * @return 文件夹ID到素材数量的映射
     */
    @GetMapping("/total")
    public AjaxResult<Map<Long,String>> findFolderNum() {
        Map<Long,String> folderNumVO = folderService.findFolderNum();
        return AjaxResult.success(folderNumVO);
    }
}
