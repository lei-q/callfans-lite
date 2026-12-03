package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

/**
 * 项目执行简报导出入参。
 * <p>
 * 单字段 {@code projectId}，对应 {@code social_dispatch_project.id}。
 * 使用专用 DTO 是为了未来扩展（如 {@code dateRange} / {@code format}）时不污染父类查询 DTO。
 *
 * @author lay
 */
@Data
public class ProjectBriefingExportDTO {

    /** 项目 ID（social_dispatch_project.id） */
    private Long projectId;
}