package cn.callfans.social.api.config.server.impl.material;


import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.dto.material.folder.*;
import cn.callfans.social.api.config.api.repository.MaterialFolderRepository;
import cn.callfans.social.api.config.api.repository.MaterialLibraryFolderOrgRepository;
import cn.callfans.social.api.config.api.repository.MaterialLibraryRepository;
import cn.callfans.social.api.config.api.service.material.FolderService;
import cn.callfans.social.api.config.api.vo.material.folder.MaterialFolderAddVO;
import cn.callfans.social.api.config.api.vo.material.folder.MaterialFolderVO;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.MaterialFolder;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
import cn.callfans.social.api.config.api.entities.MaterialLibraryFolderOrg;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@DS(DB.CS)

public class FolderServiceImpl implements FolderService {

    @Resource
    private MaterialFolderRepository materialFolderRepository;

    @Resource
    private MaterialLibraryFolderOrgRepository materialLibraryFolderOrgRepository;

    @Resource
    private MaterialLibraryRepository materialLibraryRepository;

    @Resource
    private MessageSource messageSource;

    /**
     * 查询素材文件夹树结构
     *
     * @return 结果
     */
    @Override
    public List<MaterialFolderVO> findMaterialFolderByTree() {
        List<MaterialFolder> materialFolders = materialFolderRepository.list(Wrappers.lambdaQuery(MaterialFolder.class)
                .orderByAsc(MaterialFolder::getUpdateTime));
//        List<MaterialFolder> materialFolders = materialLibraryFolderOrgRepository.getFolderTotal();
        if (EmptyUtil.isNotNullOrEmpty(materialFolders)) {
            return getMaterialFolderByTree(materialFolders);
        }
        return Collections.emptyList();
    }

    /**
     * 获取素材文件夹树结构
     *
     * @param materialFolders 素材文件夹列表
     * @return 结果
     */
    private List<MaterialFolderVO> getMaterialFolderByTree(List<MaterialFolder> materialFolders) {
        // 构建树结构
        Map<Long, MaterialFolderVO> folderMap = new HashMap<>();
        for (MaterialFolder folder : materialFolders) {
            MaterialFolderVO vo = PropertyUtils.copy(folder, MaterialFolderVO.class);
            vo.setFileCount(folder.getFolderFileNum());
            vo.setMaterialFolderIds(materialLibraryFolderOrgRepository.getService().list(
                    Wrappers.<MaterialLibraryFolderOrg>lambdaQuery().eq(MaterialLibraryFolderOrg::getMaterialFolderId, folder.getId()))
                    .stream().map(MaterialLibraryFolderOrg::getMaterialLibraryId).distinct().toList());
            folderMap.put(folder.getId(), vo);
        }

        List<MaterialFolderVO> rootFolders = new ArrayList<>();
        for (MaterialFolderVO vo : folderMap.values()) {
            vo.setFileCount(vo.getMaterialFolderIds().size());
            String parentId = vo.getParentId();
            if (vo.getParentId() == null || !folderMap.containsKey(Long.parseLong(vo.getParentId()))) {
                rootFolders.add(vo);
            } else {
                while (StrUtil.isNotBlank(parentId) && !"0".equals(parentId)) {
                    MaterialFolderVO parent = folderMap.get(Long.parseLong(parentId));
                    if (parent.getChildren() == null) {
                        parent.setChildren(new ArrayList<>());
                    }
                    // 拒绝父子互食
                    if (!parent.getChildren().contains(vo)) {
                        parent.getChildren().add(vo);
                    }
                    // 判断父文件夹和子文件夹文件是否重复
                    List<String> libIds = vo.getMaterialFolderIds().stream().filter(item -> !parent.getMaterialFolderIds().contains(item)).toList();
                    if (CollUtil.isNotEmpty(libIds)) {
                        List<String> strings = new ArrayList<>(Collections.unmodifiableList(parent.getMaterialFolderIds()));
                        strings.addAll(libIds);
                        parent.setMaterialFolderIds(strings);
                    }
                    parent.setFileCount(parent.getMaterialFolderIds().size());
                    vo = parent;
                    parentId = parent.getParentId();
                }
            }
        }

        // 按照创建时间倒序排序根节点
//        rootFolders.sort((vo1, vo2) -> {
////            MaterialFolder folder1 = materialFolders.stream().filter(f -> f.getId().toString().equals(vo1.getId())).findFirst().orElse(null);
////            MaterialFolder folder2 = materialFolders.stream().filter(f -> f.getId().toString().equals(vo2.getId())).findFirst().orElse(null);
////            assert folder2 != null;
////            assert folder1 != null;
//            return vo1.getSortIndex().compareTo(vo2.getSortIndex());
//        });
        rootFolders.sort(Comparator.comparingInt(MaterialFolderVO::getSortIndex));
        return rootFolders;
    }


