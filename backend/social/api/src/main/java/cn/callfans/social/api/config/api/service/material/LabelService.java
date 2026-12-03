package cn.callfans.social.api.config.api.service.material;

import cn.callfans.social.api.config.api.dto.material.label.FindLabelDTO;
import cn.callfans.social.api.config.api.dto.material.label.MaterialLabelAddOrCancelDTO;
import cn.callfans.social.api.config.api.dto.material.label.MaterialLabelFindDTO;
import cn.callfans.social.api.config.api.dto.material.label.MaterialLabelSaveDTO;
import cn.callfans.social.api.config.api.vo.material.label.MaterialLabelAddVO;
import cn.callfans.social.api.config.api.vo.material.label.MaterialLabelNumVO;
import cn.callfans.social.api.config.api.vo.material.label.MaterialLabelVO;

import java.util.List;

public interface LabelService {

    /**
     * 保存素材标签
     * @param materialLabelSaveDTO 素材标签
     */
    MaterialLabelAddVO saveMaterialLabel(MaterialLabelSaveDTO materialLabelSaveDTO);

    /**
     * 根据枚举值或群组id查询标签集合
     * @param materialLabelFind 素材标签
     * @return 结果
     */
    List<MaterialLabelVO> findMaterialLabelByGroupIdAndLabelEnum(MaterialLabelFindDTO materialLabelFind);

    /**
     * 新增素材和标签关联
     * @param materialLabelAddOrCancelDTO 素材和标签关联
     */
    void saveLabelByMaterial(MaterialLabelAddOrCancelDTO materialLabelAddOrCancelDTO);

    /**
     * 取消素材和标签关联
     * @param materialLabelAddOrCancelDTO 素材和标签关联
     */
    void cancelLabelByMaterial(MaterialLabelAddOrCancelDTO materialLabelAddOrCancelDTO);

    /**
     * 查询标签数量
     * @return 结果
     */
    MaterialLabelNumVO findLabelNum();

    /**
     * 根据标签名称查询标签
     * @param findLabelDTO 标签名称
     */
    List<MaterialLabelVO> findLabelByName(FindLabelDTO findLabelDTO);
}
