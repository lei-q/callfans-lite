package cn.callfans.social.api.config.api.service.workstation;

import cn.callfans.social.api.config.api.dto.workstation.ProjectDetailVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectSlotVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectVO;
import cn.callfans.social.api.config.api.entities.workstation.Project;
import cn.callfans.social.api.config.api.req.CreateProjectDTO;
import cn.callfans.social.api.config.api.req.UpdateProjectDTO;

import java.util.List;

/**
 * 工作站项目服务。
 *
 * @author lja
 * @since 2026-08-27
 */
public interface IWorkstationProjectService {

    /**
     * 列出项目(左栏用,按更新时间倒序)。
     *
     * @param keyword 可选,项目名称模糊关键字,对 {@code project_name} 做 LIKE 匹配;
     *                null/空 = 全量
     */
    List<ProjectVO> listProjects(String keyword);

    /** 列出某项目圈定的所有槽位(已转 VO,ID String) */
    List<ProjectSlotVO> listSlots(String projectId);

    /** 取单个项目(Entity,供 Service 间调用) */
    Project getById(String projectId);

    /**
     * 取项目详情 VO(项目主体 + 已绑定槽位,Controller 直接返回)。
     *
     * @throws cn.callfans.commons.exception.BusinessException 项目不存在
     */
    ProjectDetailVO getProjectDetail(String projectId);

    /** 创建项目 */
    ProjectVO createProject(CreateProjectDTO param);

    /**
     * 更新项目(部分更新)。
     * <p>{@link UpdateProjectDTO} 中 {@code id} 必填,其余字段非空才更新;
     * chipIds=null 表示不改绑定,[] 表示清空绑定,[..] 表示重绑到这些节点
     * (按 dto.appId/slotRange/deviceStatus 重新解析设备集)。
     * <p>支持只改名称不改芯片、只改其中一项、清除所有绑定等任意组合;
     * 项目不存在 / 重名时抛 {@link cn.callfans.commons.exception.BusinessException}。
     */
    ProjectVO updateProject(UpdateProjectDTO param);

    /**
     * 按设备集合解绑项目下的指定设备。
     * <p>语义(与 {@link #updateProject} 的 {@code deviceIds=null/[]/[..]} 一致):
     * <ul>
     *   <li>{@code deviceIds} 为 {@code null} → no-op,直接返回</li>
     *   <li>{@code deviceIds} 为空集合 → 解绑该项目下所有设备(显式清空)</li>
     *   <li>{@code deviceIds} 为非空列表 → 仅解绑"该项目下当前已绑定"的设备子集,
     *       未在该项目下绑定的设备静默跳过,不抛错</li>
     * </ul>
     * <p>解绑后会对受影响节点跑 slotNumber 重排,保证编号连续无空洞。
     *
     * @param projectId 项目 ID(字符串)
     * @param deviceIds 待解绑的设备 ID 集合(字符串,防 JS 丢精度);允许 null
     * @throws cn.callfans.commons.exception.BusinessException 项目不存在 / id 格式错
     */
    void unbindDevices(String projectId, List<String> deviceIds);

    /** 删除项目(软删) */
    void deleteProject(String projectId);
}