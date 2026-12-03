package cn.callfans.social.api.config.api.vo.text;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.TextLibState;
import cn.callfans.social.api.config.api.enums.TextThemeSettings;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.*;

import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * @描述：文本库详情查询
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月11日 16:40
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Builder
public class TextLibDetailVo extends BaseDO {
    /**
     * 文本库主键
     */
    private String id;

    /**
     * 方向设置（L->左 R->右）
     */
    private TextThemeSettings themeSettings;

    /**
     * 分组
     */
    private String suiteName;

    /**
     * 主题
     */
    private String topic;

    /**
     * 发布文案
     */
    private String title;

    /**
     * 标签
     */
    private String hashTags;

    /**
     * 主文案参照
     */
    private String mainTextRef;

    /**
     * 文案
     */
    private String mainText;

    /**
     * 关键字
     */
    private String keyWords;

    /**
     * 封面文案
     */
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
     * 图片、视频minio地址
     */
    private String taskRef;
    /**
     * 生成时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date generationTime;


    /**
     * 文件来源
     */
    private String source;

    /**
     * aigc编号
     */
    private String aigcId;

    /**
     * aigc名称
     */
    private String aigcName;

    /**
     * 关联aigc组件信息
     */
    private List<Map<String, Object>> componentParam;

}
