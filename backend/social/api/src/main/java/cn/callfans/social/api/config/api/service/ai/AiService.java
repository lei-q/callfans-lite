package cn.callfans.social.api.config.api.service.ai;

import cn.callfans.social.api.config.api.dto.ai.AiPluginSaveDTO;
import cn.callfans.social.api.config.api.dto.ai.AiPluginScoringDTO;
import cn.callfans.social.api.config.api.dto.ai.AiPluginShelveDTO;
import cn.callfans.social.api.config.api.dto.ai.AiPluginUpdateDTO;
import cn.callfans.social.api.config.api.vo.ai.AiPluginDelDTO;
import cn.callfans.social.api.config.api.vo.ai.AiPluginPopularVO;
import cn.callfans.social.api.config.api.vo.ai.AiPluginVO;

import java.util.List;

public interface AiService {
    /**
     * 获取热门插件
     * @return 插件列表
     */
    List<AiPluginPopularVO> popularPlugin();

    /**
     * 获取插件列表
     * @return 插件列表
     */
    AiPluginVO selectPlugins();

    /**
     * 保存插件
     * @param dto 插件信息
     */
    void saveAiPlugin(AiPluginSaveDTO dto);

    /**
     * 获取下架的插件
     * @return 插件列表
     */
    List<AiPluginPopularVO> selectOffshelvePlugins();

    /**
     * 修改插件
     * @param dto 修改的插件信息
     */
    void updateAiPlugin(AiPluginUpdateDTO dto);

    /**
     * 批量上架插件
     * @param dto 插件信息
     */
    void shelveAiPlugin(AiPluginShelveDTO dto);

    /**
     * 评分插件
     * @param dto 插件信息
     */
    void scoringAiPlugin(AiPluginScoringDTO dto);

    /**
     * 删除插件
     * @param dto 插件信息
     */
    void deleteAiPlugin(AiPluginDelDTO dto);
}
