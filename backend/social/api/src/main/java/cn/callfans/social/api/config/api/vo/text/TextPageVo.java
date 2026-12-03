package cn.callfans.social.api.config.api.vo.text;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.TextLibState;
import cn.callfans.social.api.config.api.enums.TextThemeSettings;
import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.util.Date;
import java.util.Map;

/**
 * @描述：文本库分页查询
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月08日 14:03
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class TextPageVo extends BaseDO {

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
     * 发布文案-textT
     */
    private String textTitle;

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
     * 状态 ENABLE("启用"),DISABLED("禁用")
     */
    private TextLibState state;

    /**
     * 文件来源
     */
    private String source;
    /**
     * 图片、视频minio地址
     */
    private String taskRef;
    /**
     * aigc编号
     */
    private String aigcId;
    /**
     * aigc
     */
    private String aigcName;
    /**
     * 生成时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date generationTime;

    /**
     * 错误信息
     */
    private String errorMsg;

    /**
     * 字段状态信息
     */
    private Map<String, TextLibState> columnState;

    public void setTitle(String title) {
        this.title = title;
        if (StrUtil.isNotBlank(title)) {
            this.textTitle = title;
        }
    }
}
