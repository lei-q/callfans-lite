package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * @描述：维护RPA上传AI相关任务信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月17日 14:31
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Builder
public class TaskAIInfoPushBO extends BaseDO {

    /**
     * 设备编号
     */
    private String rpaTaskId;

    /**
     * 设备别名
     */
    private String aiLog;

    /**
     *
     */
    private List<MultipartFile> aiPhotos;
}
