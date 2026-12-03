package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.AigcExecSource;
import cn.callfans.social.api.config.api.enums.EngineType;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.*;

import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * @描述：取消AIGC执行缓存结果
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月27日 14:38
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@EqualsAndHashCode(callSuper = true)
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class CancelAigcExecDetail extends BaseDO {

    /**
     * 前端组件ID
     */
    private String id;
    /**
     * 组件主键
     */
    private String componentId;
    /**
     * 组件名
     */
    private String componentName;
    /**
     * 结果执行标识
     */
    private TaskStatusEnum componentResultFlag;
    /**
     * 执行结果
     */
    private Map<String, List<String>> componentResult;
    /**
     * 结果文件类型
     */
    private String fileType;
    /**
     * 错误信息
     */
    private Object errorMsg;
    /**
     * 组件参数值
     */
    private List<Map<String, Object>> params;
    /**
     * 组件响应值
     */
    private List<Map<String, String>> responseConfigs;
    /**
     * 组件类型
     */
    private String componentType;
    /**
     * 触发来源
     */
    private AigcExecSource aigcExecSource;
    /**
     * 引擎类型
     */
    private EngineType engineType;
    /**
     * 上一个组件
     */
    private String source;
    /**
     * 下一个组件
     */
    private String target;
    /**
     * 任务编号（comfyui、runningHub）
     */
    private String taskId;
    /**
     * 执行记录编号
     */
    private Long recordId;
    /**
     * 模板ID
     */
    private Long tempId;
    /**
     * 文本库ID
     */
    private String textId;
    /**
     * 缓存key
     */
    private String cacheKey;
    /**
     * 创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;
    /**
     * 执行时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date execTime;

}
