package cn.callfans.social.api.config.server.impl.material;

import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.dto.material.label.FindLabelDTO;
import cn.callfans.social.api.config.api.dto.material.label.MaterialLabelAddOrCancelDTO;
import cn.callfans.social.api.config.api.dto.material.label.MaterialLabelFindDTO;
import cn.callfans.social.api.config.api.dto.material.label.MaterialLabelSaveDTO;
import cn.callfans.social.api.config.api.repository.MaterialLabelGroupOrgRepository;
import cn.callfans.social.api.config.api.repository.MaterialLabelOrgRepository;
import cn.callfans.social.api.config.api.repository.MaterialLabelRepository;
import cn.callfans.social.api.config.api.repository.MaterialLibraryRepository;
import cn.callfans.social.api.config.api.service.material.LabelService;
import cn.callfans.social.api.config.api.vo.material.label.MaterialLabelAddVO;
import cn.callfans.social.api.config.api.vo.material.label.MaterialLabelNumVO;
import cn.callfans.social.api.config.api.vo.material.label.MaterialLabelVO;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.MaterialLabel;
import cn.callfans.social.api.config.api.entities.MaterialLabelGroupOrg;
import cn.callfans.social.api.config.api.entities.MaterialLabelOrg;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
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

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;


@Service
@DS(DB.CS)

public class LabelServiceImpl implements LabelService {

    @Resource
    private MaterialLabelRepository materialLabelRepository;

    @Resource
    private MaterialLabelOrgRepository materialLabelOrgRepository;

    @Resource
    private MaterialLibraryRepository materialLibraryRepository;

    @Resource
    private MaterialLabelGroupOrgRepository materialLabelGroupOrgRepository;

    @Resource
    private MessageSource messageSource;


