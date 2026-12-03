package cn.callfans.social.api.config.server.impl.material;

import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupAddOrCancelDTO;
import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupDelDTO;
import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupSaveDTO;
import cn.callfans.social.api.config.api.dto.material.label.group.LabelGroupUpdateDTO;
import cn.callfans.social.api.config.api.repository.LabelGroupRepository;
import cn.callfans.social.api.config.api.repository.MaterialLabelGroupOrgRepository;
import cn.callfans.social.api.config.api.repository.MaterialLabelRepository;
import cn.callfans.social.api.config.api.service.material.GroupService;
import cn.callfans.social.api.config.api.vo.material.label.group.LabelGroupVO;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.MaterialLabel;
import cn.callfans.social.api.config.api.entities.MaterialLabelGroup;
import cn.callfans.social.api.config.api.entities.MaterialLabelGroupOrg;
import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;


@Service
@DS(DB.CS)

public class GroupServiceImpl implements GroupService {

    @Resource
    private LabelGroupRepository labelGroupRepository;

    @Resource
    private MaterialLabelGroupOrgRepository materialLabelGroupOrgRepository;

    @Resource
    private MaterialLabelRepository materialLabelRepository;

    @Resource
    private MessageSource messageSource;

    /**
     * 查询标签群组集合
     *
     * @return 结果
     */
    @Override
    public List<LabelGroupVO> findMaterialGroup() {
        List<MaterialLabelGroup> materialLabelGroups = labelGroupRepository.list();
        if (EmptyUtil.isNullOrEmpty(materialLabelGroups)) {
            return Collections.emptyList();
        }
        return BeanUtil.copyToList(materialLabelGroups, LabelGroupVO.class);
    }

