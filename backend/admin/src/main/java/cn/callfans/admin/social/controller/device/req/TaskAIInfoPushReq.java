package cn.callfans.admin.social.controller.device.req;

import cn.callfans.commons.core.domain.BaseDO;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * @描述：更新设备信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月17日 14:31
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Builder
public class TaskAIInfoPushReq extends BaseDO {

    /**
     * 任务编号
     */
    @NotNull(message = "任务编号不可为空")
    private String rpaTaskId;

    /**
     * AI日志信息
     */
    private String aiLog;

    /**
     * AI相关截图
     */
    private List<MultipartFile> aiPhotos;


}
