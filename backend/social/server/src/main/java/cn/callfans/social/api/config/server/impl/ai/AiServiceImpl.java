package cn.callfans.social.api.config.server.impl.ai;

import cn.callfans.social.api.config.api.enums.AiStateEnum;
import cn.callfans.social.api.config.api.dto.ai.AiPluginSaveDTO;
import cn.callfans.social.api.config.api.dto.ai.AiPluginScoringDTO;
import cn.callfans.social.api.config.api.dto.ai.AiPluginShelveDTO;
import cn.callfans.social.api.config.api.dto.ai.AiPluginUpdateDTO;
import cn.callfans.social.api.config.api.repository.AiPluginGroupRepository;
import cn.callfans.social.api.config.api.repository.AiPluginRepository;
import cn.callfans.social.api.config.api.service.ai.AiService;
import cn.callfans.social.api.config.api.vo.ai.*;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.AiPlugin;
import cn.callfans.social.api.config.api.entities.AiPluginGroup;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.util.ObjectUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;


@Service
@DS(DB.CS)

public class AiServiceImpl implements AiService {

    @Resource
    private AiPluginRepository aiPluginRepository;

    @Resource
    private AiPluginGroupRepository aiPluginGroupRepository;

    @Resource
    private MessageSource messageSource;

    /**
     * 获取热门插件
     *
     * @return 插件列表
     */
    @Override
    public List<AiPluginPopularVO> popularPlugin() {
        // 获取评分最高的前6个插件
        List<AiPlugin> aiPlugins = aiPluginRepository.list(new LambdaQueryWrapper<AiPlugin>()
                        .eq(AiPlugin::getAiState, AiStateEnum.SHELVE)
                        .ne(AiPlugin::getScore, 0)).stream()
                .sorted(Comparator.comparingInt(AiPlugin::getScore).reversed())
                .limit(6)
                .toList();
        if (ObjectUtil.isEmpty(aiPlugins)) {
            return new ArrayList<>();
        }

        // 转换为 AiPluginVO 列表
        return aiPlugins.stream()
                .map(plugin -> {
                    AiPluginPopularVO vo = new AiPluginPopularVO();
                    vo.setId(plugin.getId().toString());
                    vo.setLink(plugin.getLink());
                    vo.setTitle(plugin.getTitle());
                    vo.setSubtitle(plugin.getSubtitle());
                    vo.setIconUrl(plugin.getIconUrl());
                    vo.setAiGroupName(plugin.getAiGroup());
                    vo.setAiGroupId(plugin.getAiGroupId());
                    vo.setAiState(plugin.getAiState());
                    vo.setAiStateName(plugin.getAiState().getContent());
                    return vo;
                })
                .toList();
    }

    /**
     * 获取插件列表
     *
     * @return 插件列表
     */
    @Override
    public AiPluginVO selectPlugins() {
        // 查询插件列表
        List<AiPlugin> aiPlugins = aiPluginRepository.list(new LambdaQueryWrapper<AiPlugin>().eq(AiPlugin::getAiState, AiStateEnum.SHELVE));
        if (ObjectUtil.isEmpty(aiPlugins)) {
            return new AiPluginVO();
        }

        // 查询插件分组列表
        List<AiPluginGroup> aiPluginGroups = aiPluginGroupRepository.list();
        if (ObjectUtil.isEmpty(aiPluginGroups)) {
            return new AiPluginVO();
        }

        // 构建分组 Map：id -> AiPluginGroup，用于快速查找
        Map<Long, AiPluginGroup> groupMap = aiPluginGroups.stream()
                .collect(Collectors.toMap(AiPluginGroup::getId, group -> group));

        // 按照 aiGroupId 分组插件，处理 null 值（映射为 "unknown"）
        Map<String, List<AiPlugin>> groupedPlugins = aiPlugins.stream()
                .collect(Collectors.groupingBy(
                        plugin -> plugin.getAiGroupId() == null ? "unknown" : plugin.getAiGroupId(),
                        Collectors.toList()
                ));

        // 构建分组 CategoryVO 列表
        List<CategoryVO> categoryVOList = new ArrayList<>();
        List<UnCategoryVO> unCategoryVOList = new ArrayList<>();

        groupedPlugins.forEach((groupId, plugins) -> {
            CategoryVO categoryVO = new CategoryVO();


            if ("unknown".equals(groupId)) {
                List<AiToolVO> toolVOs = plugins.stream()
                        .sorted(Comparator.comparing(AiPlugin::getCreateTime))
                        .map(plugin -> this.convertToAiToolVO(plugin, categoryVO))
                        .collect(Collectors.toList());

                categoryVO.setAis(toolVOs);

                for (AiToolVO toolVO : toolVOs) {
                    UnCategoryVO unCategoryVO = new UnCategoryVO();
                    unCategoryVO.setId(toolVO.getId());
                    unCategoryVO.setTitle(toolVO.getTitle());
                    unCategoryVO.setSubtitle(toolVO.getSubtitle());
                    unCategoryVO.setLink(toolVO.getLink());
                    unCategoryVO.setIconUrl(toolVO.getIconUrl());
                    unCategoryVO.setAiState(toolVO.getAiState());
                    unCategoryVO.setAiStateName(toolVO.getAiStateName());
                    unCategoryVOList.add(unCategoryVO);
                }
            } else {
                AiPluginGroup matchedGroup = groupMap.get(Long.valueOf(groupId));
                if (matchedGroup != null) {
                    categoryVO.setAiGroupName(matchedGroup.getGroupName());
                    categoryVO.setAiGroupId(String.valueOf(matchedGroup.getId()));
                    categoryVO.setGroupIcon(matchedGroup.getGroupIcon());
                    categoryVO.setGroupIconUrl(matchedGroup.getGroupIconUrl());
                }

                List<AiToolVO> toolVOs = plugins.stream()
                        .sorted(Comparator.comparing(AiPlugin::getCreateTime))
                        .map(plugin -> this.convertToAiToolVO(plugin, categoryVO))
                        .collect(Collectors.toList());

                categoryVO.setAis(toolVOs);
                categoryVOList.add(categoryVO);
            }
        });

        // 构造最终返回对象
        AiPluginVO result = new AiPluginVO();
        result.setCategories(categoryVOList);
        result.setUnCategories(unCategoryVOList);
        return result;
    }


