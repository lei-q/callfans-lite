package cn.callfans.admin.social.controller.admin.workstation;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.dto.workstation.AppOptionVO;
import cn.callfans.social.api.config.api.dto.workstation.ChipTreeVO;
import cn.callfans.social.api.config.api.dto.workstation.ChipVO;
import cn.callfans.social.api.config.api.dto.workstation.DeviceDetailVO;
import cn.callfans.social.api.config.api.dto.workstation.MatrixOverviewPageVO;
import cn.callfans.social.api.config.api.dto.workstation.MatrixStatsVO;
import cn.callfans.social.api.config.api.dto.workstation.NetworkOptionVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectDeviceFillVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectDeviceSelectorVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectDetailVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectVO;
import cn.callfans.social.api.config.api.dto.workstation.ViewPresetVO;
import cn.callfans.social.api.config.api.req.CreateProjectDTO;
import cn.callfans.social.api.config.api.req.OverviewQueryDTO;
import cn.callfans.social.api.config.api.req.ProjectDeviceFillQuery;
import cn.callfans.social.api.config.api.req.ProjectDeviceSelectorQuery;
import cn.callfans.social.api.config.api.req.UnbindDevicesDTO;
import cn.callfans.social.api.config.api.req.UpdateProjectDTO;
import cn.callfans.social.api.config.api.service.workstation.IMatrixQueryService;
import cn.callfans.social.api.config.api.service.workstation.IWorkstationFilterService;
import cn.callfans.social.api.config.api.service.workstation.IWorkstationProjectService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

import static cn.callfans.commons.core.domain.AjaxResult.error;
import static cn.callfans.commons.core.domain.AjaxResult.success;

/**
 * 矩阵总览前端控制器(迁移到 social 模块)。
 * <p>
 * 路径前缀 {@code /social/workstation/matrix}。
 * 异常走 GlobalExceptionHandler 统一处理,Service 层通过 {@link I18nUtils} 抛出已翻译的
 * {@link cn.callfans.commons.exception.BusinessException}。
 *
 * @author lja
 * @since 2026-08-27
 */
@Slf4j
@RestController
@RequestMapping("/social/workstation/matrix")
public class MatrixController {

    @Resource
    private IMatrixQueryService matrixQueryService;

    @Resource
    private IWorkstationProjectService projectService;

    @Resource
    private IWorkstationFilterService filterService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.LiteClusterDeviceService clusterDevices;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.LiteClusterPeerService clusterPeers;

    /**
     * 矩阵总览分页查询。
     *
     * @param query 矩阵总览查询入参,字段全部平铺(displayMode / keyword / chipId /
     *              chipNodeIds / mirrorRegion / availability / taskStatus / appId / accountRisk /
     *              armChips / loginStatus / accountTags / networkRegions /
     *              userName / suiteIds / deviceIds / suiteId / suiteName /
     *              deviceStatuses / deviceIdx,以及 current/size 分页参数)。可空,空时按默认行为处理。
     * @return {@link AjaxResult} 包含 {@link MatrixOverviewPageVO}<{@link ChipVO}>。
     *         响应体额外携带 {@code filteredMaxConcurrency} / {@code filteredRunning} 两个
     *         "当前筛选下"的聚合字段(动态计算,跟随查询条件变化),无需再调 /stats。
     *         <p>设备卡附加字段:每个 {@code slot.device} 上挂
     *         {@code hasPermission / runtime / availability / taskSummary},详见
     *         {@link cn.callfans.social.api.config.api.dto.workstation.DeviceVO}。
     */
    @PostMapping("/page")
    public AjaxResult<MatrixOverviewPageVO<ChipVO>> findPage(@RequestBody OverviewQueryDTO query) {
        try {
            if (query == null) {
                query = new OverviewQueryDTO();
            }
            // 当前登录用户 ID 透传给 service,用于派生 hasPermission。
            // 未登录 / 异常时 SecurityUtils.getUserId() 可能为 null,服务侧会把所有设备视为有权限。
            String currentUserId = SecurityUtils.getUserId() == null
                    ? null
                    : String.valueOf(SecurityUtils.getUserId());
            MatrixOverviewPageVO<ChipVO> page = matrixQueryService.getOverview(query, currentUserId);
            return success(page);
        } catch (Exception e) {
            log.error("加载矩阵总览失败", e);
            return error(I18nUtils.getMessage("error.workstation.overview.load.failed"));
        }
    }

