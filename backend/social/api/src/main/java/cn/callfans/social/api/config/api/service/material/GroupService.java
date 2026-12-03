package cn.callfans.social.api.config.api.service.material;

import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupAddOrCancelDTO;
import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupDelDTO;
import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupSaveDTO;
import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupUpdateDTO;
import cn.callfans.social.api.config.api.vo.material.label.group.LabelGroupVO;

import java.util.List;
import java.util.Map;

public interface GroupService {
    /**
     * 查询标签群组集合
     * @return 结果
     */
    List<LabelGroupVO> findMaterialGroup();

    /**
     * 保存标签群组
     * @param labelGroupSaveDTO 标签分组保存对象
     */
    void saveMaterialGroup(LabelGroupSaveDTO labelGroupSaveDTO);

    /**
     *  删除素材分组
     * @param labelGroupDelDTO 删除素材分组对象
     */
    void deleteMaterialGroup(LabelGroupDelDTO labelGroupDelDTO);

    /**
     * 新增标签和标签群组关联关系
     * @param labelGroupAddOrCancelDTO 标签和标签群组关联关系参数
     */
    void saveLabelGroup(LabelGroupAddOrCancelDTO labelGroupAddOrCancelDTO);

    /**
     * 修改标签群组名称
     * @param labelGroupUpdateDTO 修改标签群组名称参数
     */
    void updateMaterialGroupName(LabelGroupUpdateDTO labelGroupUpdateDTO);

    /**
     * 取消标签和标签群组关联关系
     * @param labelGroupAddOrCancelDTO 标签和标签群组关联关系参数
     */
    void cancelLabelGroup(LabelGroupAddOrCancelDTO labelGroupAddOrCancelDTO);

    /**
     * 查询标签群组数量
     * @return 结果
     */
    Map<String,String> findLabelNum();
}