    /**
     * 插件列表转VO
     *
     * @param plugin 插件信息
     * @return 插件列表
     */
    private AiToolVO convertToAiToolVO(AiPlugin plugin, CategoryVO categoryVO) {
        AiToolVO vo = new AiToolVO();
        vo.setId(plugin.getId().toString());
        vo.setTitle(plugin.getTitle());
        vo.setIconUrl(plugin.getIconUrl());
        vo.setLink(plugin.getLink());
        vo.setSubtitle(plugin.getSubtitle());
        vo.setAiGroupName(plugin.getAiGroup());
        vo.setAiState(plugin.getAiState());
        vo.setAiStateName(plugin.getAiState().getContent());
        if (StrUtil.isNotBlank(plugin.getAiGroupId())) {
            vo.setAiGroupId(plugin.getAiGroupId());
        }
        if (StrUtil.isNotBlank(categoryVO.getGroupIconUrl())) {
            vo.setGroupIconUrl(categoryVO.getGroupIconUrl());
        }
        return vo;
    }


    /**
     * 保存插件
     *
     * @param dto 插件信息
     */
    @Override
    public void saveAiPlugin(AiPluginSaveDTO dto) {
        AiPlugin bean = new AiPlugin();
        // 手动赋值需要的字段
        bean.setIconUrl(dto.getIconUrl());
        bean.setTitle(dto.getTitle());
        bean.setSubtitle(dto.getSubtitle());
        bean.setLink(dto.getLink());
        if (StrUtil.isNotBlank(dto.getAiGroupId())) {
            // 查询分组
            AiPluginGroup aiPluginGroup = aiPluginGroupRepository.getById(dto.getAiGroupId());
            if (ObjectUtils.isEmpty(aiPluginGroup)) {
                String message = messageSource.getMessage("ai.group.not.exists",
                        null, "该分组不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            bean.setAiGroupId(dto.getAiGroupId());
            bean.setAiGroup(aiPluginGroup.getGroupName());
        } else {
            // 新增分组和ai插件绑定
            AiPluginGroup aiPluginGroup = new AiPluginGroup();
            aiPluginGroup.setGroupName(dto.getAiGroupName());
            aiPluginGroup.setGroupIconUrl(dto.getGroupIconUrl());
            aiPluginGroupRepository.save(aiPluginGroup);
            bean.setAiGroupId(aiPluginGroup.getId().toString());
            bean.setAiGroup(aiPluginGroup.getGroupName());
        }
        if (Boolean.TRUE.equals(dto.getAiState())) {
            bean.setAiState(AiStateEnum.SHELVE);
        } else {
            bean.setAiState(AiStateEnum.OFFSHELVE);
        }
        aiPluginRepository.save(bean);
    }

    /**
     * 获取下架的插件
     *
     * @return 插件列表
     */
    @Override
    public List<AiPluginPopularVO> selectOffshelvePlugins() {
        List<AiPlugin> aiPlugins = aiPluginRepository.list()
                .stream()
                .filter(bean -> AiStateEnum.OFFSHELVE.equals(bean.getAiState()))
                .toList();
        if (ObjectUtil.isEmpty(aiPlugins)) {
            return new ArrayList<>();
        }
        return aiPlugins.stream().map(bean -> {
            AiPluginPopularVO aiPluginPopularVO = new AiPluginPopularVO();
            BeanUtil.copyProperties(bean, aiPluginPopularVO);
            aiPluginPopularVO.setAiStateName(bean.getAiState().getContent());
            aiPluginPopularVO.setAiGroupName(bean.getAiGroup());
            return aiPluginPopularVO;
        }).toList();
    }

    /**
     * 修改插件
     *
     * @param dto 修改的插件信息
     */
    @Override
    public void updateAiPlugin(AiPluginUpdateDTO dto) {
        AiPlugin aiPlugin = aiPluginRepository.getById(dto.getId());
        if (ObjectUtils.isEmpty(aiPlugin)) {
            String message = messageSource.getMessage("ai.plugin.not.exists",
                    null, "该插件不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        AiPlugin bean = BeanUtil.toBean(dto, AiPlugin.class);
        if (StrUtil.isNotBlank(dto.getAiGroupId())) {
            // 查询分组
            AiPluginGroup aiPluginGroup = aiPluginGroupRepository.getById(dto.getAiGroupId());
            if (ObjectUtils.isEmpty(aiPluginGroup)) {
                String message = messageSource.getMessage("ai.group.not.exists",
                        null, "该分组不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            bean.setAiGroupId(dto.getAiGroupId());
            bean.setAiGroup(aiPluginGroup.getGroupName());
        } else {
            // 新增分组和ai插件绑定
            AiPluginGroup aiPluginGroup = new AiPluginGroup();
            aiPluginGroup.setGroupName(dto.getAiGroupName());
            aiPluginGroup.setGroupIconUrl(dto.getGroupIconUrl());
            aiPluginGroupRepository.save(aiPluginGroup);
            bean.setAiGroupId(aiPluginGroup.getId().toString());
            bean.setAiGroup(aiPluginGroup.getGroupName());
        }
        aiPluginRepository.updateById(bean);
    }

    /**
     * 批量上架插件
     *
     * @param dto 插件信息
     */
    @Override
    public void shelveAiPlugin(AiPluginShelveDTO dto) {
        List<AiPlugin> aiPlugins = aiPluginRepository.getService().listByIds(dto.getIds());
        if (ObjectUtil.isEmpty(aiPlugins)) {
            String message = messageSource.getMessage("ai.plugin.not.exists",
                    null, "该插件不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 校验是否有分组
        aiPlugins.forEach(aiPlugin -> {
            if (ObjectUtils.isEmpty(aiPlugin.getAiGroupId())) {
                String message = messageSource.getMessage("ai.plugin.unclassified",
                        new Object[]{aiPlugin.getTitle()},
                        "名称为" + aiPlugin.getTitle() + "的插件未分组，请先添加分组",
                        LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        });
        // 校验插件状态是否为下架
        aiPlugins.forEach(aiPlugin -> {
            if (!aiPlugin.getAiState().equals(AiStateEnum.OFFSHELVE)) {
                String message = messageSource.getMessage("ai.plugin.state.not.offshelve",
                        null, "插件状态非待上架状态，请重试",
                        LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        });
        // 设置状态为上架
        aiPlugins.forEach(aiPlugin -> aiPlugin.setAiState(AiStateEnum.SHELVE));
        // 上架的插件加2分
        aiPlugins.forEach(aiPlugin -> aiPlugin.setScore(aiPlugin.getScore() + 1));
        aiPluginRepository.updateBatch(aiPlugins);
    }

    /**
     * 评分插件
     *
     * @param dto 插件信息
     */
    @Override
    public void scoringAiPlugin(AiPluginScoringDTO dto) {
        AiPlugin aiPlugin = aiPluginRepository.getById(dto.getId());
        if (ObjectUtils.isEmpty(aiPlugin)) {
            String message = messageSource.getMessage("ai.plugin.not.exists",
                    null, "该插件不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        aiPlugin.setScore(aiPlugin.getScore() + 2);
        aiPluginRepository.updateById(aiPlugin);
    }

    /**
     * 删除插件
     *
     * @param dto 插件信息
     */
    @Override
    public void deleteAiPlugin(AiPluginDelDTO dto) {
        AiPlugin aiPlugin = aiPluginRepository.getById(dto.getId());
        if (ObjectUtils.isEmpty(aiPlugin)) {
            String message = messageSource.getMessage("ai.plugin.not.exists",
                    null, "该插件不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        if (aiPlugin.getAiState().equals(AiStateEnum.OFFSHELVE)) {
            // 删除插件
            aiPluginRepository.getService().removeById(aiPlugin.getId());
        } else {
            // 移除插件到待上架状态
            aiPlugin.setAiState(AiStateEnum.OFFSHELVE);
            aiPlugin.setScore(0);
            aiPluginRepository.getService().updateById(aiPlugin);
        }

    }
}