    /**
     * 芯片类型 → 节点 二级菜单(矩阵总览筛选条件下拉 / 级联选择数据源)。
     * <p>前端在矩阵总览页面打开时一次性调用,缓存为下拉数据;用户多选节点后把
     * 选中的 id 数组回填到 {@link OverviewQueryDTO#setChipNodeIds}。
     * <p>不传 {@code chip} → 返回 5 个芯片类型({@code nodes} 可能为空数组);
     * 传 {@code chip} → 只返回该 chip 的一项(用于"选中芯片后再异步加载节点"的场景,
     * 但本接口一次性返回全量,前端可缓存复用,不需要二次请求)。
     *
     * @param chip 可选,按 {@link ArmChipEnum} 过滤单个芯片类型;不传 = 全量
     * @return {@link AjaxResult} 包含 {@link List}<{@link ChipTreeVO}>
     */
    @GetMapping("/chip-tree")
    public AjaxResult<List<ChipTreeVO>> chipTree(
            @RequestParam(value = "chip", required = false) ArmChipEnum chip) {
        try {
            List<ChipTreeVO> list = matrixQueryService.listChipTree(chip);
            return success(list);
        } catch (Exception e) {
            log.error("加载芯片二级菜单失败", e);
            return error(I18nUtils.getMessage("error.workstation.chip.tree.load.failed"));
        }
    }

    /**
     * 保留视图(筛选预设):将当前筛选条件追加到当前登录用户的视图列表(保存到 Redis)。
     * <p>按用户分 key — Redis key 为 {@code matrix:view:preset:{userId}}。
     * 每次保存时 SET 一次该用户自己的 list,新视图追加到列表尾部,
     * 不覆盖该用户已有的视图(其它用户互不影响)。
     * <p>请求体支持两种格式(自动识别):
     * <ul>
     *   <li>新格式 — {@code {name: "xxx", query: {...OverviewQueryDTO 字段...}}}</li>
     *   <li>旧格式(兼容)— 直接传 {@link OverviewQueryDTO} 平铺,name 默认 {@code "default"}</li>
     * </ul>
     * <p>前端传入的 {@code name} 原样落库;只有没传 name 时,后端才用 query 里的 ID 筛选项
     * 翻译成"节点:xxx | App:xxx"这种中文名兜底。
     * <p>返回 {@code data} 为 {@link Map},key 为 {@code id} / {@code name} —
     * 前端应保留 {@code id} 用于删除接口的精确匹配,直接展示 {@code name} 做"已保存为:xxx"提示。
     *
     * @param body 原始请求体 JSON 字符串
     * @return {@link AjaxResult}<{@link Map}<{@link String}, {@link String}>>
     *         data 为新视图的 id + name;业务筛选项全空导致未实际写入 Redis 时 data 为 null
     */
    @PostMapping("/view-preset/save")
    public AjaxResult<Map<String, String>> saveViewPreset(@RequestBody(required = false) String body) {
        try {
            Long userId = SecurityUtils.getUserId();
            ViewPresetVO view = parseSaveBody(body);
            // 业务筛选项全空(含视图名称为空)→ 没有可保留的视图,直接成功返回,
            // 不写 Redis,避免产生"空预设"垃圾数据。
            if (isEmptyForSave(view)) {
                return AjaxResult.success();
            }
            Map<String, String> saved = filterService.saveViewPreset(userId, view);
            return success(saved);
        } catch (Exception e) {
            log.error("保留视图失败", e);
            return error(I18nUtils.getMessage("error.workstation.view.preset.save.failed"));
        }
    }

