package cn.callfans.social.api.config.api.dto.text;

import cn.callfans.social.api.config.api.annotation.ColumnStateValid;
import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.ComfyuiTask;
import cn.callfans.social.api.config.api.enums.TextLibState;
import cn.callfans.social.api.config.api.enums.TextThemeSettings;
import cn.callfans.social.api.config.api.entities.TextLibrary;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * @描述：文本库更新入参
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月08日 10:04
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class TextLibUpdDTO extends BaseDTO<TextLibrary> {

    /**
     * 文本库主键
     */
    private String textId;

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
    @ColumnStateValid
    private String topic;

    /**
     * 发布文案
     */
    @ColumnStateValid
    private String title;

    /**
     * 标签
     */
    @ColumnStateValid
    private String hashTags;

    /**
     * 主文案参照
     */
    @ColumnStateValid
    private String mainTextRef;

    /**
     * 文案
     */
    @ColumnStateValid
    private String mainText;

    /**
     * 关键字
     */
    @ColumnStateValid
    private String keyWords;

    /**
     * 封面文案
     */
    @ColumnStateValid
    private String coverText;

    /**
     * 图片、视频minio地址
     */
    private String taskRef;
    /**
     * Aigc编号
     */
    private String aigcId;

    /**
     * 关联aigc组件信息
     */
    private List<Map<String, Object>> componentParam;

    /**
     * 文件来源
     */
    private String source;

    /**
     * 执行状态
     */
    private String execState;

    /**
     * 状态
     */
    private TextLibState state;

    /**
     * 执行任务类型
     */
    private ComfyuiTask comfyuiTask;

    /**
     * 字段状态信息
     */
    private Map<String, TextLibState> columnState;

    /**
     * 生成时间
     */
    private LocalDateTime generationTime;

    @Override
    public TextLibrary toEntity() {
        return super.convert2entity(this, TextLibrary.class);
    }
}
