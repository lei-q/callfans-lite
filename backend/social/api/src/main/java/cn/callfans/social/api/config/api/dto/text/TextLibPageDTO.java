package cn.callfans.social.api.config.api.dto.text;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.enums.TextLibState;
import cn.callfans.social.api.config.api.entities.TextLibrary;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @描述：分页查询文本库信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月08日 10:17
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class TextLibPageDTO extends Page<TextLibrary> {

    /**
     * 标签
     */
    private String tag;
    /**
     * 关键字
     */
    private String keyWord;
    /**
     * 发布文案
     */
    private String title;
    /**
     * 自定义分组
     */
    private String suiteName;
    /**
     * 状态
     */
    private TextLibState state;
    /**
     * 执行状态
     */
    private TaskStatusEnum execState;
    /**
     * 时间
     */
    private List<LocalDateTime> generationTimeRange;

    /**
     * 是否查询结束态
     * true 查询成功、失败、已取消，false则查询全部
     * 与执行状态字段同时生效
     */
    private Boolean isEnd;

    /**
     * 混合查询字段
     */
    private String mixField;

    @Override
    public TextLibrary toEntity() {
        return super.convert2entity(this, TextLibrary.class);
    }
}