    /**
     * 判断保留视图入参是否"业务上空":视图名为空 + OverviewQueryDTO 中所有业务筛选项
     * 均为 null / 空集合即视为空参。
     * <p>{@link OverviewQueryDTO} 中由 {@code Page<ChipVO>} 继承的分页字段
     * ({@code current / size / orders} 等)和 {@code displayMode} 默认值不算业务筛选项,忽略。
     */
    private static boolean isEmptyForSave(ViewPresetVO view) {
        if (view == null) return true;
        if (view.getName() != null && !view.getName().isBlank()) return false;
        OverviewQueryDTO q = view.getQuery();
        if (q == null) return true;
        if (q.getKeyword() != null && !q.getKeyword().isBlank()) return false;
        if (q.getUserName() != null && !q.getUserName().isBlank()) return false;
        if (q.getChipId() != null && !q.getChipId().isBlank()) return false;
        if (q.getChipNodeIds() != null && !q.getChipNodeIds().isEmpty()) return false;
        if (q.getAppId() != null && !q.getAppId().isBlank()) return false;
        if (q.getMirrorRegion() != null) return false;
        if (q.getArmChips() != null && !q.getArmChips().isEmpty()) return false;
        if (q.getAvailability() != null) return false;
        if (q.getTaskStatus() != null) return false;
        if (q.getAccountRisk() != null) return false;
        if (q.getLoginStatus() != null && !q.getLoginStatus().isEmpty()) return false;
        if (q.getAccountTags() != null && !q.getAccountTags().isEmpty()) return false;
        if (q.getNetworkRegions() != null && !q.getNetworkRegions().isEmpty()) return false;
        if (q.getSuiteIds() != null && !q.getSuiteIds().isEmpty()) return false;
        if (q.getDeviceIds() != null && !q.getDeviceIds().isEmpty()) return false;
        if (q.getSuiteId() != null && !q.getSuiteId().isBlank()) return false;
        if (q.getSuiteName() != null && !q.getSuiteName().isBlank()) return false;
        if (q.getDeviceStatuses() != null && !q.getDeviceStatuses().isEmpty()) return false;
        if (q.getDeviceIdx() != null && !q.getDeviceIdx().isBlank()) return false;
        return true;
    }

    /**
     * 解析保存视图请求体:
     * <ul>
     *   <li>body 为空 → 返回 ViewPresetVO(query=空 OverviewQueryDTO)</li>
     *   <li>JSON 含 {@code "query"} 字段 → 按新格式 ViewPresetVO 反序列化</li>
     *   <li>JSON 含 {@code "name"} 但不含 {@code "query"} → 用 name + OverviewQueryDTO</li>
     *   <li>其他 → 按旧格式 OverviewQueryDTO 反序列化,内部包成 ViewPresetVO</li>
     * </ul>
     */
    private ViewPresetVO parseSaveBody(String body) {
        if (body == null || body.isBlank()) {
            return new ViewPresetVO();
        }
        com.alibaba.fastjson2.JSONObject obj;
        try {
            obj = com.alibaba.fastjson2.JSON.parseObject(body);
        } catch (Exception e) {
            return new ViewPresetVO();
        }
        if (obj == null) {
            return new ViewPresetVO();
        }
        if (obj.containsKey("query")) {
            // 新格式:{name, query}
            ViewPresetVO v = obj.to(ViewPresetVO.class);
            return v == null ? new ViewPresetVO() : v;
        }
        // 旧格式:body 就是 OverviewQueryDTO 平铺(可能含 name)
        OverviewQueryDTO q = obj.to(OverviewQueryDTO.class);
        if (q == null) q = new OverviewQueryDTO();
        ViewPresetVO v = new ViewPresetVO();
        v.setQuery(q);
        String name = obj.getString("name");
        if (name != null && !name.isBlank()) {
            v.setName(name);
        }
        return v;
    }

    /**
     * 查询当前登录用户已保存的所有筛选视图(筛选预设)。
     *
     * @return {@link AjaxResult} 包含 {@link List}<{@link ViewPresetVO}>;
     *         未保存过时返回空列表
     */
    @GetMapping("/view-preset")
    public AjaxResult<List<ViewPresetVO>> listViewPresets() {
        try {
            Long userId = SecurityUtils.getUserId();
            List<ViewPresetVO> list = filterService.listViewPresets(userId);
            return success(list);
        } catch (Exception e) {
            log.error("查询保留视图失败", e);
            return error(I18nUtils.getMessage("error.workstation.view.preset.load.failed"));
        }
    }