    /**
     * 新增素材文件夹
     *
     * @param materialFolderSaveDTO 新增素材文件夹参数
     */
    @Override
    public MaterialFolderAddVO saveMaterialFolder(MaterialFolderSaveDTO materialFolderSaveDTO) {
        if (EmptyUtil.isNullOrEmpty(materialFolderSaveDTO.getFolderName())) {
            String message = messageSource.getMessage("folder.name.required",
                    null, "文件夹名称不能为空", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 校验父文件夹名称不能重复
        List<MaterialFolder> materialFolders = materialFolderRepository.list(new QueryWrapper<MaterialFolder>().lambda()
                .eq(MaterialFolder::getParentId, materialFolderSaveDTO.getParentId()));
        if (materialFolders.stream().anyMatch(folder -> folder.getFolderName().equals(materialFolderSaveDTO.getFolderName()))) {
            String message = messageSource.getMessage("folder.name.exists",
                    null, "文件夹名称已存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        materialFolders.forEach(folder -> {
           folder.setSortIndex(folder.getSortIndex() + 1);
        });
        MaterialFolder materialFolder = BeanUtil.toBean(materialFolderSaveDTO, MaterialFolder.class);
        materialFolder.setFolderName(materialFolderSaveDTO.getFolderName());
        materialFolder.setParentId(materialFolderSaveDTO.getParentId() == null ? 0 : Long.parseLong(materialFolderSaveDTO.getParentId()));
        materialFolders.add(materialFolder);
        boolean result = materialFolderRepository.getService().saveOrUpdateBatch(materialFolders);
//        boolean result = materialFolderRepository.saveOrUpdate(materialFolder);
        if (!result) {
            String message = messageSource.getMessage("folder.save.or.update.failed",
                    null, "新增素材文件夹或修改失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        return BeanUtil.toBean(materialFolder, MaterialFolderAddVO.class);
    }

    /**
     * 删除素材文件夹
     *
     * @param materialFolderDelDTO 删除素材文件夹参数
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMaterialFolder(MaterialFolderDelDTO materialFolderDelDTO) {
        // 查询素材文件夹
        MaterialFolder materialFolder = materialFolderRepository.getById(materialFolderDelDTO.getMaterialFolderId());
        if (EmptyUtil.isNullOrEmpty(materialFolder)) {
            String message = messageSource.getMessage("folder.not.exists",
                    null, "素材文件夹不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 校验是否有子文件夹，是则无法删除
        if (EmptyUtil.isNotNullOrEmpty(materialFolderRepository.list(new LambdaQueryWrapper<MaterialFolder>().eq(MaterialFolder::getParentId, materialFolder.getId())))) {
            String message = messageSource.getMessage("folder.has.children.cannot.delete",
                    null, "素材文件夹有子文件夹，无法删除", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        boolean result = materialFolderRepository.getService().removeById(materialFolder);
        if (!result) {
            String message = messageSource.getMessage("folder.delete.failed",
                    null, "删除素材文件夹失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 删除文件夹中的素材，只删除与该文件夹有唯一绑定关系的素材
        List<MaterialLibraryFolderOrg> materialLibraryFolderOrgs = materialLibraryFolderOrgRepository.list(new LambdaQueryWrapper<MaterialLibraryFolderOrg>()
                .eq(MaterialLibraryFolderOrg::getMaterialFolderId, materialFolder.getId()));
        if (EmptyUtil.isNotNullOrEmpty(materialLibraryFolderOrgs)) {
            List<String> materialIdsToDelete = new ArrayList<>();
            for (MaterialLibraryFolderOrg org : materialLibraryFolderOrgs) {
                String materialId = org.getMaterialLibraryId();
                // 查询该素材与其他文件夹的绑定关系
                if (!materialLibraryFolderOrgRepository.getService().exists(new LambdaQueryWrapper<MaterialLibraryFolderOrg>()
                        .eq(MaterialLibraryFolderOrg::getMaterialLibraryId, materialId)
                        .ne(MaterialLibraryFolderOrg::getMaterialFolderId, materialFolder.getId()))) {
                    materialIdsToDelete.add(materialId);
                }
            }

            if (!materialIdsToDelete.isEmpty()) {
                boolean res = materialLibraryRepository.getService().removeBatchByIds(materialIdsToDelete);
                if (!res) {
                    String message = messageSource.getMessage("folder.material.delete.failed",
                            null, "删除素材文件夹中的素材失败", LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
            }
            // 删除关联关系
            boolean res = materialLibraryFolderOrgRepository.getService().remove(new LambdaQueryWrapper<MaterialLibraryFolderOrg>()
                    .in(MaterialLibraryFolderOrg::getMaterialFolderId, materialFolderDelDTO.getMaterialFolderId()));
            if (!res) {
                String message = messageSource.getMessage("folder.material.org.delete.failed",
                        null, "删除素材文件夹关联失败", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        }
    }


    /**
     * 更新素材文件夹
     *
     * @param materialFolderUpdateDTO 更新素材文件夹参数
     */
    @Override
    public MaterialFolderAddVO updateMaterialFolder(MaterialFolderUpdateDTO materialFolderUpdateDTO) {

        // 查询素材文件夹
        MaterialFolder materialFolder = materialFolderRepository.getById(materialFolderUpdateDTO.getMaterialFolderId());
        if (EmptyUtil.isNullOrEmpty(materialFolder)) {
            String message = messageSource.getMessage("folder.not.exists",
                    null, "素材文件夹不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 校验父文件夹名称不能重复 排除自己
        List<MaterialFolder> materialFolders = materialFolderRepository.list(
                new QueryWrapper<MaterialFolder>()
                        .lambda()
                        .eq(MaterialFolder::getParentId, materialFolderUpdateDTO.getParentId())
//                        .ne(MaterialFolder::getId, Long.parseLong(materialFolderUpdateDTO.getMaterialFolderId()))
                        .orderByAsc(MaterialFolder::getSortIndex)
        );
        materialFolders.forEach(folder -> folder.setSortIndex(materialFolders.indexOf(folder)));
        materialFolders.removeIf(folder -> folder.getId().toString().equals(materialFolderUpdateDTO.getMaterialFolderId()));
        if (materialFolders.stream().anyMatch(folder -> folder.getFolderName().equals(materialFolder.getFolderName()))) {
            String message = messageSource.getMessage("folder.name.exists",
                    null, "文件夹名称已存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

//        List<MaterialFolder> updateFolders = new ArrayList<>(materialFolders.stream().filter(folder -> folder.getSortIndex() >= materialFolderUpdateDTO.getSortIndex()).toList());
//        updateFolders.forEach(folder -> {
//            folder.setSortIndex(folder.getSortIndex() + 1);
//        });
        if (materialFolderUpdateDTO.getSortIndex() > materialFolder.getSortIndex() ) {
            // 向下拖动文件夹位置，需要将目标位置及目标位置后的文件夹向后移动一位
            // 大于等于目标位置的文件夹 ++
            materialFolders.stream().filter(folder -> folder.getSortIndex() >= materialFolderUpdateDTO.getSortIndex()).forEach(folder -> folder.setSortIndex(folder.getSortIndex() - 1));
        } else if (materialFolderUpdateDTO.getSortIndex() < materialFolder.getSortIndex()) {
            // 向上拖动文件夹位置，需要将源文件夹后及目标位置前的文件夹向前移动一位
            // 大于元位置 小于目标位置的文件夹 --
            materialFolders.stream().filter(folder -> folder.getSortIndex() >= materialFolderUpdateDTO.getSortIndex()
                    && folder.getSortIndex() <= materialFolder.getSortIndex()).forEach(folder -> folder.setSortIndex(folder.getSortIndex() + 1));
        }
        // 大于等于目标位置的文件夹 ++
//        materialFolders.stream().filter(folder -> folder.getSortIndex() > materialFolderUpdateDTO.getSortIndex()).forEach(folder -> folder.setSortIndex(folder.getSortIndex() + 1));
        // 大于元位置 小于目标位置的文件夹 --
//        materialFolders.stream().filter(folder -> folder.getSortIndex() >= materialFolder.getSortIndex()
//                && folder.getSortIndex() <= materialFolderUpdateDTO.getSortIndex()).forEach(folder -> folder.setSortIndex(folder.getSortIndex() - 1));

        MaterialFolder bean = BeanUtil.toBean(materialFolderUpdateDTO, MaterialFolder.class);
        bean.setId(Long.parseLong(materialFolderUpdateDTO.getMaterialFolderId()));
        bean.setFolderName(materialFolderUpdateDTO.getFolderName());
        materialFolders.add(bean);
        materialFolderRepository.getService().saveOrUpdateBatch(materialFolders);
        return BeanUtil.toBean(materialFolder, MaterialFolderAddVO.class);
    }

    /**
     * 查询素材文件夹
     *
     * @param materialFolderFindDTO 查询素材文件夹参数
     * @return 结果
     */
    @Override
    public List<MaterialFolderVO> findMaterialFolder(MaterialFolderFindDTO materialFolderFindDTO) {
        // 模糊查询素材文件夹
        List<MaterialFolder> materialFolders = materialFolderRepository.list(new LambdaQueryWrapper<MaterialFolder>()
                .like(MaterialFolder::getFolderName, materialFolderFindDTO.getFolderName())
                .eq(Objects.nonNull(materialFolderFindDTO.getParentId()), MaterialFolder::getParentId, materialFolderFindDTO.getParentId()));

        List<MaterialFolderVO> materialFolderByTree = null;
        if (EmptyUtil.isNotNullOrEmpty(materialFolders)) {
            // 构建树结构
            materialFolderByTree = getMaterialFolderByTree(materialFolders);
        }
        return materialFolderByTree;
    }

    /**
     * 素材文件夹关联素材
     *
     * @param materialFolderAddDTO 素材文件夹关联素材参数
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveFolderByMaterial(MaterialFolderAddDTO materialFolderAddDTO) {

        // 校验素材文件夹是否存在
        if (EmptyUtil.isNullOrEmpty(materialFolderAddDTO.getFolderIds()) && EmptyUtil.isNullOrEmpty(materialFolderAddDTO.getFolderDelIds())) {
            return;
        }
        // 查询素材
        List<MaterialLibrary> materialLibraries = materialLibraryRepository.getService().listByIds(materialFolderAddDTO.getMaterialIds());
        if (EmptyUtil.isNullOrEmpty(materialLibraries)) {
            String message = messageSource.getMessage("material.not.exists",
                    null, "素材不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 新增素材文件夹关联素材
        if (EmptyUtil.isNotNullOrEmpty(materialFolderAddDTO.getFolderIds())) {
            // 查询关联关系
            List<MaterialLibraryFolderOrg> existingRelations = materialLibraryFolderOrgRepository.list(new LambdaQueryWrapper<MaterialLibraryFolderOrg>()
                    .in(MaterialLibraryFolderOrg::getMaterialFolderId, materialFolderAddDTO.getFolderIds())
                    .in(MaterialLibraryFolderOrg::getMaterialLibraryId, materialFolderAddDTO.getMaterialIds()));
            // 提取已有关联关系的素材 id
            List<String> existingLabelIds = existingRelations.stream()
                    .map(MaterialLibraryFolderOrg::getMaterialFolderId)
                    .map(String::valueOf)
                    .toList();
            // 过滤出没有关联关系的素材 id
            List<String> newFolderIds = materialFolderAddDTO.getFolderIds().stream()
                    .filter(id -> !existingLabelIds.contains(id))
                    .toList();
            List<MaterialLibraryFolderOrg> materialLibraryFolderOrgList = new ArrayList<>();
            if (EmptyUtil.isNotNullOrEmpty(newFolderIds)) {
                for (String newFolderId : newFolderIds) {
                    for (String materialId : materialFolderAddDTO.getMaterialIds()) {
                        MaterialLibraryFolderOrg materialLibraryFolderOrg = new MaterialLibraryFolderOrg();
                        materialLibraryFolderOrg.setMaterialFolderId(newFolderId);
                        materialLibraryFolderOrg.setMaterialLibraryId(materialId);
                        materialLibraryFolderOrgList.add(materialLibraryFolderOrg);
                    }
                }

                // 批量插入
                boolean result = materialLibraryFolderOrgRepository.getService().saveOrUpdateBatch(materialLibraryFolderOrgList);
                if (!result) {
                    String message = messageSource.getMessage("folder.material.save.failed",
                            null, "新增素材文件夹关联素材失败", LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
            }


        }

        // 删除素材文件夹关联素材删除素材文件夹关联素材
        if (EmptyUtil.isNotNullOrEmpty(materialFolderAddDTO.getFolderDelIds())) {
            materialLibraryFolderOrgRepository.getService().remove(new LambdaQueryWrapper<MaterialLibraryFolderOrg>()
                    .in(MaterialLibraryFolderOrg::getMaterialFolderId, materialFolderAddDTO.getFolderDelIds())
                    .in(MaterialLibraryFolderOrg::getMaterialLibraryId, materialFolderAddDTO.getMaterialIds()));
        }


        materialLibraries.forEach(materialLibrary -> {
            if (EmptyUtil.isNullOrEmpty(materialLibrary.getAddDate())) {
                // 设置添加时间
                materialLibrary.setAddDate(LocalDateTime.now());
            }
        });

        // 批量更新
        boolean result = materialLibraryRepository.getService().saveOrUpdateBatch(materialLibraries);
        if (!result) {
            String message = messageSource.getMessage("material.add.time.update.failed",
                    null, "更新素材库添加时间失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }


    /**
     * 取消素材文件夹关联素材
     *
     * @param materialFolderCancelDTO 取消素材
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelFolderByMaterial(MaterialFolderCancelDTO materialFolderCancelDTO) {

        // 查询素材
        List<MaterialLibrary> materialLibraries = materialLibraryRepository.getService().listByIds(materialFolderCancelDTO.getMaterialIds());
        if (EmptyUtil.isNullOrEmpty(materialLibraries)) {
            String message = messageSource.getMessage("material.not.exists",
                    null, "素材不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 查询素材文件夹关联素材
        List<MaterialLibraryFolderOrg> materialLibraryFolderOrgs = materialLibraryFolderOrgRepository.
                list(new QueryWrapper<MaterialLibraryFolderOrg>().lambda().in(MaterialLibraryFolderOrg::getMaterialFolderId, materialFolderCancelDTO.getFolderIds()));
        if (EmptyUtil.isNullOrEmpty(materialLibraryFolderOrgs)) {
            String message = messageSource.getMessage("folder.material.org.not.exists",
                    null, "素材文件夹关联素材不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 批量删除关联关系
        boolean result = materialLibraryFolderOrgRepository.getService().remove(new LambdaQueryWrapper<MaterialLibraryFolderOrg>().in(MaterialLibraryFolderOrg::getMaterialFolderId, materialFolderCancelDTO.getFolderIds())
                .in(MaterialLibraryFolderOrg::getMaterialLibraryId, materialFolderCancelDTO.getMaterialIds()));
        if (!result) {
            String message = messageSource.getMessage("folder.material.cancel.failed",
                    null, "取消素材文件夹关联素材失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    /**
     * 查询文件夹下素材数量
     *
     * @return 结果
     */
    @Override
    public Map<Long, String> findFolderNum() {
        // 1. 查询所有素材-文件夹关联关系
        List<MaterialLibraryFolderOrg> materialLibraryFolderOrgs = materialLibraryFolderOrgRepository.list();
        if (EmptyUtil.isNullOrEmpty(materialLibraryFolderOrgs)) {
            return Collections.emptyMap();
        }

        // 2. 统计每个文件夹的直接不重复素材数量
        Map<String, Set<String>> directMaterialMap = new HashMap<>();
        for (MaterialLibraryFolderOrg org : materialLibraryFolderOrgs) {
            String folderId = org.getMaterialFolderId();
            String materialId = org.getMaterialLibraryId();
            directMaterialMap.computeIfAbsent(folderId, k -> new HashSet<>()).add(materialId);
        }
        Map<String, Integer> directCountMap = directMaterialMap.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().size()));

        // 3. 获取所有需要处理的文件夹ID（包含父文件夹）
        Set<String> allFolderIds = new HashSet<>(directCountMap.keySet());
        directCountMap.keySet().forEach(folderId -> {
            String currentId = folderId;
            while (true) {
                MaterialFolder folder = materialFolderRepository.getById(currentId);
                if (folder == null || folder.getParentId() == null) break;
                currentId = folder.getParentId().toString();
                allFolderIds.add(currentId);
            }
        });

        // 4. 批量查询所有相关文件夹
        List<MaterialFolder> materialFolders = materialFolderRepository.getService().listByIds(allFolderIds);

        // 5. 构建文件夹父子关系和映射表
        Map<Long, MaterialFolder> folderMap = materialFolders.stream()
                .collect(Collectors.toMap(MaterialFolder::getId, Function.identity()));
        Map<Long, List<Long>> childrenMap = new HashMap<>(); // 父ID -> 子ID列表

        materialFolders.forEach(folder -> {
            Long parentId = Optional.ofNullable(folder.getParentId()).orElse(0L);
            childrenMap.computeIfAbsent(parentId, k -> new ArrayList<>()).add(folder.getId());
        });

        // 6. 计算总数量（后序遍历）
        Map<Long, Integer> totalCountMap = new HashMap<>();
        Map<Long, Set<String>> allMaterialsMap = new HashMap<>(); // 记录每个文件夹下的所有素材ID
        materialFolders.forEach(folder -> {
            if (!totalCountMap.containsKey(folder.getId())) {
                calculateTotal(folder.getId(), childrenMap, directMaterialMap, totalCountMap, allMaterialsMap);
            }
        });

        // 7. 转换结果格式
        return totalCountMap.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> String.valueOf(entry.getValue())
                ));
    }

    // 递归计算总数方法
    private void calculateTotal(Long folderId,
                                Map<Long, List<Long>> childrenMap,
                                Map<String, Set<String>> directMaterialMap,
                                Map<Long, Integer> totalCount,
                                Map<Long, Set<String>> allMaterialsMap) {
        // 已经计算过则跳过
        if (totalCount.containsKey(folderId)) return;

        Set<String> allMaterials = new HashSet<>();
        // 先添加直接素材
        allMaterials.addAll(directMaterialMap.getOrDefault(folderId.toString(), new HashSet<>()));

        // 计算子文件夹总数
        int childrenTotal = 0;
        for (Long childId : childrenMap.getOrDefault(folderId, Collections.emptyList())) {
            calculateTotal(childId, childrenMap, directMaterialMap, totalCount, allMaterialsMap);
            Set<String> childMaterials = allMaterialsMap.get(childId);
            int newMaterialsCount = 0;
            for (String materialId : childMaterials) {
                if (allMaterials.add(materialId)) {
                    newMaterialsCount++;
                }
            }
            childrenTotal += newMaterialsCount;
        }

        // 当前总数 = 直接数量 + 子文件夹新增数量
        totalCount.put(folderId, allMaterials.size());
        allMaterialsMap.put(folderId, allMaterials);
    }

}