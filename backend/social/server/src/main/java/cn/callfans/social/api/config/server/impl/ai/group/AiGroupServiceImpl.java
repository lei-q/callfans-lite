package cn.callfans.social.api.config.server.impl.ai.group;

import cn.callfans.social.api.config.api.dto.ai.group.AiPluginGroupQueryDTO;
import cn.callfans.social.api.config.api.dto.ai.group.AiPluginGroupRemoveDTO;
import cn.callfans.social.api.config.api.dto.ai.group.AiPluginGroupUpdateDTO;
import cn.callfans.social.api.config.api.repository.AiPluginGroupRepository;
import cn.callfans.social.api.config.api.repository.AiPluginRepository;
import cn.callfans.social.api.config.api.service.ai.group.AiGroupService;
import cn.callfans.social.api.config.api.vo.ai.group.AiPluginGroupVO;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.AiPlugin;
import cn.callfans.social.api.config.api.entities.AiPluginGroup;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.util.ObjectUtils;

import java.util.List;
import java.util.Objects;


@Service
@DS(DB.CS)

public class AiGroupServiceImpl implements AiGroupService {

    @Resource
    private AiPluginGroupRepository aiPluginGroupRepository;

    @Resource
    private AiPluginRepository aiPluginRepository;

    @Resource
    private MessageSource messageSource; // 添加国际化消息源

    /**
     * 查询所有分组
     *
     * @return 分组列表
     */
    @Override
    public List<AiPluginGroupVO> selectPluginGroups(AiPluginGroupQueryDTO dto) {
        List<AiPluginGroup> aiPluginGroupVOS = aiPluginGroupRepository.getService().list(new LambdaQueryWrapper<AiPluginGroup>()
                .like(StrUtil.isNotBlank(dto.getGroupName()), AiPluginGroup::getGroupName, dto.getGroupName()));
        if (aiPluginGroupVOS.isEmpty()) {
            return List.of();
        }
        return aiPluginGroupVOS.stream().map(entity -> {
            AiPluginGroupVO aiPluginGroupVO = new AiPluginGroupVO();
            aiPluginGroupVO.setGroupId(String.valueOf(entity.getId()));
            aiPluginGroupVO.setGroupName(entity.getGroupName());
            aiPluginGroupVO.setGroupIcon(entity.getGroupIcon());
            aiPluginGroupVO.setGroupIconUrl(entity.getGroupIconUrl());
            return aiPluginGroupVO;
        }).toList();
    }

    /**
     * 删除分组
     *
     * @param dto 分组信息
     */
    @Override
    public void deletePluginGroup(AiPluginGroupRemoveDTO dto) {
        AiPluginGroup aiPluginGroup = aiPluginGroupRepository.getById(dto.getGroupId());
        if (ObjectUtils.isEmpty(aiPluginGroup)) {
            String message = messageSource.getMessage("ai.group.not.found",
                    null, "未查询到该分组", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 查询该分组下的插件
        List<AiPlugin> aiPlugins = aiPluginRepository.list(new LambdaQueryWrapper<AiPlugin>()
                .eq(AiPlugin::getAiGroupId, aiPluginGroup.getId()));
        if (ObjectUtils.isEmpty(aiPlugins)) {
            String message = messageSource.getMessage("ai.group.plugin.not.found",
                    null, "未查询到该分组下的插件", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 修改插件的 score，并清空分组字段
        // 构建插件ID列表
        List<Long> pluginIds = aiPlugins.stream()
                .map(AiPlugin::getId)
                .filter(Objects::nonNull)
                .toList();

        // 使用 LambdaUpdateWrapper 更新指定字段
        aiPluginRepository.getService().update(new LambdaUpdateWrapper<AiPlugin>()
                .set(AiPlugin::getScore, Math.max(0, aiPlugins.get(0).getScore() - 5))
                .set(AiPlugin::getAiGroup, "")
                .set(AiPlugin::getAiGroupId, null)
                .in(AiPlugin::getId, pluginIds));

        // 删除分组
        aiPluginGroupRepository.getService().removeById(aiPluginGroup.getId());
    }

    /**
     * 更新分组信息
     *
     * @param dto 分组信息
     */
    @Override
    public void updatePluginGroup(AiPluginGroupUpdateDTO dto) {
        // 查询插件分组
        AiPluginGroup aiPluginGroup = aiPluginGroupRepository.getById(dto.getGroupId());
        if (ObjectUtils.isEmpty(aiPluginGroup)) {
            String message = messageSource.getMessage("ai.group.not.found",
                    null, "未查询到该分组", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 查询该分组下的插件
        List<AiPlugin> aiPlugins = aiPluginRepository.list(new LambdaQueryWrapper<AiPlugin>().eq(AiPlugin::getAiGroupId, aiPluginGroup.getId()));
        if (ObjectUtils.isEmpty(aiPlugins)) {
            String message = messageSource.getMessage("ai.group.plugin.not.found",
                    null, "未查询到该分组下的插件", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 修改分组名称
        aiPluginGroupRepository.getService().update(new LambdaUpdateWrapper<AiPluginGroup>()
                .set(AiPluginGroup::getGroupName, dto.getGroupName())
                .eq(AiPluginGroup::getId, aiPluginGroup.getId()));
        // 将该分组下的插件名称替换
        aiPluginRepository.getService().update(new LambdaUpdateWrapper<AiPlugin>()
                .set(AiPlugin::getAiGroup, dto.getGroupName())
                .eq(AiPlugin::getAiGroupId, aiPluginGroup.getId()));
    }
}


