package cn.callfans.social.api.config.api.service.material;

import cn.callfans.social.api.config.api.dto.material.folder.*;
import cn.callfans.social.api.config.api.vo.material.folder.MaterialFolderAddVO;
import cn.callfans.social.api.config.api.vo.material.folder.MaterialFolderVO;

import java.util.List;
import java.util.Map;

public interface FolderService {
    /**
     * 查询素材文件夹树结构
     *
     * @return 结果
     */
    List<MaterialFolderVO> findMaterialFolderByTree();

    /**
     * 新增素材文件夹
     *
     * @param materialFolderSaveDTO 新增素材文件夹参数
     */
    MaterialFolderAddVO saveMaterialFolder(MaterialFolderSaveDTO materialFolderSaveDTO);

    /**
     * 删除素材文件夹
     *
     * @param materialFolderDelDTO 删除素材文件夹参数
     */
    void deleteMaterialFolder(MaterialFolderDelDTO materialFolderDelDTO);

    /**
     * 更新素材文件夹
     * @param materialFolderUpdateDTO 更新素材文件夹参数
     */
    MaterialFolderAddVO updateMaterialFolder(MaterialFolderUpdateDTO materialFolderUpdateDTO);

    /**
     * 查询素材文件夹
     * @param materialFolderFindDTO 查询素材文件夹参数
     * @return 结果
     */
    List<MaterialFolderVO> findMaterialFolder(MaterialFolderFindDTO materialFolderFindDTO);

    /**
     * 素材文件夹关联素材
     * @param materialFolderAddDTO 素材文件夹关联素材参数
     */
    void saveFolderByMaterial(MaterialFolderAddDTO materialFolderAddDTO);

    /**
     * 取消素材文件夹关联素材
     * @param materialFolderCancelDTO 取消素材
     */
    void cancelFolderByMaterial(MaterialFolderCancelDTO materialFolderCancelDTO);

    /**
     * 查询文件夹下素材数量
     *
     * @return 结果
     */
    Map<Long, String> findFolderNum();
}
