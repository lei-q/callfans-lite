package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

/**
 * 项目截图记录导出入参。
 * <p>
 * 单字段 {@code projectId}，对应 {@code social_dispatch_project.id}。
 *
 * @author lay
 */
@Data
public class ProjectScreenshotExportDTO {

    /** 项目 ID（social_dispatch_project.id） */
    private Long projectId;
}