    /**
     * 按视图唯一 id 删除当前登录用户的一条筛选视图(精确删一条)。
     *
     * @param id 视图唯一 id(UUID 字符串,路径参数)
     * @return {@link AjaxResult} 包含实际删除的记录条数(0 或 1)
     */
    @DeleteMapping("/view-preset/{id}")
    public AjaxResult<Integer> deleteViewPreset(@PathVariable("id") String id) {
        try {
            Long userId = SecurityUtils.getUserId();
            int removed = filterService.deleteViewPreset(userId, id);
            return success(removed);
        } catch (Exception e) {
            log.error("删除保留视图失败", e);
            return error(I18nUtils.getMessage("error.workstation.view.preset.load.failed"));
        }
    }

    /**
     * 矩阵数据三块数据卡
     *
     * @return {@link AjaxResult} 包含 {@link MatrixStatsVO}
     * (devices / accounts / networks 三个独立 StatsBlock)。
     */
    @GetMapping("/stats")
    public AjaxResult<MatrixStatsVO> stats() {
        MatrixStatsVO stats = matrixQueryService.getStats();
        return success(stats);
    }

    /**
     * 左栏项目列表(树形结构,按更新时间倒序)。
     * <p>支持 2 层(Level 1 顶级 + Level 2 子项目):返回顶层项目列表,
     * 每个 ProjectVO.children 携带其下子项目(最多 1 层)。
     * 前端可直接渲染 2 层树形结构;展平用 flatMap + 项目过滤 children 不为空判断。
     *
     * @param keyword 可选,项目名称模糊关键字(对 {@code project_name} LIKE 匹配);
     *                不传 / 空字符串 = 返回全量
     * @return {@link AjaxResult} 包含 {@link ProjectVO} 树列表
     * (id / name / slotCount / createTime / updateTime / driftedFromSnapshot /
     * parentId / level / childCount / children);
     * Level 1 项目 children 字段填充,Level 2 项目 children=null。
     */
    @GetMapping("/projects")
    public AjaxResult<List<ProjectVO>> projects(@RequestParam(value = "keyword", required = false) String keyword) {
        List<ProjectVO> list = projectService.listProjects(keyword);
        return success(list);
    }

    /**
     * 新建项目(项目编组)。
     *
     * @param param 创建入参:
     *              <ul>
     *                <li>projectName — 项目名称,必填,trim 后唯一</li>
     *                <li>chipIds — 关联芯片(节点)ID 列表,必填</li>
     *                <li>slotRange — 关联范围(目标设备数量上限),选填</li>
     *                <li>deviceStatus — AVAILABLE/UNAVAILABLE/ANOMALY,选填</li>
     *                <li>appIds — 社媒平台 ID 列表,选填</li>
     *                <li>currentUserId — 当前操作人</li>
     *              </ul>
     * @return {@link AjaxResult} 包含新建的 {@link ProjectVO}
     * (slotCount 为实际匹配的设备数,非请求中的 slotRange)。
     */
    @PostMapping("/projects")
    public AjaxResult<ProjectVO> createProject(@RequestBody CreateProjectDTO param) {
        try {
            ProjectVO vo = projectService.createProject(param);
            return success(vo);
        } catch (cn.callfans.commons.exception.BusinessException be) {
            return error(be.getMessage());
        } catch (Exception e) {
            log.error("新建项目失败", e);
            return error(I18nUtils.getMessage("error.workstation.project.create.failed"));
        }
    }

    /**
     * 删除项目(软删,级联软删所有 project_slot)。
     *
     * @param id 项目主键(路径参数,字符串)
     * @return {@link AjaxResult} 操作结果
     */
    @DeleteMapping("/projects/{id}")
    public AjaxResult deleteProject(@PathVariable("id") String id) {
        try {
            projectService.deleteProject(id);
            return success();
        } catch (cn.callfans.commons.exception.BusinessException be) {
            return error(be.getMessage());
        } catch (Exception e) {
            log.error("删除项目失败", e);
            return error(I18nUtils.getMessage("error.workstation.project.delete.failed"));
        }
    }

