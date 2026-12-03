package cn.callfans.social.api.config.api.vo.task;

import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 任务 AI 诊断记录 VO（RPA 每上送一次对应一条）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SystemTaskAiLogVO {

    /**
     * ai诊断文本
     */
    private String aiLog;

    /**
     * ai截图
     */
    private List<UploadDevicePicBO.UploadTaskPic> aiPhotos;

    /**
     * 上送时间
     */
    private LocalDateTime createTime;
}
