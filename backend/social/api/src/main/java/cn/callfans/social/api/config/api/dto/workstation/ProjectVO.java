package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 项目视图(左侧栏)。ID String 防 JS 丢精度。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class ProjectVO {
    /** 项目主键(workstation_project.id),字符串防 JS 丢精度 */
    private String id;

    /** 项目名称(workstation_project.project_name) */
    private String name;

    /** 已绑定槽位数 = workstation_project_slot 行数;/projects/{id} 详情接口不填充,恒为 0 */
    private int slotCount;

    /** 创建时间;/projects/{id} 详情接口不填充,为 null */
    private LocalDateTime createTime;

    /** 更新时间;/projects/{id} 详情接口不填充,为 null */
    private LocalDateTime updateTime;

    /** 是否已偏离建组时的筛选快照(filter_snapshot);后端当前恒为 false,Phase 2 再比对 */
    private boolean driftedFromSnapshot;

    /** 父项目 ID(字符串防 JS 丢精度);null = 顶级项目 */
    private String parentId;

    /** 项目层级:1 = 顶级 / 2 = 二级子项目;最多 2 层,parent 必须是 Level 1 */
    private int level;

    /** 直接子项目数(parent_id == this.id);前端展示展开/折叠 */
    private int childCount;

    /**
     * 子项目列表(树形结构)。
     * <p>仅 {@code /projects} 列表接口填充,按 update_time 倒序;
     * 详情/创建/更新接口保持 null。最多 2 层,所以 children 也最多 1 层。
     */
    private List<ProjectVO> children;
}