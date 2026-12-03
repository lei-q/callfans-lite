package cn.callfans.social.api.config.api.vo.dispatch.briefing;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.annotation.format.DateTimeFormat;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 项目简报 - 矩阵评论明细（sheet 3）。
 * <p>
 * 一行 = 一次评论脚本派单记录。
 * 数据源：{@code social_dispatch_comment_record}（由 {@code DispatchCommentRecordListener} 异步落库）。
 *
 * @author lay
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BriefingMatrixCommentVO {

    @ExcelProperty("序号")
    private Integer index;

    /** 评论派单触发时间 */
    @ExcelProperty("时间")
    @DateTimeFormat("yyyy-MM-dd HH:mm:ss")
    private String triggerTime;

    /** 设备 IP（冗余字段，避免 JOIN） */
    @ExcelProperty("设备IP")
    private String deviceIp;

    /** 评论账号名（冗余字段） */
    @ExcelProperty("评论账号")
    private String accountName;

    /** 评论内容（来自 dispatchContent / dispatch_content） */
    @ExcelProperty("评论内容")
    private String commentContent;

    /** 所属话题池（取自 topicContents[0].name） */
    @ExcelProperty("所属话题池")
    private String topicName;
}