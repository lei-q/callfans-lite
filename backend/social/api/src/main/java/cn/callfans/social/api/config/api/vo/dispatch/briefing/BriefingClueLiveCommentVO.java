package cn.callfans.social.api.config.api.vo.dispatch.briefing;

import com.alibaba.excel.annotation.ExcelProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 项目简报 - 线索-互动观众（sheet 5）。
 * <p>
 * 数据源：Redis Set {@code dispatch:clue:convert:live_comment:{projectId}}，
 * 每条评论一行（Set 已对元素整体去重；同一用户多次评论只展示一条）。
 *
 * @author lay
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BriefingClueLiveCommentVO {

    @ExcelProperty("序号")
    private Integer index;

    /** 用户名（display_name） */
    @ExcelProperty("用户名")
    private String userName;

    /** ID（display_name） */
    @ExcelProperty("账号id")
    private String uniqueId;

    /** 评论内容 */
    @ExcelProperty("评论内容")
    private String comment;
}