    /**
     * 更新项目(部分更新)。
     * <p>{@link UpdateProjectDTO} 所有字段 nullable:仅非空字段才更新。
     * 支持只改名称不改芯片、只改其中一项、清空所有绑定等任意组合。
     *
     * @param param 部分更新参数:
     *              <ul>
     *                <li><b>id — 必填,被改动的项目主键</b></li>
     *                <li>projectName — 非空 = trim 后覆盖;null = 不改</li>
     *                <li>chipIds — null = 不改绑定;[] = 清空;[..] = 重绑到这些节点</li>
     *                <li>slotRange / appId / deviceStatus — 非空覆盖;null 不改</li>
     *              </ul>
     * @return {@link AjaxResult} 包含更新后的 {@link ProjectVO}(含实际 slotCount)。
     *         项目不存在 / 重名抛 BusinessException,国际化文案由 GlobalExceptionHandler 翻译。
     */
    @PutMapping("/projects")
    public AjaxResult<ProjectVO> updateProject(@RequestBody(required = false) UpdateProjectDTO param) {
        try {
            UpdateProjectDTO p = (param == null) ? new UpdateProjectDTO() : param;
            if (p.getId() == null || p.getId().isBlank()) {
                return error(I18nUtils.getMessage("error.workstation.project.id.missing"));
            }
            ProjectVO vo = projectService.updateProject(p);
            return success(vo);
        } catch (cn.callfans.commons.exception.BusinessException be) {
            return error(be.getMessage());
        } catch (Exception e) {
            log.error("更新项目失败,id={}", param == null ? null : param.getId(), e);
            return error(I18nUtils.getMessage("error.workstation.project.update.failed"));
        }
    }

    /**
     * 单个项目详情(项目主体 + 已绑定槽位列表)。
     *
     * @param id 项目主键(路径参数)
     * @return {@link AjaxResult} 包含 {@link ProjectDetailVO}
     * (project: ProjectVO + slots: List<ProjectSlot>)。
     * 项目不存在时,code=业务错误码,msg 为国际化消息。
     */
    @GetMapping("/projects/{id}")
    public AjaxResult<ProjectDetailVO> projectDetail(@PathVariable("id") String id) {
        return success(projectService.getProjectDetail(id));
    }

    /**
     * 项目下的设备 ID 集合 —— 点击左侧项目后,右栏加载该项目绑定的设备列表(扁平,
     * 不带 chip / 节点信息,不返回矩阵视图)。
     * <p>链路:{@code MatrixQueryServiceImpl#listProjectDeviceIds} 走
     * {@code social_workstation_project_slot},按项目 ID 命中所有未软删的 deviceId,
     * 保持 DB 返回顺序,不去重。
     *
     * @param projectId 项目 ID(必填,路径参数)
     * @return {@link AjaxResult} 包含 {@link List}<{@link Long}> 设备 ID 集合;
     *         项目不存在 / 无绑定 / 非法 ID 时返回空列表
     */
    @GetMapping("/projects/{projectId}/devices")
    public AjaxResult<List<String>> listProjectDevices(@PathVariable("projectId") String projectId) {
        return success(matrixQueryService.listProjectDeviceIds(projectId));
    }

