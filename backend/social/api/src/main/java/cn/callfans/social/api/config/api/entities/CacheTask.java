package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;


@Data
@AllArgsConstructor
@NoArgsConstructor
public class CacheTask extends BaseDO {
    /**
     * 设备编号
     */
    private String deviceNum;

    /**
     * 任务类型
     */
    private String taskType;

    /**
     * 任务执行结果
     */
    private String taskStatus;

    /**
     * 任务时间
     */
    private LocalDateTime localDateTime;

    /**
     * 设备编号
     */
    private String deviceId;

    /**
     * 任务id
     */
    private String taskId;
}