    /**
     * 保存素材标签
     *
     * @param materialLabelSaveDTO 素材标签
     */
    @Override
    public MaterialLabelAddVO saveMaterialLabel(MaterialLabelSaveDTO materialLabelSaveDTO) {
        if (EmptyUtil.isNullOrEmpty(materialLabelSaveDTO)) {
            String message = messageSource.getMessage("material.label.empty",
                    null, "素材标签不能为空", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 校验标签不能重复
        List<MaterialLabel> materialLabels = materialLabelRepository.list(new LambdaQueryWrapper<MaterialLabel>().eq(MaterialLabel::getLabelName, materialLabelSaveDTO.getLabelName()));
        if (EmptyUtil.isNotNullOrEmpty(materialLabels)) {
            String message = messageSource.getMessage("material.label.duplicate",
                    null, "素材标签重复", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        MaterialLabel bean = BeanUtil.toBean(materialLabelSaveDTO, MaterialLabel.class);
        materialLabelRepository.save(bean);
        return BeanUtil.toBean(bean, MaterialLabelAddVO.class);
    }

    /**
     * 根据枚举值或群组id查询标签集合
     *
     * @param materialLabelFind 素材标签
     * @return 结果
     */
    @Override
    public List<MaterialLabelVO> findMaterialLabelByGroupIdAndLabelEnum(MaterialLabelFindDTO materialLabelFind) {

        if (EmptyUtil.isNotNullOrEmpty(materialLabelFind.getMaterialLabelEnum())) {
            switch (materialLabelFind.getMaterialLabelEnum()) {
                case UNGROUPED -> {
                    // 查询标签和群组中间表
                    List<MaterialLabelGroupOrg> materialLabelGroupOrgs = materialLabelGroupOrgRepository.list();
                    if (EmptyUtil.isNotNullOrEmpty(materialLabelGroupOrgs)) {
                        // 查询标签标签
                        List<MaterialLabel> materialLabels = materialLabelRepository.list(new LambdaQueryWrapper<MaterialLabel>().notIn(MaterialLabel::getId, materialLabelGroupOrgs.stream().map(MaterialLabelGroupOrg::getMaterialLabelId).toList()));
                        if (EmptyUtil.isNotNullOrEmpty(materialLabels)) {
                            return BeanUtil.copyToList(materialLabels, MaterialLabelVO.class);
                        }
                    } else {
                        // 查询所有标签
                        List<MaterialLabel> materialLabels = materialLabelRepository.list();
                        if (EmptyUtil.isNotNullOrEmpty(materialLabels)) {
                            return BeanUtil.copyToList(materialLabels, MaterialLabelVO.class);
                        }
                    }
                }
                case ALL -> {
                    List<MaterialLabel> materialLabels = getMaterialLabels();
                    if (EmptyUtil.isNotNullOrEmpty(materialLabels)) {
                        return BeanUtil.copyToList(materialLabels, MaterialLabelVO.class);
                    }
                }
            }
        }
        if (EmptyUtil.isNotNullOrEmpty(materialLabelFind.getGroupId())) {

            // 根据群组id查询标签
            List<MaterialLabelGroupOrg> materialLabelGroupOrgs = materialLabelGroupOrgRepository.list(new LambdaQueryWrapper<MaterialLabelGroupOrg>().eq(MaterialLabelGroupOrg::getLabelGroupId, materialLabelFind.getGroupId()));
            if (EmptyUtil.isNotNullOrEmpty(materialLabelGroupOrgs)) {
                List<MaterialLabel> materialLabels = materialLabelRepository.list(new LambdaQueryWrapper<MaterialLabel>().in(MaterialLabel::getId, materialLabelGroupOrgs.stream().map(MaterialLabelGroupOrg::getMaterialLabelId).toList()));
                if (EmptyUtil.isNotNullOrEmpty(materialLabels)) {
                    return BeanUtil.copyToList(materialLabels, MaterialLabelVO.class);
                }
            }
        }
        return Collections.emptyList();
    }

    private List<MaterialLabel> getMaterialLabels() {
        List<MaterialLabel> materialLabels = materialLabelRepository.list();
        return materialLabels;
    }

    /**
     * 新增素材和标签关联
     *
     * @param materialLabelAddOrCancelDTO 素材和标签关联
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveLabelByMaterial(MaterialLabelAddOrCancelDTO materialLabelAddOrCancelDTO) {
        // 查询素材
        List<MaterialLibrary> materialLibraries = materialLibraryRepository.getService().listByIds(materialLabelAddOrCancelDTO.getMaterialIds());
        if (EmptyUtil.isNullOrEmpty(materialLibraries)) {
            String message = messageSource.getMessage("material.not.exists",
                    null, "素材不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 查询已有的关联关系
        List<MaterialLabelOrg> existingRelations = materialLabelOrgRepository.list(new LambdaQueryWrapper<MaterialLabelOrg>()
                .eq(MaterialLabelOrg::getMaterialLabelId, materialLabelAddOrCancelDTO.getMaterialLabelId())
                .in(MaterialLabelOrg::getMaterialLibraryId, materialLabelAddOrCancelDTO.getMaterialIds()));

        // 提取已有关联关系的标签 id
        List<String> existingLabelIds = existingRelations.stream()
                .map(MaterialLabelOrg::getMaterialLibraryId)
                .map(String::valueOf)
                .toList();

        // 过滤出没有关联关系的标签 id
        List<String> newLabelIds = materialLabelAddOrCancelDTO.getMaterialIds().stream()
                .filter(id -> !existingLabelIds.contains(id))
                .toList();

        // 批量插入
        if (EmptyUtil.isNotNullOrEmpty(newLabelIds)) {
            boolean result = materialLabelOrgRepository.saveBatch(newLabelIds.stream().map(materialId -> {
                MaterialLabelOrg materialLabelOrg = new MaterialLabelOrg();
                materialLabelOrg.setMaterialLabelId(Long.valueOf(materialLabelAddOrCancelDTO.getMaterialLabelId()));
                materialLabelOrg.setMaterialLibraryId(Long.valueOf(materialId));
                return materialLabelOrg;
            }).toList());

            if (!result) {
                String message = messageSource.getMessage("material.label.save.failed",
                        null, "新增素材标签关联失败", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }

        }

        materialLibraries.forEach(materialLibrary -> {
            if (EmptyUtil.isNullOrEmpty(materialLibrary.getAddDate())){
                // 设置添加时间
                materialLibrary.setAddDate(LocalDateTime.now());
            }
        });

        // 批量更新
        boolean result = materialLibraryRepository.getService().saveOrUpdateBatch(materialLibraries);
        if (!result) {
            String message = messageSource.getMessage("material.library.add.time.update.failed",
                    null, "更新素材库添加时间失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 取消素材和标签关联
     *
     * @param materialLabelAddOrCancelDTO 素材和标签关联
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelLabelByMaterial(MaterialLabelAddOrCancelDTO materialLabelAddOrCancelDTO) {

        // 查询素材
        List<MaterialLibrary> materialLibraries = materialLibraryRepository.getService().listByIds(materialLabelAddOrCancelDTO.getMaterialIds());
        if (EmptyUtil.isNullOrEmpty(materialLibraries)) {
            String message = messageSource.getMessage("material.not.exists",
                    null, "素材不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 查询素材标签关联
        List<MaterialLabelOrg> materialLabelOrgs = materialLabelOrgRepository.
                list(new QueryWrapper<MaterialLabelOrg>().lambda().in(MaterialLabelOrg::getMaterialLibraryId, materialLabelAddOrCancelDTO.getMaterialIds())
                        .eq(MaterialLabelOrg::getMaterialLabelId, materialLabelAddOrCancelDTO.getMaterialLabelId()));
        if (EmptyUtil.isNullOrEmpty(materialLabelOrgs)) {
            String message = messageSource.getMessage("label.material.org.not.exists",
                    null, "标签关联素材不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 批量删除关联关系
        materialLabelOrgRepository.delBatchByIds(materialLabelOrgs.stream().map(MaterialLabelOrg::getId).toList());
    }

    /**
     * 查询标签数量
     *
     * @return 结果
     */
    @Override
    public MaterialLabelNumVO findLabelNum() {
        // 统计未分组标签的数量
        MaterialLabelNumVO materialLabelNumVO = new MaterialLabelNumVO();
        // 查询标签和群组中间表
        List<MaterialLabelGroupOrg> materialLabelGroupOrgs = materialLabelGroupOrgRepository.list();
        if (EmptyUtil.isNotNullOrEmpty(materialLabelGroupOrgs)) {
            // 查询标签标签
            List<MaterialLabel> materialLabels = materialLabelRepository.list(new LambdaQueryWrapper<MaterialLabel>().notIn(MaterialLabel::getId, materialLabelGroupOrgs.stream().map(MaterialLabelGroupOrg::getMaterialLabelId).toList()));
            if (EmptyUtil.isNotNullOrEmpty(materialLabels)) {
                materialLabelNumVO.setUngrouped(String.valueOf(materialLabels.size()));
            }
        } else {
            // 查询所有标签
            List<MaterialLabel> materialLabels = materialLabelRepository.list();
            if (EmptyUtil.isNotNullOrEmpty(materialLabels)) {
                materialLabelNumVO.setUngrouped(String.valueOf(materialLabels.size()));
            }
        }
        // 统计全部标签的数量
        long allNum = materialLabelRepository.getService().count();
        if (EmptyUtil.isNotNullOrEmpty(allNum)) {
            materialLabelNumVO.setAll(String.valueOf(allNum));
        }
        return materialLabelNumVO;
    }


    /**
     * 根据标签名称查询标签
     *
     * @param findLabelDTO 标签名称
     */
    @Override
    public List<MaterialLabelVO> findLabelByName(FindLabelDTO findLabelDTO) {
        // 根据名称模糊查询
        if (EmptyUtil.isNotNullOrEmpty(findLabelDTO.getLabelName())) {
            List<MaterialLabel> materialLabels = materialLabelRepository.list(new LambdaQueryWrapper<MaterialLabel>().like(MaterialLabel::getLabelName, findLabelDTO.getLabelName()));

            if (EmptyUtil.isNotNullOrEmpty(materialLabels)) {
                return BeanUtil.copyToList(materialLabels, MaterialLabelVO.class);
            }
            // 没有传递名称查询全部
        } else {
            List<MaterialLabel> materialLabels = materialLabelRepository.list();
            if (EmptyUtil.isNotNullOrEmpty(materialLabels)) {
                return BeanUtil.copyToList(materialLabels, MaterialLabelVO.class);
            }
        }
        return Collections.emptyList();
    }
}