    /**
     * 项目矩阵总览 · 按设备集合解绑。
     * <p>所有入参集中在 {@link UnbindDevicesDTO} 中(body 形式),不再走路径参数:
     * <ul>
     *   <li>{@code projectId} — 必填</li>
     *   <li>{@code deviceIds=null} / 不传 → no-op</li>
     *   <li>{@code deviceIds=[]} → 解绑该项目下所有设备(显式清空)</li>
     *   <li>{@code deviceIds=[ids]} → 仅解绑"该项目下当前已绑定"的设备子集,
     *       未在该项目下绑定的设备静默跳过,不报错</li>
     * </ul>
     * 解绑后会对受影响节点跑 slotNumber 重排,避免编号空洞。
     *
     * @param req 解绑请求体;null / projectId 缺失都会走参数缺失错误
     * @return {@link AjaxResult} 仅返回成功状态,无 data;
     *         项目不存在抛 BusinessException
     */
    @PostMapping("/projects/devices/unbind")
    public AjaxResult unbindProjectDevices(
            @RequestBody(required = false) UnbindDevicesDTO req) {
        try {
            if (req == null || req.getProjectId() == null || req.getProjectId().isBlank()) {
                return error(I18nUtils.getMessage("error.workstation.project.id.missing"));
            }
            projectService.unbindDevices(req.getProjectId(), req.getDeviceIds());
            return success();
        } catch (cn.callfans.commons.exception.BusinessException be) {
            return error(be.getMessage());
        } catch (Exception e) {
            log.error("按设备集合解绑失败,projectId={}", req == null ? null : req.getProjectId(), e);
            return error(I18nUtils.getMessage("error.workstation.project.update.failed"));
        }
    }

    /**
     * 项目矩阵总览 · 设备选择面板预览 —— "取消选择/下一步操作"弹窗的数据源。
     * <p>根据入参的设备 ID 集合,返回顶部统计(已选 / 可用 / 不可用 / 上一次任务失败 /
     * 该范围最大并发)+ chip × slot 网格。无副作用(不持久化),纯查询接口。
     * 智能补选逻辑独立接口处理。
     *
     * @param query 设备选择查询参数:
     *              <ul>
     *                <li>deviceIds — 设备 ID 集合(List<String>);可空,空时返回空面板</li>
     *              </ul>
     * @return {@link AjaxResult} 包含 {@link ProjectDeviceSelectorVO}
     *         (selectedCount / availableCount / unavailableCount /
     *         failedLastTaskCount / maxConcurrency / chips)
     */
    @PostMapping("/device-selector")
    public AjaxResult<ProjectDeviceSelectorVO> previewDeviceSelector(
            @RequestBody(required = false) ProjectDeviceSelectorQuery query) {
        return success(matrixQueryService.previewDeviceSelector(query));
    }

    /**
     * 项目矩阵总览 · 设备选择面板 · 智能补选。
     * <p>基于"已选 + 目标总数"从全库可用设备中按"可用 → 不同芯片分散 → 芯片并发上限"
     * 的优先级补到 {@code fillCount} 台,返回"已选 + 补选"两份 ID 集合。
     * 无副作用(不持久化),纯计算接口。
     *
     * @param query 补选请求:
     *              <ul>
     *                <li>deviceIds — 已选设备 ID(List<String>)</li>
     *                <li>fillCount — 目标总数(=已选 + 补选)</li>
     *              </ul>
     * @return {@link AjaxResult} 包含 {@link ProjectDeviceFillVO}
     *         (selectedIds / filledIds / totalCount / requestedTotal / fullyFilled)
     */
    @PostMapping("/device-selector/fill")
    public AjaxResult<ProjectDeviceFillVO> fillDevices(
            @RequestBody(required = false) ProjectDeviceFillQuery query) {
        return success(matrixQueryService.fillDevices(query));
    }

    /**
     * 筛选字典:网络地区(来自 social_mobile_network 按 area 聚合)。
     *
     * @param keyword 可选关键字,对 area 做 LIKE 过滤
     * @return {@link AjaxResult} 包含 {@link NetworkOptionVO} 列表
     * (region / countryCode / proxyCount / status)。
     */
    @GetMapping("/networks")
    public AjaxResult<List<NetworkOptionVO>> networks(@RequestParam(value = "keyword", required = false) String keyword) {
        List<NetworkOptionVO> list = filterService.listNetworks(keyword);
        return success(list);
    }

