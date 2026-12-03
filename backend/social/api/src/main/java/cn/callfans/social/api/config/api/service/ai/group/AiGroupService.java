package cn.callfans.social.api.config.api.service.ai.group;

import cn.callfans.social.api.config.api.dto.ai.group.AiPluginGroupQueryDTO;
import cn.callfans.social.api.config.api.dto.ai.group.AiPluginGroupRemoveDTO;
import cn.callfans.social.api.config.api.dto.ai.group.AiPluginGroupUpdateDTO;
import cn.callfans.social.api.config.api.vo.ai.group.AiPluginGroupVO;

import java.util.List;

public interface AiGroupService {
    /**
     * 查询所有分组
     * @return 分组列表
     */
    List<AiPluginGroupVO> selectPluginGroups(AiPluginGroupQueryDTO dto);

    /**
     * 删除分组
     * @param dto 分组信息
     */
    void deletePluginGroup(AiPluginGroupRemoveDTO dto);

    /**
     * 更新分组信息
     * @param dto 分组信息
     */
    void updatePluginGroup(AiPluginGroupUpdateDTO dto);
}
