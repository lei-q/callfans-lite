package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.ComfyuiTask;
import cn.callfans.social.api.config.api.enums.TextLibState;
import cn.callfans.social.api.config.api.enums.TextThemeSettings;
import cn.callfans.social.api.config.api.typehandler.MapJsonTypeHandler;
import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.type.JdbcType;

import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * <p>
 * 文本库
 * </p>
 *
 * @author Harman/Kardon
 * @since 2025-05-07
 */
@Getter
@Setter
@TableName(value = "social_text_library", autoResultMap = true)
public class TextLibrary extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 文本库主键
     */
    @TableId(value = "id", type = IdType.INPUT)
    private String id;

    /**
     * 方向设置（L->左 R->右）
     */
    private TextThemeSettings themeSettings;

    /**
     * 分组
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String suiteName;

    /**
     * 主题
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String topic;

    /**
     * 发布文案
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String title;

    /**
     * 标签
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String hashTags;

    /**
     * 主文案参照
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String mainTextRef;

    /**
     * 文案
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String mainText;

    /**
     * 关键字
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String keyWords;
    /**
     * comfyui任务ID
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String promptId;
    /**
     * comfyui 队列编号
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer queueNum;

    /**
     * 下一次comfyui任务ID
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String nextPromptId;
    /**
     * 下一次comfyui 队列编号
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer nextQueueNum;

    /**
     * 封面文案
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String coverText;

    /**
     * 执行状态
     * BE_EXECUTED("待执行"), IN_EXECUTION("执行中"), SUCCESS("成功"), FAIL("失败"),  CANCEL("已取消"), IN_QUEUE("队列中")
     * {@link cn.callfans.social.api.config.api.enums.TaskStatusEnum}
     */
    private String execState;

    /**
     * 状态 ENABLE("启用"),DISABLED("停用")
     */
    private TextLibState state;
    /**
     * aigc编号
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long aigcId;

    /**
     * 关联aigc组件信息
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Map<String, Object>> componentParam;

    /**
     * 文件来源
     * local、template、aigc
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String source;

    /**
     * 图片、视频minio地址
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String taskRef;

    /**
     * 错误原因
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String errorMsg;

    /**
     * 生成时间
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Date generationTime;

    /**
     * 字段禁启用
     */
    @TableField(typeHandler = MapJsonTypeHandler.class, jdbcType = JdbcType.JAVA_OBJECT)
    private Map<String, String> columnState;

    private Boolean isLock;

    /**
     * 三次comfyui任务编号
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String thirdPromptId;
    /**
     * 三次comfyui任务编号
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer thirdQueueNum;

    /**
     * 当前任务类型
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private ComfyuiTask comfyuiTask;

}
