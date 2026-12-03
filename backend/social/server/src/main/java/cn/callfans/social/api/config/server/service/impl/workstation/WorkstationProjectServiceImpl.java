package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.commons.config.DB;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.workstation.ProjectDetailVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectSlotVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectVO;
import cn.callfans.social.api.config.api.entities.workstation.Project;
import cn.callfans.social.api.config.api.entities.workstation.ProjectSlot;
import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import cn.callfans.social.api.config.api.enums.DeviceStatus;
import cn.callfans.social.api.config.api.req.CreateProjectDTO;
import cn.callfans.social.api.config.api.req.UpdateProjectDTO;
import cn.callfans.social.api.config.api.repository.workstation.ProjectRepository;
import cn.callfans.social.api.config.api.repository.workstation.ProjectSlotRepository;
import cn.callfans.social.api.config.api.service.workstation.IWorkstationProjectService;
import com.alibaba.fastjson.JSON;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.Serializable;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * 工作站项目服务实现。
 * <p>
 * 全部走 stream + batch 操作,基础字段(createTime / creatorId / version 等)
 * 由 BaseProfile 的 MetaObjectHandler 自动填充,本类不手动 set。
 *
 * @author lja
 * @since 2026-08-27
 */
@Slf4j
@Service
@DS(DB.CS)
public class WorkstationProjectServiceImpl implements IWorkstationProjectService {

    /** 批量下限(对应 UI "请批量大于20台" 提示) */
    private static final int MIN_BATCH_SIZE = 20;

    @Resource
    private ProjectRepository projectRepository;

    @Resource
    private ProjectSlotRepository projectSlotRepository;

    @Resource
    private IArmNodesService armNodesService;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    // ============================================================
    // 查
    // ============================================================

