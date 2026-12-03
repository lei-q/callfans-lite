package cn.callfans.social.api.config.server.impl.tag;

import cn.callfans.social.api.config.api.repository.TaskTagRepository;
import cn.callfans.social.api.config.api.service.tag.TaskTagCoreService;
import cn.callfans.social.api.config.api.vo.tag.TaskTagVO;
import cn.callfans.social.api.config.api.entities.TaskTag;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;


@Service
@DS(DB.CS)

@Slf4j
public class TaskTagCoreServiceImpl implements TaskTagCoreService {

    @Resource
    private TaskTagRepository taskTagRepository;

    @Resource
    private MessageSource messageSource;

    /**
     * 查询任务标签集合
     *
     * @return 任务标签VO列表
     */
    @Override
    public List<TaskTagVO> listTaskTag() {
        // 构建查询条件
        List<TaskTag> taskTags = taskTagRepository.getService().list().stream()
                .sorted(Comparator.comparing(TaskTag::getId))
                .toList();

        // 获取当前语言环境
        Locale currentLocale = LocaleContextHolder.getLocale();

        // 转换为VO对象列表并进行国际化处理
        List<TaskTagVO> tagVOs = taskTags.stream()
                .map(tag -> {
                    TaskTagVO vo = new TaskTagVO();
                    vo.setId(String.valueOf(tag.getId()));

                    // 使用数据库中的标签名称作为国际化键进行翻译
                    String tagNameKey = "tag." + tag.getTagName();
                    vo.setTagName(getLocalizedMessage(tagNameKey, currentLocale));

                    vo.setParentId(String.valueOf(tag.getParentId()));
                    return vo;
                })
                .toList();

        // 构建树形结构
        return buildTree(tagVOs);
    }

    private String getLocalizedMessage(String key, Locale locale) {
        // 使用Map.ofEntries创建多键值对映射 - 基于properties文件中的实际键名
        Map<String, String> chineseToEnglishKeyMap = Map.ofEntries(
                Map.entry("权重", "tag.weight"),
                Map.entry("营销", "tag.marketing"),
                Map.entry("种草", "tag.grassroots"),  // 确保与properties文件中的键名一致
                Map.entry("产品上新（蓝V）", "tag.new_product"),
                Map.entry("通用互动话题", "tag.common_interaction"),
                Map.entry("知识科普", "tag.knowledge_popularization"),
                Map.entry("热点事件", "tag.hot_event"),
                Map.entry("视觉冲击", "tag.visual_impact"),
                Map.entry("活动挑战", "tag.activity_challenge"),
                Map.entry("节点福利", "tag.node_benefit"),
                Map.entry("限量预售", "tag.limited_presale"),
                Map.entry("客户案例", "tag.customer_case"),
                Map.entry("定制过程", "tag.custom_process"),
                Map.entry("工艺、细节展示", "tag.craft_detail"),
                Map.entry("场景化体验", "tag.scenario_experience"),
                Map.entry("深度测评", "tag.deep_review"),
                Map.entry("情感叙事", "tag.emotional_story"),
                Map.entry("合集", "tag.collection"),
                Map.entry("创意玩法", "tag.creative_play"),
                Map.entry("新品首发", "tag.new_release"),
                Map.entry("工艺升级", "tag.upgraded_craft"),
                Map.entry("主题系列", "tag.theme_series"),
                Map.entry("定制服务升级", "tag.custom_upgrade"),
                Map.entry("场景化上新", "tag.scenario_new"),
                Map.entry("节日限定", "tag.festival_limited"),
                Map.entry("自有群组", "tag.own_group"),
                Map.entry("竞对群组", "tag.competitor_group"),
                Map.entry("行业群组", "tag.industry_group")
        );

        String tagName = key.replace("tag.", "");
        String actualKey = chineseToEnglishKeyMap.get(tagName);

        if (actualKey == null) {
            // 如果找不到映射，使用原始键名
            actualKey = key;
        }

        try {
            String localizedValue = messageSource.getMessage(actualKey, null, tagName, locale);
            return localizedValue;
        } catch (Exception e) {
            log.warn("未找到国际化消息: {}", actualKey);
            return tagName; // 返回原始标签名作为备选
        }
    }



    /**
     * 构建标签树形结构
     *
     * @param tagVOs 标签VO列表
     * @return 树形结构的标签列表
     */
    private List<TaskTagVO> buildTree(List<TaskTagVO> tagVOs) {
        // 创建一个Map用于快速查找节点
        Map<String, TaskTagVO> tagMap = tagVOs.stream()
                .collect(Collectors.toMap(TaskTagVO::getId, Function.identity()));

        // 存储根节点
        List<TaskTagVO> rootTags = new ArrayList<>();

        // 构建树形结构
        for (TaskTagVO tag : tagVOs) {
            String parentId = tag.getParentId();
            // 如果parentId为null或者等于"0"或者找不到父节点，则为根节点
            if (parentId == null || "0".equals(parentId) || !tagMap.containsKey(parentId)) {
                rootTags.add(tag);
            } else {
                // 找到父节点，将当前节点添加到父节点的children中
                TaskTagVO parent = tagMap.get(parentId);
                if (parent != null) {
                    if (parent.getChildren() == null) {
                        parent.setChildren(new ArrayList<>());
                    }
                    parent.getChildren().add(tag);
                }
            }
        }

        return rootTags;
    }


}
