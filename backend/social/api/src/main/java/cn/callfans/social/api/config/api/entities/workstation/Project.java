package cn.callfans.social.api.config.api.entities.workstation;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.experimental.Accessors;

/**
 * 矩阵总览 · 项目(快捷设备编组)。
 * 对应表 {@code social_workstation_project}。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Accessors(chain = true)
@TableName("social_workstation_project")
public class Project extends BaseProfile {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 项目名称 */
    private String projectName;

    /** 创建时的筛选条件快照(JSON 字符串) */
    private String filterSnapshot;

    /**
     * 父项目 ID:NULL = 顶级项目,非 NULL = 二级子项目。
     * <p>约束:parent 必须是顶级项目(parent_id IS NULL),最多 2 层,
     * 创建/编辑时校验;自引用 FK 在 DB 层兜底。
     */
    private Long parentId;
}