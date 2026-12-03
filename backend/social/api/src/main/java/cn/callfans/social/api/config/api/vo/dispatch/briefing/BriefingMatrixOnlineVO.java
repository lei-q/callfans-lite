package cn.callfans.social.api.config.api.vo.dispatch.briefing;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.annotation.format.DateTimeFormat;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 项目简报 - 矩阵在线时长（sheet 2）。
 * <p>
 * 一行 = 一个设备账号的入场 / 退场记录 + 累计在线时长。
 * 数据源：{@code social_dispatch_job_task}（按 deviceId 关联 Account） + {@code social_account_tag_org}。
 *
 * @author lay
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BriefingMatrixOnlineVO {

    @ExcelProperty("序号")
    private Integer index;

    /** 账号编号 / 名称（按 deviceId 关联 social_account.appAccount / nickName） */
    @ExcelProperty("账号编号")
    private String accountName;

    /** 人设标签（social_account_tag_org.tagName 按 accountId 逗号拼接） */
    @ExcelProperty("人设标签")
    private String personTag;

    /** 进场时间（每设备首条 SUCCESS taskName LIKE '%入场%' 的 finishTime） */
    @ExcelProperty("进场时间")
    @DateTimeFormat("yyyy-MM-dd HH:mm:ss")
    private String entryTime;

    /** 退场时间（每设备末条 SUCCESS taskName LIKE '%离场%' 的 finishTime） */
    @ExcelProperty("退场时间")
    @DateTimeFormat("yyyy-MM-dd HH:mm:ss")
    private String exitTime;

    /** 在线时长（(exit - entry) 分钟，保留 1 位小数） */
    @ExcelProperty("在线时长(分钟)")
    private String onlineMinutes;
}