    @Override
    public List<ProjectVO> listProjects(String keyword) {
        LambdaQueryWrapper<Project> q = Wrappers.<Project>lambdaQuery()
                .orderByDesc(Project::getUpdateTime)
                .orderByDesc(Project::getId);
        // 项目名称模糊查询(LIKE),null/空 = 全量
        if (keyword != null && !keyword.isBlank()) {
            q.like(Project::getProjectName, keyword.trim());
        }
        List<Project> projects = projectRepository.list(q);
        if (projects.isEmpty()) return Collections.emptyList();

        // 一次查出所有项目的槽位记录(含 projectId / deviceId),避免 N+1
        List<Long> projectIds = projects.stream().map(Project::getId).toList();
        List<ProjectSlot> allSlotRows = projectIds.isEmpty()
                ? Collections.emptyList()
                : projectSlotRepository.list(
                        Wrappers.<ProjectSlot>lambdaQuery()
                                .in(ProjectSlot::getProjectId, projectIds)
                                .eq(ProjectSlot::getDeleted, 0)
                );

        // 单项目内 slot 行数(用于 Level 2 项目展示,语义不变)
        Map<Long, Long> countByProject = allSlotRows.stream()
                .collect(Collectors.groupingBy(
                        ProjectSlot::getProjectId,
                        Collectors.counting()
                ));

        // 父子层级:parent_id IS NULL = Level 1(顶级);否则 Level 2(二级子项目,最多 2 层)
        Map<Long, Integer> levelById = projects.stream()
                .collect(Collectors.toMap(Project::getId, p ->
                        p.getParentId() == null ? 1 : 2));
        // 直接子项目 ID 列表(基于 parent_id == this.id)
        Map<Long, List<Long>> childrenByProjectId = projects.stream()
                .filter(p -> p.getParentId() != null)
                .collect(Collectors.groupingBy(
                        Project::getParentId,
                        Collectors.mapping(Project::getId, Collectors.toList())
                ));
        // 直接子项目数(用于 childCount 字段)
        Map<Long, Long> childCountById = childrenByProjectId.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> (long) e.getValue().size()));

        // Level 1 项目 "自己 + 子项目按 deviceId 去重" 的设备数量:
        // 同设备的 slot 只能算一次,即使自己绑了、子项目也绑了,也只 +1。
        Map<Long, Integer> mergedDeviceCountByProject = new HashMap<>();
        Map<Long, Set<Long>> deviceIdsByProject = allSlotRows.stream()
                .filter(s -> s.getDeviceId() != null)
                .collect(Collectors.groupingBy(
                        ProjectSlot::getProjectId,
                        Collectors.mapping(ProjectSlot::getDeviceId, Collectors.toSet())
                ));
        for (Long pid : projectIds) {
            if (levelById.getOrDefault(pid, 1) != 1) continue; // 只算 Level 1
            Set<Long> merged = new HashSet<>(deviceIdsByProject.getOrDefault(pid, Collections.emptySet()));
            List<Long> childIds = childrenByProjectId.getOrDefault(pid, Collections.emptyList());
            for (Long cid : childIds) {
                merged.addAll(deviceIdsByProject.getOrDefault(cid, Collections.emptySet()));
            }
            mergedDeviceCountByProject.put(pid, merged.size());
        }

        // 先把所有项目转 VO(无 children)
        Map<Long, ProjectVO> voById = new HashMap<>(projects.size());
        List<ProjectVO> all = new ArrayList<>(projects.size());
        for (Project p : projects) {
            int slotCount;
            if (levelById.getOrDefault(p.getId(), 1) == 1) {
                // Level 1: 自己 + 子项目按 deviceId 去重
                slotCount = mergedDeviceCountByProject.getOrDefault(p.getId(), 0);
            } else {
                // Level 2: 维持原语义(自身 slot 行数)
                slotCount = countByProject.getOrDefault(p.getId(), 0L).intValue();
            }
            ProjectVO vo = toVO(p, slotCount);
            vo.setParentId(p.getParentId() == null ? null : str(p.getParentId()));
            vo.setLevel(levelById.getOrDefault(p.getId(), 1));
            vo.setChildCount(childCountById.getOrDefault(p.getId(), 0L).intValue());
            all.add(vo);
            voById.put(p.getId(), vo);
        }

        // 构建树:把子项目挂到父项目的 children;顶级项目(parent_id IS NULL)保留在根列表
        List<ProjectVO> roots = new ArrayList<>();
        for (ProjectVO vo : all) {
            if (vo.getParentId() == null) {
                roots.add(vo);
            } else {
                ProjectVO parent = voById.get(Long.valueOf(vo.getParentId()));
                if (parent != null) {
                    if (parent.getChildren() == null) {
                        parent.setChildren(new ArrayList<>());
                    }
                    parent.getChildren().add(vo);
                }
            }
        }

        // 树内按 level asc / id desc 排序(roots 同理);Jackson 序列化时 children=null 不出现
        sortRecursively(roots);
        return roots;
    }

    /**
     * 递归按 (level asc, id desc) 排序树节点。
     * <p>Level 1 在前,Level 2 在后;同层内 id 大的在前(update_time 新)。
     */
    private void sortRecursively(List<ProjectVO> nodes) {
        if (nodes == null || nodes.isEmpty()) return;
        nodes.sort(Comparator.<ProjectVO, Integer>comparing(ProjectVO::getLevel)
                .thenComparing(ProjectVO::getId, Comparator.reverseOrder()));
        for (ProjectVO node : nodes) {
            if (node.getChildren() != null && !node.getChildren().isEmpty()) {
                sortRecursively(node.getChildren());
            }
        }
    }

    @Override
    public List<ProjectSlotVO> listSlots(String projectId) {
        if (projectId == null) return Collections.emptyList();
        return projectSlotRepository.list(
                Wrappers.<ProjectSlot>lambdaQuery()
                        .eq(ProjectSlot::getProjectId, projectId)
                        .orderByAsc(ProjectSlot::getNodeId)
                        .orderByAsc(ProjectSlot::getSlotNumber)
        ).stream()
                .map(this::toSlotVO)
                .toList();
    }

    @Override
    public Project getById(String projectId) {
        if (projectId == null) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.id.missing"));
        }
        Project project = projectRepository.getById(projectId);
        if (project == null) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.not.exists", projectId));
        }
        return project;
    }

    @Override
    public ProjectDetailVO getProjectDetail(String projectId) {
        Project project = getById(projectId);
        List<ProjectSlotVO> slots = listSlots(projectId);

        // 计算 chipCount / available / unavailable(从 slot.device_id 反查 mobile_device)
        int chipCount = 0;
        int availableCount = 0;
        int unavailableCount = 0;
        List<Long> deviceIds = slots.stream()
                .map(ProjectSlotVO::getDeviceId)
                .filter(Objects::nonNull)
                .map(this::parseLongSafe)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (!deviceIds.isEmpty()) {
            List<MobileDevice> boundDevices = mobileDeviceService.list(
                    Wrappers.<MobileDevice>lambdaQuery()
                            .in(MobileDevice::getId, deviceIds)
                            .eq(MobileDevice::getDeleted, 0)
            );
            chipCount = (int) boundDevices.stream().map(MobileDevice::getNodeId).filter(Objects::nonNull).distinct().count();
            for (MobileDevice d : boundDevices) {
                // 可用判定(全部满足):
                // 1. 已完成一键新机/初始化(deployed=true)
                // 2. 设备在线(device_status='ONLINE')
                // 3. ADB 连通 + 最近检测成功(conn_ip 非空)
                // 4. 已配置代理且代理开启(proxy_ip 非空 → 配置 + 开启)
                // 5. 未被人工禁用(is_lock=false)
                boolean inited = Boolean.TRUE.equals(d.getDeployed());
                boolean online = DeviceStateEnum.ONLINE.toString().equalsIgnoreCase(d.getDeviceStatus());
                boolean adbOk = d.getConnIp() != null && !d.getConnIp().isBlank();
                boolean proxyOn = d.getProxyIp() != null && !d.getProxyIp().isBlank();
                boolean notLocked = !Boolean.TRUE.equals(d.getIsLock());
                if (inited && online && adbOk && proxyOn && notLocked) {
                    availableCount++;
                } else {
                    unavailableCount++;
                }
            }
        }

        ProjectDetailVO detail = new ProjectDetailVO();
        detail.setProjectName(project.getProjectName());
        detail.setProjectId(String.valueOf(project.getId()));
        detail.setChipCount(chipCount);
        detail.setScopeCount(slots.size());
        detail.setAvailableCount(availableCount);
        detail.setUnavailableCount(unavailableCount);
        detail.setDeviceStatus(resolveDeviceStatus(availableCount, unavailableCount));
        return detail;
    }

    /**
     * 设备状态摘要:全可用 / 部分可用 / 不可用 / 无设备。
     */
    private DeviceStatus resolveDeviceStatus(int available, int unavailable) {
        int total = available + unavailable;
        if (total == 0) return DeviceStatus.NONE;
        if (unavailable == 0) return DeviceStatus.ALL_AVAILABLE;
        if (available == 0) return DeviceStatus.UNAVAILABLE;
        return DeviceStatus.PARTIAL;
    }

    // ============================================================
    // 增
    // ============================================================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ProjectVO createProject(CreateProjectDTO param) {
        // 1. 校验
        validateCreateParam(param);

        String name = param.getProjectName().trim();
        List<String> deviceIds = param.getDeviceIds();

        // 2. 名称唯一性
        boolean exists = projectRepository.list(
                Wrappers.<Project>lambdaQuery()
                        .eq(Project::getProjectName, name)
        ).stream().findAny().isPresent();
        if (exists) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.name.duplicate", name));
        }

        // 3. 父项目层级校验(parent 必须 Level 1;最多 2 层)
        Long parentIdLong = null;
        if (param.getParentId() != null && !param.getParentId().isBlank()) {
            parentIdLong = validateAndFetchLevel1Parent(param.getParentId());
        }

        // 4. 解析设备(deviceIds 设备级直绑,空 = 不绑定任何设备,后续编辑再加)
        List<MobileDevice> boundDevices = resolveDevicesByIds(deviceIds);
        if (boundDevices.isEmpty()) {
            log.warn("项目 [{}] 创建时未选择设备,绑定槽位为空", name);
        } else if (boundDevices.size() < MIN_BATCH_SIZE) {
            // 5. 批量下限软提示
            log.warn("项目 [{}] 匹配设备数 {} 少于下限 {}",
                    name, boundDevices.size(), MIN_BATCH_SIZE);
        }

        // 6. 写入 project(BaseProfile 字段由 MetaObjectHandler 自动填充)
        Project entity = new Project();
        entity.setProjectName(name);
        entity.setFilterSnapshot(JSON.toJSONString(param));
        entity.setParentId(parentIdLong);
        projectRepository.save(entity);
        Long projectId = entity.getId();
        if (projectId == null) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.create.failed"));
        }

        // 7. 批量写入 project_slot(按设备所属节点分组生成 slot_index)
        List<ProjectSlot> slots = buildSlots(projectId, boundDevices);
        if (!slots.isEmpty()) {
            projectSlotRepository.saveBatch(slots);
        }

        // 8. 装配返回(含 level / parentId 让前端构建树)
        ProjectVO vo = toVO(entity, slots.size());
        vo.setLevel(parentIdLong == null ? 1 : 2);
        vo.setParentId(parentIdLong == null ? null : str(parentIdLong));
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ProjectVO updateProject(UpdateProjectDTO param) {
        // 1. 项目存在性校验(id 来自 body)
        Long projectIdLong = parseLongSafe(param.getId());
        if (projectIdLong == null) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.id.missing"));
        }
        Project entity = getById(param.getId());

        // 2. 名称(非空才更新,且要唯一)
        if (param.getProjectName() != null && !param.getProjectName().isBlank()) {
            String name = param.getProjectName().trim();
            long dupCount = projectRepository.list(
                    Wrappers.<Project>lambdaQuery()
                            .eq(Project::getProjectName, name)
                            .ne(Project::getId, projectIdLong)
            ).size();
            if (dupCount > 0) {
                throw new BusinessException(I18nUtils.getMessage("error.workstation.project.name.duplicate", name));
            }
            entity.setProjectName(name);
        }

        // 3. parentId 变更(非 null 即修改归属;null 表示"不动";校验 Level 1)
        if (param.getParentId() != null && !param.getParentId().isBlank()) {
            Long newParentIdLong = validateAndFetchLevel1Parent(param.getParentId());
            entity.setParentId(newParentIdLong);
        }

        // 4. filterSnapshot 重建(若 appId 任一变化 → 整体 param 序列化为新快照)
        boolean filterChange = param.getAppId() != null;
        if (filterChange) {
            entity.setFilterSnapshot(JSON.toJSONString(param));
        }

        // 5. 持久化项目主体(若有名称 / 归属 / 快照变更)
        boolean nameChanged = param.getProjectName() != null && !param.getProjectName().isBlank();
        boolean parentChanged = param.getParentId() != null && !param.getParentId().isBlank();
        if (nameChanged || parentChanged || filterChange) {
            projectRepository.updateById(entity);
        }

        // 6. 增量绑定 slot(null = 不动,[] = 清空,[..] = 仅新增未绑定的设备,已绑定的跳过)
        //    语义:不再"全量替换"。前端每发一次 deviceIds,只追加还没绑的设备;
        //    已在该项目下的设备(按 project_id+device_id 命中)一律跳过,不删 slot、不动 slot_number;
        //    这样多次保存不会"丢"用户已选设备,前端也无需重新下发整张设备清单。
        List<ProjectSlot> existingSlots = projectSlotRepository.list(
                Wrappers.<ProjectSlot>lambdaQuery().eq(ProjectSlot::getProjectId, projectIdLong)
        );
        int slotCount = existingSlots.size();
        if (param.getDeviceIds() != null) {
            List<String> targetDeviceIds = param.getDeviceIds().stream()
                    .filter(id -> id != null && !id.isBlank())
                    .toList();
            Set<String> targetDeviceIdSet = new LinkedHashSet<>(targetDeviceIds);

            // 显式空集合 → "清空所有绑定":与 null(不动)区分开
            if (targetDeviceIds.isEmpty()) {
                List<Serializable> removedIds = existingSlots.stream()
                        .map(ProjectSlot::getId)
                        .filter(Objects::nonNull)
                        .map(id -> (Serializable) id)
                        .toList();
                if (!removedIds.isEmpty()) {
                    projectSlotRepository.delBatchByIds(removedIds);
                }
                slotCount = 0;
                Set<Long> clearedNodeIds = existingSlots.stream()
                        .map(ProjectSlot::getNodeId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
                if (!clearedNodeIds.isEmpty()) {
                    renumberSlotsForNodes(projectIdLong, clearedNodeIds);
                }
                log.info("项目 [{}] 清空绑定,删除 {} 个 slot", projectIdLong, removedIds.size());
                // 跳出本段剩余逻辑,直接走 7 步装配返回
            } else {
                // 已绑定的 deviceId 集合 — 命中即跳过
                Set<Long> alreadyBoundDeviceIds = existingSlots.stream()
                        .map(ProjectSlot::getDeviceId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());

                // 6.1 真正要新增的:目标集合里有但当前未绑定
                List<String> toAddIds = targetDeviceIds.stream()
                        .map(this::parseLongSafe)
                        .filter(Objects::nonNull)
                        .filter(id -> !alreadyBoundDeviceIds.contains(id))
                        .map(String::valueOf)
                        // 保入参顺序(去掉重复绑定的 id)
                        .collect(Collectors.collectingAndThen(
                                Collectors.toCollection(LinkedHashSet::new),
                                ArrayList::new));

                // 6.2 受影响节点(仅本次新增涉及的节点)— 用于增量 slotNumber 顺延,无需重排已有 slot
                if (!toAddIds.isEmpty()) {
                    Map<Long, Integer> maxSlotByNode = existingSlots.stream()
                            .filter(s -> s.getNodeId() != null)
                            .collect(Collectors.groupingBy(ProjectSlot::getNodeId,
                                    Collectors.collectingAndThen(
                                            Collectors.maxBy(Comparator.comparingInt(ProjectSlot::getSlotNumber)),
                                            opt -> opt.map(ProjectSlot::getSlotNumber).orElse(0)
                                    )));

                    List<MobileDevice> newDevices = resolveDevicesByIds(toAddIds);
                    Map<Long, List<MobileDevice>> newByNode = newDevices.stream()
                            .collect(Collectors.groupingBy(MobileDevice::getNodeId,
                                    LinkedHashMap::new, Collectors.toList()));

                    List<ProjectSlot> addedSlots = new ArrayList<>();
                    newByNode.forEach((nodeId, devs) -> {
                        int nextSlot = maxSlotByNode.getOrDefault(nodeId, 0) + 1;
                        for (MobileDevice dev : devs) {
                            ProjectSlot slot = new ProjectSlot();
                            slot.setProjectId(projectIdLong);
                            slot.setNodeId(nodeId);
                            slot.setSlotNumber(nextSlot++);
                            slot.setDeviceId(dev.getId());
                            addedSlots.add(slot);
                        }
                    });

                    if (!addedSlots.isEmpty()) {
                        projectSlotRepository.saveBatch(addedSlots);
                    }
                    int skipped = targetDeviceIdSet.size() - toAddIds.size();
                    log.info("项目 [{}] 增量绑定:新增 {} 个 slot,跳过 {} 个重复设备",
                            projectIdLong, addedSlots.size(), skipped);
                    slotCount = existingSlots.size() + addedSlots.size();
                } else {
                    log.info("项目 [{}] 增量绑定:无新设备可绑定,跳过 {} 个重复设备",
                            projectIdLong, targetDeviceIdSet.size());
                }
            }
        }

        // 7. 装配返回(含 level / parentId 让前端构建树)
        ProjectVO vo = toVO(entity, slotCount);
        vo.setParentId(entity.getParentId() == null ? null : str(entity.getParentId()));
        vo.setLevel(entity.getParentId() == null ? 1 : 2);
        return vo;
    }

    /**
     * 校验 parentId 必须指向一个 Level 1 顶级项目。
     * <p>规则:parent.parent_id 必须为 NULL(否则形成 3 层,违反"最多 2 层"约束)。
     *
     * @param parentIdStr 父项目 ID 字符串(已校验非空)
     * @return parent.id(Long)
     * @throws BusinessException parent 不存在 / parentId 格式错 / parent 非 Level 1
     */
    private Long validateAndFetchLevel1Parent(String parentIdStr) {
        Long parentIdLong = parseLongSafe(parentIdStr);
        if (parentIdLong == null) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.parent.id.invalid", parentIdStr));
        }
        Project parent = projectRepository.getById(parentIdLong);
        if (parent == null) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.not.exists", parentIdStr));
        }
        if (parent.getParentId() != null) {
            // parent 已是 Level 2 子项目,再挂子项目会形成 Level 3 — 拒绝
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.level.limit", parentIdStr));
        }
        return parentIdLong;
    }

    /**
     * 对指定项目下"指定节点集合"的 slot 做 slotNumber 重排(从 1 开始连续编号)。
     * <p>仅在删除 / 新增 slot 后调用,用于消除删除留下的编号空洞,保证后续 slot 号连续可预测。
     * <p>范围限定传入的节点,不动其他节点(其他节点可能存在"我看不到但有 slot"的情况,
     * 由本项目外部绑定产生,不应被波及)。
     * <p>实现:按当前 (nodeId, slot 原始 id) 顺序排序 → 1..N 重写,逐条 update(数据量小,无性能问题)。
     *
     * @param projectId    项目 ID
     * @param nodeIds      受影响节点 ID 集合
     */
    private void renumberSlotsForNodes(Long projectId, Set<Long> nodeIds) {
        if (nodeIds == null || nodeIds.isEmpty()) return;
        List<ProjectSlot> slots = projectSlotRepository.list(
                Wrappers.<ProjectSlot>lambdaQuery()
                        .eq(ProjectSlot::getProjectId, projectId)
                        .in(ProjectSlot::getNodeId, nodeIds)
                        .orderByAsc(ProjectSlot::getNodeId, ProjectSlot::getId)
        );
        Map<Long, Integer> nextByNode = new HashMap<>();
        List<ProjectSlot> toUpdate = new ArrayList<>();
        for (ProjectSlot s : slots) {
            int next = nextByNode.getOrDefault(s.getNodeId(), 0) + 1;
            nextByNode.put(s.getNodeId(), next);
            if (!Integer.valueOf(next).equals(s.getSlotNumber())) {
                s.setSlotNumber(next);
                toUpdate.add(s);
            }
        }
        if (!toUpdate.isEmpty()) {
            projectSlotRepository.updateBatch(toUpdate);
        }
    }

    // ============================================================
    // 删
    // ============================================================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unbindDevices(String projectId, List<String> deviceIds) {
        // 1. 项目存在性校验(id 来自路径参数)
        Long projectIdLong = parseLongSafe(projectId);
        if (projectIdLong == null) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.id.missing"));
        }
        // 校验项目存在(项目不存在时直接抛,不会留下脏 slot)
        getById(projectId);

        // 2. no-op:deviceIds == null → 直接返回
        if (deviceIds == null) {
            log.info("项目 [{}] 按设备集合解绑:deviceIds=null,no-op", projectIdLong);
            return;
        }

        // 3. 取出该项目下当前全部 slot(只取有效、未被逻辑删除的)
        List<ProjectSlot> existingSlots = projectSlotRepository.list(
                Wrappers.<ProjectSlot>lambdaQuery().eq(ProjectSlot::getProjectId, projectIdLong)
        );

        // 4. 计算"目标解绑集合":入参 deviceIds → Long,去 null / 去重
        Set<Long> targetDeviceIds = deviceIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .map(this::parseLongSafe)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        // 5. 命中 = 当前该项目下已绑定 && 命中入参设备集合的 slot
        List<ProjectSlot> toRemove = existingSlots.stream()
                .filter(s -> s.getDeviceId() != null && targetDeviceIds.contains(s.getDeviceId()))
                .toList();

        // 6. 删除(单条 SQL,按 slot.id 批量)
        if (!toRemove.isEmpty()) {
            List<Serializable> removedIds = toRemove.stream()
                    .map(ProjectSlot::getId)
                    .filter(Objects::nonNull)
                    .map(id -> (Serializable) id)
                    .toList();
            if (!removedIds.isEmpty()) {
                projectSlotRepository.delBatchByIds(removedIds);
            }
            // 受影响节点(本次删除涉及的节点)— 用于 slotNumber 重排
            Set<Long> affectedNodeIds = toRemove.stream()
                    .map(ProjectSlot::getNodeId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            if (!affectedNodeIds.isEmpty()) {
                renumberSlotsForNodes(projectIdLong, affectedNodeIds);
            }
            log.info("项目 [{}] 按设备集合解绑:删除 {} 个 slot(命中 device 数 {},目标 device 数 {})",
                    projectIdLong, removedIds.size(), toRemove.size(), targetDeviceIds.size());
        } else {
            log.info("项目 [{}] 按设备集合解绑:无命中设备(目标 device 数 {}),no-op",
                    projectIdLong, targetDeviceIds.size());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteProject(String projectId) {
        // 1. 项目主体逻辑删除(delById → @TableLogic UPDATE SET deleted=1)
        Project project = getById(projectId);

        // 2. 兜底校验:有子项目则拒(避免删父留下悬空子项目)
        long childCount = projectRepository.list(
                Wrappers.<Project>lambdaQuery()
                        .eq(Project::getParentId, parseLongSafe(projectId))
        ).size();
        if (childCount > 0) {
            throw new BusinessException(I18nUtils.getMessage(
                    "error.workstation.project.has.children", projectId, childCount));
        }

        projectRepository.delById(projectId);

        // 3. 关联 slot 批量逻辑删除(单条 SQL)
        List<Serializable> slotIds = projectSlotRepository.list(
                Wrappers.<ProjectSlot>lambdaQuery()
                        .eq(ProjectSlot::getProjectId, projectId)
        ).stream()
                .map(ProjectSlot::getId)
                .map(id -> (Serializable) id)
                .toList();
        if (!slotIds.isEmpty()) {
            projectSlotRepository.delBatchByIds(slotIds);
        }
    }

    // ============================================================
    // 内部工具
    // ============================================================

    private void validateCreateParam(CreateProjectDTO param) {
        if (param == null) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.param.missing"));
        }
        if (param.getProjectName() == null || param.getProjectName().isBlank()) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.name.empty"));
        }
        // deviceIds 选填:null/空 = 创建空项目(后续编辑再加设备);非空时按指定设备直绑
    }

    /**
     * 解析匹配设备:
     * <ol>
     *     <li>校验 chipIds 对应的节点确实存在</li>
     *     <li>取节点下设备,按创建时间升序</li>
     *     <li>应用 deviceStatus 过滤</li>
     *     <li>截取前 slotRange 台</li>
     * </ol>
     */
    private List<MobileDevice> resolveDevices(List<String> chipIdStrs, Integer slotRange, String deviceStatus) {
        List<Long> chipIds = chipIdStrs.stream()
                .map(this::parseLongSafe)
                .filter(Objects::nonNull)
                .toList();
        if (chipIds.isEmpty()) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.chips.invalid"));
        }

        List<ArmNodes> nodes = armNodesService.listByIds(chipIds);
        if (nodes.size() != chipIds.size()) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.project.chips.invalid"));
        }

        LambdaQueryWrapper<MobileDevice> q = Wrappers.<MobileDevice>lambdaQuery()
                .in(MobileDevice::getNodeId, chipIds)
                .orderByAsc(MobileDevice::getCreateTime)
                .orderByAsc(MobileDevice::getId);
        List<MobileDevice> all = mobileDeviceService.list(q);
        if (all.isEmpty()) return Collections.emptyList();

        // 设备状态(AVAILABLE/UNAVAILABLE/ANOMALY)过滤已卸下:
        // DeviceEffectiveStatus / DeviceStatusEvaluator 已从矩阵路径删除,
        // 项目编组不再按"复杂状态判定"过滤设备,直接使用节点下全量设备。
        Stream<MobileDevice> stream = all.stream();

        return slotRange != null && slotRange > 0
                ? stream.limit(slotRange).toList()
                : stream.toList();
    }

    /**
     * 按 deviceIds 设备级直绑查询 MobileDevice。
     * <p>按入参顺序排序(保留前端选设备顺序);过滤软删(deleted=0);
     * nodeId 为空的设备无法绑定到 chip,直接跳过。
     *
     * @param deviceIds 设备 ID 字符串列表(null / 空列表 → 返回空列表)
     * @return 去重 + 软删过滤 + 有 nodeId 的设备,按入参顺序
     */
    private List<MobileDevice> resolveDevicesByIds(List<String> deviceIds) {
        if (deviceIds == null || deviceIds.isEmpty()) return Collections.emptyList();
        java.util.Map<Long, Integer> orderById = new HashMap<>();
        List<Long> idList = new ArrayList<>();
        for (int i = 0; i < deviceIds.size(); i++) {
            Long id = parseLongSafe(deviceIds.get(i));
            if (id != null && !orderById.containsKey(id)) {
                orderById.put(id, i);
                idList.add(id);
            }
        }
        if (idList.isEmpty()) return Collections.emptyList();
        return mobileDeviceService.list(
                Wrappers.<MobileDevice>lambdaQuery()
                        .in(MobileDevice::getId, idList)
                        .eq(MobileDevice::getDeleted, 0)
        ).stream()
                .filter(d -> d.getNodeId() != null)
                .sorted(Comparator.comparingInt(d -> orderById.getOrDefault(d.getId(), Integer.MAX_VALUE)))
                .toList();
    }

    /**
     * 按 node_id 分组,按 create_time 排序生成 slot_index,
     * 一次性返回待批量插入的 slot 列表。
     */
    private List<ProjectSlot> buildSlots(Long projectId, List<MobileDevice> devices) {
        if (devices.isEmpty()) return Collections.emptyList();

        Map<Long, List<MobileDevice>> byNode = devices.stream()
                .sorted(Comparator.comparing(MobileDevice::getCreateTime,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .collect(Collectors.groupingBy(
                        MobileDevice::getNodeId,
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        return byNode.entrySet().stream()
                .flatMap(e -> IntStream.range(0, e.getValue().size())
                        .mapToObj(i -> toSlotEntity(projectId, e.getKey(), i + 1,
                                e.getValue().get(i).getId()))
                )
                .toList();
    }

    private ProjectSlot toSlotEntity(Long projectId, Long nodeId, int slotNumber, Long deviceId) {
        ProjectSlot s = new ProjectSlot();
        s.setProjectId(projectId);
        s.setNodeId(nodeId);
        s.setSlotNumber(slotNumber);
        s.setDeviceId(deviceId);
        return s;
    }

    private ProjectVO toVO(Project p, int slotCount) {
        ProjectVO vo = new ProjectVO();
        vo.setId(str(p.getId()));
        vo.setName(p.getProjectName());
        vo.setSlotCount(slotCount);
        vo.setCreateTime(p.getCreateTime());
        vo.setUpdateTime(p.getUpdateTime());
        vo.setDriftedFromSnapshot(false);
        return vo;
    }

    private ProjectSlotVO toSlotVO(ProjectSlot s) {
        ProjectSlotVO vo = new ProjectSlotVO();
        vo.setId(str(s.getId()));
        vo.setProjectId(str(s.getProjectId()));
        vo.setNodeId(str(s.getNodeId()));
        vo.setSlotNumber(s.getSlotNumber());
        vo.setDeviceId(str(s.getDeviceId()));
        return vo;
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private Long parseLongSafe(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException ignore) {
            return null;
        }
    }
}