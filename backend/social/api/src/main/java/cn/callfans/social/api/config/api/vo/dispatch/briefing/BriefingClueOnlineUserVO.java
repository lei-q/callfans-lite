package cn.callfans.social.api.config.api.vo.dispatch.briefing;

import com.alibaba.excel.annotation.ExcelProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 项目简报 - 线索-直播观众（sheet 4）。
 * <p>
 * 数据源：Redis List {@code dispatch:clue:convert:online_user:{projectId}}，
 * 按 {@code unique_id} 聚合查询次数（同 unique_id 多次出现记为多次）。
 *
 * @author lay
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BriefingClueOnlineUserVO {

    @ExcelProperty("序号")
    private Integer index;

    /** 用户名 （display_name，fallback unique_id） */
    @ExcelProperty("用户名")
    private String userName;

    /** ID（display_name，fallback unique_id） */
    @ExcelProperty("账号id")
    private String uniqueId;

    /** 被查询次数（同 unique_id 出现次数） */
    @ExcelProperty("被查询次数")
    private Long queryCount;
}