    /**
     * 保存标签分组
     *
     * @param labelGroupSaveDTO 标签分组保存对象
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveMaterialGroup(LabelGroupSaveDTO labelGroupSaveDTO) {
        if (EmptyUtil.isNullOrEmpty(labelGroupSaveDTO.getGroupName())) {
            String message = messageSource.getMessage("label.group.name.required",
                    null, "标签分组名称不能为空", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 校验名称是否重复
        if (EmptyUtil.isNotNullOrEmpty(labelGroupRepository.list(new LambdaQueryWrapper<MaterialLabelGroup>().eq(MaterialLabelGroup::getGroupName, labelGroupSaveDTO.getGroupName())))) {
            String message = messageSource.getMessage("label.group.name.duplicate",
                    null, "标签分组名称重复", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        MaterialLabelGroup materialLabelGroup = new MaterialLabelGroup();
        materialLabelGroup.setGroupName(labelGroupSaveDTO.getGroupName());
        labelGroupRepository.save(materialLabelGroup);
    }

    /**
     * 删除素材分组
     *
     * @param labelGroupDelDTO 删除素材分组对象
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMaterialGroup(LabelGroupDelDTO labelGroupDelDTO) {
        // 查询素材分组
        MaterialLabelGroup materialLabelGroup = labelGroupRepository.getById(labelGroupDelDTO.getLabelGroupId());
        if (EmptyUtil.isNullOrEmpty(materialLabelGroup)) {
            String message = messageSource.getMessage("label.group.not.exists",
                    null, "素材分组不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        boolean result = labelGroupRepository.getService().removeById(labelGroupDelDTO.getLabelGroupId());
        if (!result) {
            String message = messageSource.getMessage("label.group.delete.failed",
                    null, "删除素材分组失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        List<MaterialLabelGroupOrg> materialLabelGroupOrgs = materialLabelGroupOrgRepository.list(new LambdaQueryWrapper<MaterialLabelGroupOrg>().
                eq(MaterialLabelGroupOrg::getLabelGroupId, materialLabelGroup.getId()));

        // 删除标签和群组关联关系
        if (EmptyUtil.isNotNullOrEmpty(materialLabelGroupOrgs)) {
            boolean res = materialLabelGroupOrgRepository.getService().removeBatchByIds(materialLabelGroupOrgs.stream().map(MaterialLabelGroupOrg::getId).toList());
            if (!res) {
                String message = messageSource.getMessage("label.group.org.delete.failed",
                        null, "删除标签和群组关联关系失败", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        }

    }

    /**
     * 新增标签和标签群组关联关系
     *
     * @param labelGroupAddOrCancelDTO 标签和标签群组关联关系参数
     */
    @Override
    public void saveLabelGroup(LabelGroupAddOrCancelDTO labelGroupAddOrCancelDTO) {

        MaterialLabelGroup materialLabelGroup = labelGroupRepository.getById(labelGroupAddOrCancelDTO.getLabelGroupId());
        if (EmptyUtil.isNullOrEmpty(materialLabelGroup)) {
            String message = messageSource.getMessage("label.group.not.exists",
                    null, "标签分组不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        List<MaterialLabel> materialLabels = materialLabelRepository.list(new LambdaQueryWrapper<MaterialLabel>().in(MaterialLabel::getId, labelGroupAddOrCancelDTO.getLabelIds()));
        if (EmptyUtil.isNullOrEmpty(materialLabels)) {
            String message = messageSource.getMessage("label.not.exists",
                    null, "标签不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 查询已有的关联关系
        List<MaterialLabelGroupOrg> existingRelations = materialLabelGroupOrgRepository.list(new LambdaQueryWrapper<MaterialLabelGroupOrg>()
                .in(MaterialLabelGroupOrg::getMaterialLabelId, labelGroupAddOrCancelDTO.getLabelIds())
                .eq(MaterialLabelGroupOrg::getLabelGroupId, labelGroupAddOrCancelDTO.getLabelGroupId()));

        // 提取已有关联关系的标签 id
        List<String> existingLabelIds = existingRelations.stream()
                .map(MaterialLabelGroupOrg::getMaterialLabelId)
                .map(String::valueOf)
                .toList();

        // 过滤出没有关联关系的标签 id
        List<String> newLabelIds = labelGroupAddOrCancelDTO.getLabelIds().stream()
                .filter(id -> !existingLabelIds.contains(id))
                .toList();

        if (!newLabelIds.isEmpty()) {
            boolean result = materialLabelGroupOrgRepository.getService().saveOrUpdateBatch(newLabelIds.stream().map(labelId -> {
                MaterialLabelGroupOrg materialLabelGroupOrg = new MaterialLabelGroupOrg();
                materialLabelGroupOrg.setLabelGroupId(Long.parseLong(labelGroupAddOrCancelDTO.getLabelGroupId()));
                materialLabelGroupOrg.setMaterialLabelId(Long.parseLong(labelId));
                return materialLabelGroupOrg;
            }).toList());

            if (!result) {
                String message = messageSource.getMessage("label.group.save.failed",
                        null, "新增素材标签关联失败", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        }
    }

     /**
     * 取消标签和标签群组关联关系
     *
     * @param labelGroupAddOrCancelDTO 标签和标签群组关联关系参数
     */
    @Override
    public void cancelLabelGroup(LabelGroupAddOrCancelDTO labelGroupAddOrCancelDTO) {
        // 查询素材标签群组关联
        List<MaterialLabelGroupOrg> materialLabelGroupOrgs = materialLabelGroupOrgRepository.
                list(new QueryWrapper<MaterialLabelGroupOrg>().lambda().eq(MaterialLabelGroupOrg::getLabelGroupId, labelGroupAddOrCancelDTO.getLabelGroupId()));
        if (EmptyUtil.isNullOrEmpty(materialLabelGroupOrgs)) {
            String message = messageSource.getMessage("label.group.not.exists",
                    null, "标签关联标签群组不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 批量删除关联关系
        boolean result = materialLabelGroupOrgRepository.getService().remove(new QueryWrapper<MaterialLabelGroupOrg>().lambda().in(MaterialLabelGroupOrg::getMaterialLabelId, labelGroupAddOrCancelDTO.getLabelIds()));
        if (!result) {
            String message = messageSource.getMessage("label.group.cancel.failed",
                    null, "取消标签关联标签群组失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 修改标签群组名称
     *
     * @param labelGroupUpdateDTO 修改标签群组名称参数
     */
    @Override
    public void updateMaterialGroupName(LabelGroupUpdateDTO labelGroupUpdateDTO) {
        MaterialLabelGroup materialLabelGroup = labelGroupRepository.getById(labelGroupUpdateDTO.getId());
        if (EmptyUtil.isNullOrEmpty(materialLabelGroup)) {
            String message = messageSource.getMessage("label.group.not.exists",
                    null, "标签分组不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 校验名称是否重复，自己除外
        List<MaterialLabelGroup> materialLabelGroups = labelGroupRepository.list(
                new QueryWrapper<MaterialLabelGroup>()
                        .lambda()
                        .eq(MaterialLabelGroup::getGroupName, labelGroupUpdateDTO.getGroupName())
                        .ne(MaterialLabelGroup::getId, labelGroupUpdateDTO.getId())
        );
        if (EmptyUtil.isNotNullOrEmpty(materialLabelGroups)) {
            String message = messageSource.getMessage("label.group.name.exists",
                    null, "标签分组名称已存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        MaterialLabelGroup bean = BeanUtil.toBean(labelGroupUpdateDTO, MaterialLabelGroup.class);
        labelGroupRepository.updateById(bean);
    }

    /**
     * 查询标签群组数量
     *
     * @return 结果
     */
    @Override
    public Map<String, String> findLabelNum() {
        List<MaterialLabelGroupOrg> materialLabelGroupOrgs = materialLabelGroupOrgRepository.list();
        if (EmptyUtil.isNotNullOrEmpty(materialLabelGroupOrgs)) {
            Map<Long, Long> groupCount = calculateGroupCounts(materialLabelGroupOrgs);

            // 获取所有群组ID
            List<Long> allGroupIds = labelGroupRepository.list().stream()
                    .map(MaterialLabelGroup::getId)
                    .toList();

            // 确保每个群组ID在结果集中都有值，如果没有则设置为0
            for (Long groupId : allGroupIds) {
                groupCount.putIfAbsent(groupId, 0L);
            }

            return groupCount.entrySet().stream()
                    .collect(Collectors.toMap(
                            entry -> String.valueOf(entry.getKey()),
                            entry -> String.valueOf(entry.getValue())
                    ));
        }
        return Collections.emptyMap();
    }

    /**
     * 计算每个群组的标签数量
     *
     * @param materialLabelGroupOrgs 标签群组关联关系
     * @return 结果
     */
    private Map<Long, Long> calculateGroupCounts(List<MaterialLabelGroupOrg> materialLabelGroupOrgs) {
        if (EmptyUtil.isNullOrEmpty(materialLabelGroupOrgs)) {
            return Collections.emptyMap();
        }
        return materialLabelGroupOrgs.stream()
                .collect(Collectors.groupingBy(MaterialLabelGroupOrg::getLabelGroupId, Collectors.counting()));
    }
}