    /**
     * 单台设备详情(右栏)。
     *
     * @param id 设备主键(路径参数,Long)
     * @return {@link AjaxResult} 包含 {@link DeviceDetailVO}
     * (device: 设备快照 + chip: 所属节点信息 + recentTasks: 近期任务列表)。
     * 设备不存在时,code=业务错误码,msg 为国际化消息。
     */
    @GetMapping("/devices/{id}")
    public AjaxResult<?> deviceDetail(@PathVariable("id") String id) {
        cn.callfans.admin.lite.cluster.LiteClusterDeviceService.SharedInfo sharedInfo = null;
        if (clusterDevices != null && clusterPeers != null) {
            long did;
            try { did = Long.parseLong(id.trim()); } catch (Exception e) { did = -1; }
            if (did > 0 && clusterDevices.isSharedDeviceId(did)) {
                sharedInfo = clusterDevices.sharedInfoByIds(java.util.List.of(did)).get(did);
                if (sharedInfo != null) {
                    // 不要求心跳 online 标记为 true：心跳偶尔超时/抖动时只要能连上 active 节点就实时取详情
                    com.fasterxml.jackson.databind.JsonNode remote = fetchRemoteSharedDetail(did, sharedInfo);
                    if (remote != null && remote.isObject() && remote.path("device").isObject()) {
                        com.fasterxml.jackson.databind.node.ObjectNode obj =
                                (com.fasterxml.jackson.databind.node.ObjectNode) remote;
                        com.fasterxml.jackson.databind.node.ObjectNode devNode =
                                (com.fasterxml.jackson.databind.node.ObjectNode) obj.get("device");
                        devNode.put("id", id);
                        // 共享设备编号统一使用本机影子行的分组编号（与矩阵卡片/投屏矩阵一致），不用归属节点的原始编号
                        Integer displayNo = clusterDevices.sharedDeviceConIdx(did);
                        if (displayNo != null) devNode.put("conIdx", String.valueOf(displayNo));
                        obj.put("shared", true);
                        obj.put("sharedOwnerNodeId", sharedInfo.nodeId());
                        obj.put("sharedOwnerNodeName", sharedInfo.ownerNodeName());
                        obj.put("sharedOwnerOnline", true);
                        return success(obj);
                    }
                }
            }
        }
        DeviceDetailVO vo = matrixQueryService.getDeviceDetail(id);
        if (sharedInfo != null) {
            // 归属节点离线/详情查询失败：只展示本地同步的基础信息，不展示本机残留的任务/账号/代理数据
            vo.setShared(true);
            vo.setSharedOwnerNodeId(sharedInfo.nodeId());
            vo.setSharedOwnerNodeName(sharedInfo.ownerNodeName());
            vo.setSharedOwnerOnline(sharedInfo.ownerOnline());
            vo.setRecentTasks(java.util.List.of());
            vo.setProxy(null);
            vo.setChipName("集群共享设备");
            if (vo.getDevice() != null) {
                vo.getDevice().setAccounts(java.util.List.of());
                vo.getDevice().setOnline("ONLINE".equalsIgnoreCase(vo.getDevice().getOnline()) ? "ONLINE" : "OFFLINE");
            }
        }
        return success(vo);
    }

    /** 共享设备详情实时向归属节点查询；归属节点不可达/请求失败返回 null，由调用方降级展示本地基础信息。 */
    private com.fasterxml.jackson.databind.JsonNode fetchRemoteSharedDetail(
            long sharedDeviceId, cn.callfans.admin.lite.cluster.LiteClusterDeviceService.SharedInfo info) {
        try {
            cn.callfans.admin.lite.cluster.LiteClusterPeerService.Peer peer = clusterPeers.byNodeId(info.nodeId());
            if (peer == null || !"active".equals(peer.status())) return null;
            if (peer.baseUrl() == null || peer.baseUrl().isBlank()) return null;
            String keyEnc = java.net.URLEncoder.encode(info.deviceKey(), java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
            java.net.URI uri = java.net.URI.create(peer.baseUrl() + "/team/cluster/device/" + keyEnc + "/detail");
            java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder(uri)
                    .timeout(java.time.Duration.ofSeconds(8))
                    .header("X-Cluster-Token", peer.tokenOut())
                    .GET().build();
            java.net.http.HttpResponse<String> resp = clusterPeers.client(peer.fingerprint()).send(req, java.net.http.HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) return null;
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(resp.body());
        } catch (Exception e) {
            log.debug("实时获取共享设备 {} 详情失败：{}", sharedDeviceId, e.toString());
            return null;
        }
    }
}
